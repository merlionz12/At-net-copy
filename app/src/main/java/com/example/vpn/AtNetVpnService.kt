package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.converter.OpenVpnConfigNormalizer
import com.example.data.converter.PayloadFormatter
import com.example.data.converter.V2RayJsonConverter
import com.example.data.model.ProtocolType
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile
import com.example.data.repository.AppPreferences
import com.example.data.repository.ConfigRepository
import com.v2ray.ang.service.TProxyService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class AtNetVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: ConfigRepository

    private var tunInterface: ParcelFileDescriptor? = null
    private var sshEngine: SshTunnelEngine? = null
    private var openVpnEngine: OpenVpnManagementEngine? = null
    private var openVpnRelay: OpenVpnTransportRelay? = null
    private var nativeTProxyActive: Boolean = false
    private var nativeProcess: Process? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeSessionProtocol: ProtocolType? = null
    private var telemetryJob: Job? = null
    private var connectJob: Job? = null
    private val connectAttemptCounter = AtomicLong(0L)
    private val userRequestedStop = AtomicBoolean(false)
    private val liveReconnectCount = AtomicLong(0L)
    @Volatile
    private var activeCandidateCursor = 0

    private val totalUp = AtomicLong(0L)
    private val totalDown = AtomicLong(0L)
    private var prevUp = 0L
    private var prevDown = 0L

    private data class FailoverCandidate(
        val server: ServerProfile,
        val forceOvpnHost: Boolean,
        val overrideV2rayTweak: TweakProfile? = null,
    )

    override fun onCreate() {
        super.onCreate()
        repository = ConfigRepository(applicationContext)
        ensureNotificationChannel()
        validateAndPublishCapabilities()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                userRequestedStop.set(true)
                disconnectVpn("Disconnected")
            }
            ACTION_CONNECT, null -> {
                userRequestedStop.set(false)
                liveReconnectCount.set(0L)
                promoteToForeground("Connecting...")
                val previousJob = connectJob
                val attemptId = connectAttemptCounter.incrementAndGet()
                connectJob = serviceScope.launch {
                    runCatching { previousJob?.cancelAndJoin() }
                    if (attemptId == connectAttemptCounter.get() && !userRequestedStop.get()) {
                        connectPipeline(attemptId, startIndex = 0)
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        userRequestedStop.set(true)
        disconnectVpn("VPN permission revoked")
        super.onRevoke()
    }

    override fun onDestroy() {
        userRequestedStop.set(true)
        val telemetry = VpnRuntimeState.telemetry.value
        val stillRunning = activeSessionProtocol != null ||
            connectJob?.isActive == true ||
            telemetry.status == ConnectionStatus.CONNECTING ||
            telemetry.status == ConnectionStatus.CONNECTED
        if (stillRunning) {
            disconnectVpn("Disconnected")
        } else {
            connectAttemptCounter.incrementAndGet()
            connectJob?.cancel()
            telemetryJob?.cancel()
            cleanupActiveTunnel()
            activeSessionProtocol = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun validateAndPublishCapabilities(): NativeCapabilities {
        val caps = NativeBinaryLocator.inspect(applicationContext)
        VpnRuntimeState.updateTelemetry { it.copy(nativeCapabilities = caps) }
        return caps
    }

    private suspend fun connectPipeline(attemptId: Long, startIndex: Int = 0) {
        cleanupActiveTunnel(clearSensitive = false)
        totalUp.set(0L)
        totalDown.set(0L)
        prevUp = 0L
        prevDown = 0L

        val caps = validateAndPublishCapabilities()
        caps.validations.filter { !it.isValid }.forEach { info ->
            VpnRuntimeState.log(
                LogLevel.WARN,
                "Binary check [${info.name}]: ${info.detail}",
                LogStyle.WARNING,
            )
        }

        val prefs = repository.loadPreferences()
        val servers = repository.loadServers()
        val tweaks = repository.loadTweaks()

        val selectedTweakOrNull = tweaks.firstOrNull { it.id == prefs.selectedTweakId }
            ?: tweaks.firstOrNull()
        val isV2rayTweak = selectedTweakOrNull?.isV2rayTweak() == true

        val selectedTweak = selectedTweakOrNull ?: TweakProfile(
            id = "direct_fallback",
            name = "Direct",
            networkTag = "Universal",
            tunnelType = "Direct",
            supportedProtocols = ProtocolType.entries,
            setupMode = SetupMode.DIRECT,
        )

        val candidates: List<FailoverCandidate>
        val displayServerName: String
        var rawSelectedServer: ServerProfile? = null

        if (isV2rayTweak) {
            val uriHost = if (selectedTweak.v2rayUseUri && selectedTweak.v2rayUri.isNotBlank()) {
                runCatching { android.net.Uri.parse(selectedTweak.v2rayUri.trim()).host.orEmpty() }
                    .getOrDefault("")
            } else {
                ""
            }
            val uriPort = if (selectedTweak.v2rayUseUri && selectedTweak.v2rayUri.isNotBlank()) {
                runCatching { android.net.Uri.parse(selectedTweak.v2rayUri.trim()).port.takeIf { it > 0 } ?: 443 }
                    .getOrDefault(443)
            } else {
                443
            }
            val targetHostRaw = if (selectedTweak.v2rayUseUri) {
                uriHost
            } else {
                selectedTweak.v2rayAddress.trim().takeUnless { it == "[host]" }.orEmpty()
            }
            val targetPortDefault = if (selectedTweak.v2rayUseUri) {
                uriPort
            } else {
                selectedTweak.v2rayPort.takeIf { it > 0 } ?: 443
            }
            val baseV2rayServer = ServerProfile(
                id = selectedTweak.id,
                name = selectedTweak.name,
                countryCode = "UN",
                isCustom = true,
                protocol = ProtocolType.V2RAY,
                host = targetHostRaw,
                port = targetPortDefault,
                sslPort = targetPortDefault,
                v2rayRawUri = if (selectedTweak.v2rayUseUri) selectedTweak.v2rayUri else "",
            )
            val v2rayHostCandidates = if (!selectedTweak.v2rayUseUri) {
                baseV2rayServer.parseHostCandidates()
            } else {
                emptyList()
            }
            candidates = if (v2rayHostCandidates.size > 1) {
                v2rayHostCandidates.map { (candHost, candPort) ->
                    val effPort = candPort ?: targetPortDefault
                    FailoverCandidate(
                        server = baseV2rayServer.copy(host = candHost, port = effPort, sslPort = effPort),
                        forceOvpnHost = false,
                        overrideV2rayTweak = selectedTweak.copy(v2rayAddress = candHost, v2rayPort = effPort),
                    )
                }
            } else {
                val (singleHost, singlePort) = v2rayHostCandidates.firstOrNull() ?: (targetHostRaw to null)
                val effPort = singlePort ?: targetPortDefault
                listOf(
                    FailoverCandidate(
                        server = baseV2rayServer.copy(host = singleHost, port = effPort, sslPort = effPort),
                        forceOvpnHost = false,
                        overrideV2rayTweak = selectedTweak.copy(
                            v2rayAddress = singleHost.ifBlank { selectedTweak.v2rayAddress },
                            v2rayPort = effPort,
                        ),
                    ),
                )
            }
            displayServerName = selectedTweak.name
        } else {
            val compatibleProtocols = selectedTweak.compatibleProtocols()
            val compatibleServers = servers.filter { it.isAutoSelect || it.protocol in compatibleProtocols }
            val concreteCompatible = compatibleServers.filter { !it.isAutoSelect }
            val rawServer = compatibleServers.firstOrNull { it.id == prefs.selectedServerId }
                ?: concreteCompatible.firstOrNull()
                ?: compatibleServers.firstOrNull()
            rawSelectedServer = rawServer
            if (rawServer == null || concreteCompatible.isEmpty()) {
                val requiredLabel = compatibleProtocols.joinToString(" / ") { it.badgeLabel }
                val msg = "No $requiredLabel Server configured for '${selectedTweak.name}'. Add a matching server via Custom Setup."
                VpnRuntimeState.log(LogLevel.ERROR, msg, LogStyle.ERROR)
                VpnRuntimeState.updateTelemetry {
                    it.copy(status = ConnectionStatus.ERROR, statusDetail = msg)
                }
                stopSelfSafely()
                return
            }
            candidates = if (rawServer.isAutoSelect) {
                val ordered = resolveServersByLatency(concreteCompatible)
                ordered.flatMap { srv -> expandServerCandidates(srv) }
            } else {
                expandServerCandidates(rawServer)
            }
            displayServerName = candidates.firstOrNull()?.server?.name ?: rawServer.name
        }

        registerSensitiveDataForSession(
            rawServer = rawSelectedServer,
            candidates = candidates,
            tweak = selectedTweak,
        )
        if (prefs.wakeLockEnabled) {
            acquireWakeLock()
        }

        val maxAttempts = candidates.size.coerceAtLeast(1)
        for (step in 0 until maxAttempts) {
            if (userRequestedStop.get() || attemptId != connectAttemptCounter.get()) return
            val candIdx = Math.floorMod(startIndex + step, candidates.size)
            activeCandidateCursor = candIdx
            val candidate = candidates[candIdx]
            val resolvedServer = candidate.server
            val effectiveTweak = candidate.overrideV2rayTweak ?: selectedTweak
            val candidateDisplayName = if (rawSelectedServer?.isAutoSelect == true) {
                resolvedServer.name
            } else {
                displayServerName
            }

            activeSessionProtocol = resolvedServer.protocol
            if (candidates.size > 1 && (step > 0 || startIndex > 0)) {
                VpnRuntimeState.log(
                    LogLevel.INFO,
                    "Failover server slot ${candIdx + 1}/${candidates.size}: $candidateDisplayName",
                    LogStyle.READY_ORANGE,
                )
            }

            VpnRuntimeState.updateTelemetry {
                it.copy(
                    status = ConnectionStatus.CONNECTING,
                    activeProtocol = resolvedServer.protocol,
                    activeServerName = candidateDisplayName,
                    activeTweakName = effectiveTweak.name,
                    bytesUp = 0L,
                    bytesDown = 0L,
                    upSpeedBps = 0L,
                    downSpeedBps = 0L,
                    durationSeconds = 0L,
                    statusDetail = if (candidates.size > 1) {
                        "Connecting ${resolvedServer.protocol.badgeLabel} (${candIdx + 1}/${candidates.size})..."
                    } else {
                        "Validating & starting ${resolvedServer.protocol.badgeLabel}..."
                    },
                )
            }

            val attemptFailure = try {
                if (resolvedServer.protocol == ProtocolType.OPENVPN) {
                    connectOpenVpnCandidate(
                        resolvedServer = resolvedServer,
                        selectedTweak = effectiveTweak,
                        forceOvpnHost = candidate.forceOvpnHost,
                        prefs = prefs,
                    )
                    return
                } else {
                    connectTunBasedCandidate(
                        resolvedServer = resolvedServer,
                        selectedTweak = effectiveTweak,
                        prefs = prefs,
                        caps = caps,
                    )
                    return
                }
            } catch (timeout: TimeoutCancellationException) {
                timeout
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                t
            }

            if (userRequestedStop.get() || attemptId != connectAttemptCounter.get()) return
            val errMsg = when (attemptFailure) {
                is TimeoutCancellationException ->
                    "${resolvedServer.protocol.badgeLabel} connection timed out"
                else ->
                    attemptFailure.message ?: attemptFailure.javaClass.simpleName
            }
            val prefix = if (resolvedServer.protocol == ProtocolType.OPENVPN) {
                "OpenVPN startup error"
            } else {
                "Connection error"
            }
            VpnRuntimeState.log(LogLevel.ERROR, "$prefix: $errMsg", LogStyle.ERROR)

            val nonRetryable = isNonRetryableStartupError(errMsg)
            if (step < maxAttempts - 1 && !nonRetryable && !userRequestedStop.get() && attemptId == connectAttemptCounter.get()) {
                val nextSlot = Math.floorMod(candIdx + 1, candidates.size)
                VpnRuntimeState.log(
                    LogLevel.WARN,
                    "Connection failed ($errMsg). Switching to server host ${nextSlot + 1}/${candidates.size} & auto-reconnecting...",
                    LogStyle.READY_ORANGE,
                )
                cleanupActiveTunnel(clearSensitive = false)
                VpnRuntimeState.updateTelemetry {
                    it.copy(
                        status = ConnectionStatus.CONNECTING,
                        upSpeedBps = 0L,
                        downSpeedBps = 0L,
                        statusDetail = "Switching server & reconnecting...",
                    )
                }
                delay(1200L)
                continue
            }

            cleanupActiveTunnel(clearSensitive = true)
            VpnRuntimeState.updateTelemetry {
                it.copy(
                    status = ConnectionStatus.ERROR,
                    upSpeedBps = 0L,
                    downSpeedBps = 0L,
                    statusDetail = errMsg,
                )
            }
            stopSelfSafely()
            return
        }
    }

    private fun isNonRetryableStartupError(errMsg: String): Boolean {
        return errMsg.contains("AUTH_FAILED", ignoreCase = true) ||
            errMsg.contains("authentication failed", ignoreCase = true) ||
            errMsg.contains("Options error:", ignoreCase = true) ||
            errMsg.contains("failed ELF", ignoreCase = true) ||
            errMsg.contains("is empty", ignoreCase = true) ||
            errMsg.contains("requires Slow DNS", ignoreCase = true)
    }

    private fun expandServerCandidates(server: ServerProfile): List<FailoverCandidate> {
        val parsed = server.parseHostCandidates()
        if (parsed.size > 1) {
            return parsed.indices.map { idx ->
                FailoverCandidate(
                    server = server.withSelectedHostCandidate(idx),
                    forceOvpnHost = true,
                )
            }
        }
        return listOf(
            FailoverCandidate(
                server = server.withSelectedHostCandidate(0),
                forceOvpnHost = false,
            ),
        )
    }

    private fun registerSensitiveDataForSession(
        rawServer: ServerProfile?,
        candidates: List<FailoverCandidate>,
        tweak: TweakProfile,
    ) {
        val allServers = buildList {
            if (rawServer != null) add(rawServer)
            candidates.forEach { add(it.server) }
        }
        val ovpnRemotes = allServers.flatMap { srv ->
            if (srv.ovpnRawContent.isNotBlank()) {
                OpenVpnConfigNormalizer.summarizeProfile(srv.ovpnRawContent).remotes
            } else {
                emptyList()
            }
        }
        val renderedPayloadStrings = buildList {
            if (tweak.customPayload.isNotBlank()) {
                for (cand in candidates) {
                    val effTweak = cand.overrideV2rayTweak ?: tweak
                    runCatching {
                        val segments = PayloadFormatter.formatPayloadSegments(
                            template = effTweak.customPayload,
                            server = cand.server,
                            tweak = effTweak,
                        )
                        segments.forEach { seg ->
                            val txt = String(seg, Charsets.ISO_8859_1).trim()
                            if (txt.isNotBlank()) add(txt)
                        }
                    }
                }
            }
        }
        val terms = buildList {
            allServers.forEach { srv ->
                add(srv.host)
                add(srv.nameserverDomain)
                add(srv.v2rayRawUri)
                srv.parseHostCandidates().forEach { (h, _) -> add(h) }
            }
            ovpnRemotes.forEach { ep -> add(ep.host) }
            add(tweak.remoteProxyHost)
            add(tweak.sniHost)
            add(tweak.wsHost)
            add(tweak.v2rayAddress)
            add(tweak.v2rayUri)
            add(tweak.customPayload)
            candidates.forEach { cand ->
                val effTweak = cand.overrideV2rayTweak ?: tweak
                if (effTweak.sniHost.isNotBlank()) {
                    add(PayloadFormatter.resolveSniRotation(effTweak.sniHost, cand.server.host))
                }
            }
            addAll(renderedPayloadStrings)
        }
        val ports = buildSet {
            if (tweak.remoteProxyPort in 1..65535) add(tweak.remoteProxyPort)
            if (tweak.v2rayPort in 1..65535) add(tweak.v2rayPort)
            allServers.forEach { srv ->
                listOf(srv.port, srv.tcpPort, srv.sslPort, srv.udpPort).forEach { p ->
                    if (p in 1..65535) add(p)
                }
                srv.parseHostCandidates().forEach { (_, parsedPort) ->
                    if (parsedPort != null && parsedPort in 1..65535) add(parsedPort)
                }
            }
            ovpnRemotes.forEach { ep ->
                ep.port?.takeIf { it in 1..65535 }?.let { add(it) }
            }
        }
        val credentials = buildList {
            allServers.forEach { srv ->
                add(srv.username)
                add(srv.password)
                add(srv.obfsPassword)
            }
            add(tweak.v2rayUuid)
        }
        VpnRuntimeState.setSensitiveTerms(
            terms = terms,
            ports = ports,
            credentials = credentials,
        )
    }

    private suspend fun connectOpenVpnCandidate(
        resolvedServer: ServerProfile,
        selectedTweak: TweakProfile,
        forceOvpnHost: Boolean,
        prefs: AppPreferences,
    ) {
        val ovpnBin = NativeBinaryLocator.findOpenVpnBinary(applicationContext)
            ?: throw IllegalStateException("libovpnexec.so/libopenvpn.so failed ELF validation")
        if (resolvedServer.ovpnRawContent.isBlank() && resolvedServer.host.isBlank()) {
            throw IllegalArgumentException("OpenVPN profile (.ovpn) or server host is empty")
        }
        val relayPort: Int? = when (selectedTweak.setupMode) {
            SetupMode.HTTP_PAYLOAD,
            SetupMode.SSL_SNI,
            SetupMode.SSL_PAYLOAD,
            -> {
                val relay = OpenVpnTransportRelay(
                    vpnService = this,
                    scope = serviceScope,
                    onLog = { level, msg, style -> VpnRuntimeState.log(level, msg, style) },
                    onFatalMismatch = { reason -> openVpnEngine?.notifyFatalTransportError(reason) },
                )
                openVpnRelay = relay
                relay.start(resolvedServer, selectedTweak)
            }
            SetupMode.DNSTT_UDP,
            SetupMode.DNSTT_DOH,
            -> {
                if (resolvedServer.nameserverDomain.isNotBlank() && resolvedServer.publicKey.isNotBlank()) {
                    val dnsttBin = NativeBinaryLocator.findDnsttBinary(applicationContext)
                        ?: throw IllegalStateException("libdnstt.so failed ELF/ABI validation")
                    val dnsttPort = (prefs.v2rayLocalSocksPort.coerceIn(1025, 65520)) + 2
                    val bugDns = selectedTweak.bugDns.trim()
                    val transportFlag = when {
                        bugDns.startsWith("https://", ignoreCase = true) -> listOf("-doh", bugDns)
                        bugDns.isNotBlank() -> listOf("-udp", if (bugDns.contains(":")) bugDns else "$bugDns:53")
                        selectedTweak.setupMode == SetupMode.DNSTT_DOH && resolvedServer.dohUrl.isNotBlank() ->
                            listOf("-doh", resolvedServer.dohUrl)
                        else -> listOf("-udp", "${resolvedServer.dnsResolver.ifBlank { "8.8.8.8" }}:53")
                    }
                    launchNativeProcess(
                        listOf(dnsttBin.absolutePath) +
                            transportFlag +
                            listOf("-pubkey", resolvedServer.publicKey, resolvedServer.nameserverDomain, "127.0.0.1:$dnsttPort"),
                        "DNSTT-OVPN",
                    )
                    waitForLocalTcpPort("127.0.0.1", dnsttPort, timeoutMs = 5_000L)
                    dnsttPort
                } else {
                    null
                }
            }
            else -> null
        }

        val engine = OpenVpnManagementEngine(
            vpnService = this,
            scope = serviceScope,
            onTrafficBytes = { upBytes, downBytes ->
                totalUp.set(upBytes)
                totalDown.set(downBytes)
            },
            onLog = { level, msg, style -> VpnRuntimeState.log(level, msg, style) },
            onConnectionLost = { reason -> triggerAutoReconnectOnDrop(reason) },
        )
        openVpnEngine = engine
        val assignedIp = withTimeout(35_000L) {
            engine.start(
                ovpnExecBinary = ovpnBin,
                server = resolvedServer,
                tweak = selectedTweak,
                prefs = prefs,
                localRelayPort = relayPort,
                forceOverrideRemoteHost = forceOvpnHost,
            )
        }
        val ovpnRemote = OpenVpnConfigNormalizer.extractRemoteEndpoint(resolvedServer.ovpnRawContent)
        val pingPort = when {
            selectedTweak.setupMode == SetupMode.SSL_SNI ->
                resolvedServer.sslPort.takeIf { it > 0 } ?: 443
            selectedTweak.setupMode == SetupMode.SSL_PAYLOAD ->
                selectedTweak.remoteProxyPort.takeIf { it > 0 }
                    ?: resolvedServer.sslPort.takeIf { it > 0 }
                    ?: 443
            ovpnRemote?.port != null && resolvedServer.tcpPort == 110 -> ovpnRemote.port
            resolvedServer.tcpPort > 0 -> resolvedServer.tcpPort
            else -> resolvedServer.port
        }
        val pingHost = if (forceOvpnHost) {
            resolvedServer.host
        } else {
            ovpnRemote?.host?.takeIf { it.isNotBlank() && resolvedServer.host.isBlank() } ?: resolvedServer.host
        }
        val ping = PublicIpChecker.measureTcpLatency(pingHost, pingPort)
        VpnRuntimeState.updateTelemetry {
            it.copy(
                status = ConnectionStatus.CONNECTED,
                tunnelIp = assignedIp,
                latencyMs = ping,
                statusDetail = "Connected (OpenVPN)",
            )
        }
        VpnRuntimeState.emitConnectionNotice(ProtocolType.OPENVPN, ping)
        promoteToForeground("Connected • OpenVPN")
        serviceScope.launch {
            val ipInfo = PublicIpChecker.fetchPublicIp()
            if (ipInfo != null) {
                VpnRuntimeState.updateTelemetry {
                    it.copy(publicIp = ipInfo.ip, publicLocation = ipInfo.country)
                }
            }
        }
        startTelemetryLoop(prefs.remainingMillis)
    }

    private suspend fun connectTunBasedCandidate(
        resolvedServer: ServerProfile,
        selectedTweak: TweakProfile,
        prefs: AppPreferences,
        caps: NativeCapabilities,
    ) {
        val isSshSession = resolvedServer.protocol == ProtocolType.SSH
        if (!isSshSession) {
            val networkType = IpHunterTool.detectNetworkTransportLabel(applicationContext)
            VpnRuntimeState.log(LogLevel.INFO, "CONNECTED to $networkType", LogStyle.DEFAULT)
            val localIp = IpHunterTool.findLanHotspotIp()
                ?: IpHunterTool.scanLocalInterfaces().firstOrNull { !it.ipAddress.startsWith("10.245.") }?.ipAddress
            if (!localIp.isNullOrBlank()) {
                VpnRuntimeState.log(LogLevel.INFO, "Ip Local: $localIp", LogStyle.DEFAULT)
            }
        }

        val upstreamSocksPort = startProtocolCore(resolvedServer, selectedTweak, prefs, caps)
        VpnTetheringProxy.setUpstreamSocksPort(upstreamSocksPort)

        if (upstreamSocksPort == null) {
            throw IllegalStateException("No local SOCKS5 upstream available from built-in jniLibs core")
        }
        if (!TProxyService.isLibraryLoaded || !caps.hasHevSocks5Tunnel) {
            throw IllegalStateException("Built-in libhev-socks5-tunnel.so failed to load (${TProxyService.loadError ?: "missing in jniLibs"})")
        }

        val useMapDns = true
        val isTcpOnlySocks = resolvedServer.protocol == ProtocolType.SSH ||
            resolvedServer.protocol == ProtocolType.DNSTT ||
            !prefs.udpForwardingEnabled

        if (isSshSession) {
            VpnRuntimeState.log(LogLevel.INFO, "Include Routes: 0.0.0.0/0", LogStyle.DEFAULT)
        } else {
            VpnRuntimeState.log(LogLevel.INFO, "starting tunnel service", LogStyle.DEFAULT)
            VpnRuntimeState.log(LogLevel.INFO, "Routes: 0.0.0.0/0", LogStyle.DEFAULT)
        }

        val tun = establishTunInterface(prefs, useMapDns = useMapDns)
            ?: throw IllegalStateException("VpnService.Builder.establish() returned null")
        tunInterface = tun

        val startedTun = startHevSocks5Tunnel(
            tun = tun,
            socksPort = upstreamSocksPort,
            isTcpOnlySocks = isTcpOnlySocks,
            enableMapDns = useMapDns,
        )
        if (!startedTun) {
            throw IllegalStateException("libhev-socks5-tunnel.so failed to start TUN service")
        }

        if (isSshSession) {
            VpnRuntimeState.log(LogLevel.INFO, "AT NET VPN Ready to use:)", LogStyle.SUCCESS_GREEN)
        } else if (resolvedServer.protocol == ProtocolType.HYSTERIA2 || resolvedServer.protocol == ProtocolType.V2RAY) {
            VpnRuntimeState.log(LogLevel.INFO, "Connected", LogStyle.SUCCESS_GREEN)
        }
        VpnRuntimeState.log(LogLevel.INFO, "tun2socks started", LogStyle.DEFAULT)
        if (resolvedServer.protocol == ProtocolType.HYSTERIA2 ||
            resolvedServer.protocol == ProtocolType.V2RAY ||
            resolvedServer.protocol == ProtocolType.DNSTT
        ) {
            VpnRuntimeState.log(LogLevel.INFO, "pdnsd started", LogStyle.DEFAULT)
        }

        val ping = if (resolvedServer.protocol == ProtocolType.V2RAY) {
            XrayCoreBridge.measureDelay() ?: PublicIpChecker.measureTcpLatency(resolvedServer.host, resolvedServer.port)
        } else {
            PublicIpChecker.measureTcpLatency(resolvedServer.host, resolvedServer.port)
        }
        VpnRuntimeState.updateTelemetry {
            it.copy(
                status = ConnectionStatus.CONNECTED,
                latencyMs = ping,
                statusDetail = "Connected",
            )
        }
        VpnRuntimeState.emitConnectionNotice(resolvedServer.protocol, ping)
        promoteToForeground("Connected • ${resolvedServer.protocol.badgeLabel}")

        serviceScope.launch {
            val ipInfo = PublicIpChecker.fetchPublicIp()
            if (ipInfo != null) {
                VpnRuntimeState.updateTelemetry {
                    it.copy(publicIp = ipInfo.ip, publicLocation = ipInfo.country)
                }
            }
        }

        startTelemetryLoop(prefs.remainingMillis)
    }

    private fun triggerAutoReconnectOnDrop(reason: String) {
        if (userRequestedStop.get()) return
        val telemetry = VpnRuntimeState.telemetry.value
        if (telemetry.status != ConnectionStatus.CONNECTED) return
        if (liveReconnectCount.incrementAndGet() > 10L) {
            VpnRuntimeState.log(
                LogLevel.ERROR,
                "Auto-reconnect limit reached after repeated drops ($reason)",
                LogStyle.ERROR,
            )
            disconnectVpn("Dropped ($reason)")
            return
        }
        val nextStartIndex = activeCandidateCursor + 1
        VpnRuntimeState.log(
            LogLevel.WARN,
            "Connection dropped ($reason). Auto-switching server & reconnecting...",
            LogStyle.READY_ORANGE,
        )
        val previousJob = connectJob
        val newAttemptId = connectAttemptCounter.incrementAndGet()
        connectJob = serviceScope.launch {
            telemetryJob?.cancel()
            cleanupActiveTunnel(clearSensitive = false)
            VpnRuntimeState.updateTelemetry {
                it.copy(
                    status = ConnectionStatus.CONNECTING,
                    upSpeedBps = 0L,
                    downSpeedBps = 0L,
                    statusDetail = "Switching server & reconnecting...",
                )
            }
            promoteToForeground("Reconnecting...")
            runCatching { previousJob?.cancelAndJoin() }
            if (!userRequestedStop.get() && newAttemptId == connectAttemptCounter.get()) {
                delay(1200L)
                if (!userRequestedStop.get() && newAttemptId == connectAttemptCounter.get()) {
                    connectPipeline(newAttemptId, startIndex = nextStartIndex)
                }
            }
        }
    }

    private fun startHevSocks5Tunnel(
        tun: ParcelFileDescriptor,
        socksPort: Int,
        isTcpOnlySocks: Boolean,
        enableMapDns: Boolean,
    ): Boolean {
        return runCatching {
            val configFile = TProxyService.writeHevConfigYaml(
                targetFile = File(filesDir, "hev_tproxy.yml"),
                mtu = 1500,
                tunnelIpv4 = "10.245.240.101",
                socksHost = "127.0.0.1",
                socksPort = socksPort,
                udpMode = if (isTcpOnlySocks) "tcp" else "udp",
                enableMapDns = enableMapDns,
                mapDnsAddress = "198.18.0.2",
            )
            val ok = TProxyService.TProxyStartService(configFile.absolutePath, tun.fd)
            nativeTProxyActive = ok
            ok
        }.getOrElse { err ->
            VpnRuntimeState.log(
                LogLevel.ERROR,
                "libhev-socks5-tunnel.so error: ${err.message}",
                LogStyle.ERROR,
            )
            false
        }
    }

    private suspend fun resolveServersByLatency(
        concreteServers: List<ServerProfile>,
    ): List<ServerProfile> {
        if (concreteServers.size <= 1) return concreteServers
        VpnRuntimeState.log(LogLevel.INFO, "Auto Select probing ${concreteServers.size} server nodes...")
        val scored = concreteServers.map { node ->
            val firstCandidate = node.withSelectedHostCandidate(0)
            val ping = PublicIpChecker.measureTcpLatency(firstCandidate.host, firstCandidate.port, timeoutMs = 1500)
            node to (ping ?: Long.MAX_VALUE)
        }.sortedBy { it.second }
        val best = scored.first()
        VpnRuntimeState.log(
            LogLevel.INFO,
            "Auto Select picked ${best.first.name} (${if (best.second < Long.MAX_VALUE) "${best.second}ms" else "default"})",
        )
        return scored.map { it.first }
    }

    private suspend fun startProtocolCore(
        server: ServerProfile,
        tweak: TweakProfile,
        prefs: AppPreferences,
        caps: NativeCapabilities,
    ): Int? {
        val socksPort = prefs.v2rayLocalSocksPort.coerceIn(1025, 65530)
        return when (server.protocol) {
            ProtocolType.SSH -> {
                val engine = SshTunnelEngine(this, serviceScope) { level, msg, style ->
                    VpnRuntimeState.log(level, msg, style)
                }
                sshEngine = engine
                engine.start(
                    server = server,
                    tweak = tweak,
                    localSocksPort = socksPort,
                    wakeLockAcquired = prefs.wakeLockEnabled && wakeLock?.isHeld == true,
                )
                socksPort
            }

            ProtocolType.V2RAY -> {
                val xrayValidation = caps.validations.firstOrNull { it.name.contains("libgojni") }
                if (!caps.hasXrayAar && !XrayCoreBridge.isAvailable()) {
                    throw IllegalStateException(
                        "libgojni.so unavailable: ${xrayValidation?.detail ?: "class not found"}",
                    )
                }
                VpnRuntimeState.log(LogLevel.PROTOCOL, "Starting V2Ray Core (libgojni.so)", LogStyle.BOLD)
                val v2rayTweakMode = tweak.isV2rayTweak()
                val baseJson = when {
                    v2rayTweakMode && tweak.v2rayUseUri && tweak.v2rayUri.isNotBlank() ->
                        V2RayJsonConverter.convertUriToJson(tweak.v2rayUri)
                    v2rayTweakMode && !tweak.v2rayUseUri ->
                        V2RayJsonConverter.buildConfigFromTweak(tweak)
                    !v2rayTweakMode && tweak.v2rayUseUri && tweak.v2rayUri.isNotBlank() ->
                        V2RayJsonConverter.convertUriToJson(tweak.v2rayUri)
                    !v2rayTweakMode && server.v2rayFullJson.isNotBlank() ->
                        server.v2rayFullJson
                    !v2rayTweakMode && server.v2rayRawUri.isNotBlank() ->
                        V2RayJsonConverter.convertUriToJson(server.v2rayRawUri)
                    else -> throw IllegalArgumentException(
                        if (v2rayTweakMode) {
                            "No V2Ray URI or Address/UUID configured for tweak '${tweak.name}'"
                        } else {
                            "No V2Ray URI or JSON provided for ${server.name}"
                        },
                    )
                }
                val tweakedJson = V2RayJsonConverter.applyTweakToXrayJson(
                    baseJson = baseJson,
                    tweak = tweak,
                    serverHost = if (v2rayTweakMode) "" else server.host,
                )
                val finalJson = V2RayJsonConverter.applySettingsToXrayJson(
                    baseJson = tweakedJson,
                    localSocksPort = socksPort,
                    sniffingEnabled = prefs.v2raySniffingEnabled,
                    muxEnabled = prefs.v2rayMuxEnabled,
                    muxConcurrency = prefs.v2rayMuxConcurrency,
                    allowInsecure = prefs.v2rayAllowInsecure,
                    routingMode = prefs.v2rayRoutingMode,
                    domainStrategy = prefs.v2rayDomainStrategy,
                    primaryDns = prefs.customDnsPrimary,
                    secondaryDns = prefs.customDnsSecondary,
                )
                val configFile = File(filesDir, "active_xray.json")
                configFile.writeText(finalJson)

                val started = XrayCoreBridge.start(applicationContext, finalJson, tunFd = 0) { msg ->
                    VpnRuntimeState.log(LogLevel.PROTOCOL, msg, LogStyle.DEFAULT)
                }
                if (!started) {
                    throw IllegalStateException("Failed to start V2Ray loop (libgojni.so)")
                }
                waitForLocalTcpPort("127.0.0.1", socksPort, timeoutMs = 4_000L)
                val liveVer = XrayCoreBridge.coreVersion().ifBlank { caps.xrayCoreVersion }
                VpnRuntimeState.log(
                    LogLevel.PROTOCOL,
                    "V2Ray ($liveVer) listening on 127.0.0.1:$socksPort",
                    LogStyle.DEFAULT,
                )
                socksPort
            }

            ProtocolType.HYSTERIA2 -> {
                val hy2Bin = NativeBinaryLocator.findHysteriaBinary(applicationContext)
                    ?: throw IllegalStateException("libhysteria.so failed ELF/ABI validation")
                VpnRuntimeState.log(LogLevel.INFO, "Starting UDP", LogStyle.DEFAULT)
                VpnRuntimeState.log(LogLevel.PROTOCOL, "Starting UDP Hysteria", LogStyle.BOLD)

                val hy2Cfg = buildHysteriaConfigJson(server, tweak, socksPort)
                val cfgFile = File(filesDir, "active_hysteria2.json")
                cfgFile.writeText(hy2Cfg)

                val hy2Ready = CompletableDeferred<Result<Unit>>()
                launchNativeProcess(
                    command = listOf(hy2Bin.absolutePath, "client", "-c", cfgFile.absolutePath),
                    tag = "Hysteria2",
                    streamRawLogs = false,
                    onLine = { line ->
                        val lower = line.lowercase()
                        when {
                            lower.contains("failed to connect") ||
                                lower.contains("authentication failed") ||
                                lower.contains("fatal") -> {
                                if (!hy2Ready.isCompleted) {
                                    hy2Ready.complete(Result.failure(IllegalStateException(line)))
                                }
                            }
                            lower.contains("connected to server") ||
                                lower.contains("socks5 server listening") ||
                                (lower.contains("connected") && !lower.contains("disconnected")) -> {
                                if (!hy2Ready.isCompleted) {
                                    hy2Ready.complete(Result.success(Unit))
                                }
                            }
                        }
                    },
                    onExit = { code ->
                        if (!hy2Ready.isCompleted) {
                            hy2Ready.complete(
                                Result.failure(IllegalStateException("Hysteria2 exited (code $code)")),
                            )
                        }
                    },
                )
                withTimeout(12_000L) {
                    hy2Ready.await().getOrThrow()
                }
                VpnRuntimeState.log(LogLevel.PROTOCOL, "UDP Connected Successfully", LogStyle.SUCCESS_GREEN)
                VpnRuntimeState.log(LogLevel.INFO, "You are ready to go", LogStyle.READY_ORANGE)
                VpnRuntimeState.log(LogLevel.INFO, "Connected", LogStyle.BOLD)
                socksPort
            }

            ProtocolType.DNSTT -> {
                val dnsttBin = NativeBinaryLocator.findDnsttBinary(applicationContext)
                    ?: throw IllegalStateException("libdnstt.so failed ELF/ABI validation")
                if (server.nameserverDomain.isBlank() || server.publicKey.isBlank()) {
                    throw IllegalArgumentException("DNSTT requires Slow DNS NS Host and Slow DNS KEY")
                }
                VpnRuntimeState.log(LogLevel.PROTOCOL, "Starting SlowDNS (libdnstt.so)", LogStyle.BOLD)
                val bugDns = tweak.bugDns.trim()
                val transportFlag = when {
                    bugDns.startsWith("https://", ignoreCase = true) -> listOf("-doh", bugDns)
                    bugDns.isNotBlank() -> {
                        val udpTarget = if (bugDns.contains(":")) bugDns else "$bugDns:53"
                        listOf("-udp", udpTarget)
                    }
                    tweak.setupMode == SetupMode.DNSTT_DOH && server.dohUrl.isNotBlank() ->
                        listOf("-doh", server.dohUrl)
                    else -> listOf("-udp", "${server.dnsResolver.ifBlank { "8.8.8.8" }}:53")
                }

                // Tunnel SSH over DNSTT when SSH credentials are configured
                if (server.username.isNotBlank()) {
                    val dnsttForwardPort = socksPort + 1
                    val cmd = listOf(dnsttBin.absolutePath) +
                        transportFlag +
                        listOf("-pubkey", server.publicKey, server.nameserverDomain, "127.0.0.1:$dnsttForwardPort")
                    launchNativeProcess(cmd, "DNSTT")
                    waitForLocalTcpPort("127.0.0.1", dnsttForwardPort, timeoutMs = 5_000L)
                    val engine = SshTunnelEngine(this, serviceScope) { level, msg, style ->
                        VpnRuntimeState.log(level, msg, style)
                    }
                    sshEngine = engine
                    engine.start(
                        server = server,
                        tweak = tweak.copy(setupMode = SetupMode.DIRECT),
                        localSocksPort = socksPort,
                        overrideConnectTarget = "127.0.0.1" to dnsttForwardPort,
                    )
                    socksPort
                } else {
                    val cmd = listOf(dnsttBin.absolutePath) +
                        transportFlag +
                        listOf("-pubkey", server.publicKey, server.nameserverDomain, "127.0.0.1:$socksPort")
                    launchNativeProcess(cmd, "DNSTT")
                    waitForLocalTcpPort("127.0.0.1", socksPort, timeoutMs = 5_000L)
                    socksPort
                }
            }

            ProtocolType.OPENVPN -> null
        }
    }

    private suspend fun waitForLocalTcpPort(host: String, port: Int, timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val ok = runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), 150)
                    true
                }
            }.getOrDefault(false)
            if (ok) return
            val exited = nativeProcess?.let { proc ->
                runCatching { proc.exitValue() }.isSuccess
            } ?: false
            if (exited) {
                throw IllegalStateException("Built-in native engine exited before binding $host:$port")
            }
            delay(80L)
        }
        throw IllegalStateException("Timed out waiting for built-in engine listener on $host:$port")
    }

    private fun buildHysteriaConfigJson(server: ServerProfile, tweak: TweakProfile, socksPort: Int): String {
        val effectivePort = if (server.udpPort > 0 && server.port <= 0) server.udpPort else server.port
        val serverEndpoint = if (server.portHoppingRange.isNotBlank()) {
            "${server.host}:${server.portHoppingRange}"
        } else {
            "${server.host}:$effectivePort"
        }
        val effectiveAuth = when {
            server.username.isNotBlank() && server.password.isNotBlank() && !server.password.contains(":") ->
                "${server.username}:${server.password}"
            server.password.isNotBlank() -> server.password
            else -> server.username
        }
        val root = JSONObject()
            .put("server", serverEndpoint)
            .put("auth", effectiveAuth)
            .put("lazy", false)
            .put(
                "bandwidth",
                JSONObject()
                    .put("up", "${server.upMbps} mbps")
                    .put("down", "${server.downMbps} mbps"),
            )
            .put(
                "tls",
                JSONObject()
                    .put("sni", tweak.sniHost.ifBlank { server.host })
                    .put("insecure", server.allowInsecure),
            )
            .put(
                "socks5",
                JSONObject().put("listen", "127.0.0.1:$socksPort"),
            )
        if (server.portHoppingRange.isNotBlank()) {
            root.put(
                "transport",
                JSONObject()
                    .put("type", "udp")
                    .put("udp", JSONObject().put("hopInterval", "30s")),
            )
        }
        if (server.obfsPassword.isNotBlank()) {
            root.put(
                "obfs",
                JSONObject()
                    .put("type", "salamander")
                    .put("salamander", JSONObject().put("password", server.obfsPassword)),
            )
        }
        return root.toString(2)
    }

    private fun launchNativeProcess(
        command: List<String>,
        tag: String,
        streamRawLogs: Boolean = true,
        onLine: ((String) -> Unit)? = null,
        onExit: ((Int) -> Unit)? = null,
    ) {
        if (streamRawLogs) {
            VpnRuntimeState.log(LogLevel.PROTOCOL, "Starting $tag tunnel engine", LogStyle.DEFAULT)
        }
        val pb = ProcessBuilder(command).redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = applicationInfo.nativeLibraryDir
        val process = pb.start()
        nativeProcess = process
        serviceScope.launch(Dispatchers.IO) {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    onLine?.invoke(line)
                    if (streamRawLogs) {
                        VpnRuntimeState.log(LogLevel.PROTOCOL, "$tag: $line", LogStyle.DEFAULT)
                    }
                }
            }
            val exitCode = runCatching { process.waitFor() }.getOrNull()
            if (exitCode != null) {
                onExit?.invoke(exitCode)
                if (streamRawLogs || exitCode != 0) {
                    VpnRuntimeState.log(LogLevel.WARN, "$tag process exited with code $exitCode", LogStyle.WARNING)
                }
            }
        }
    }

    private fun establishTunInterface(prefs: AppPreferences, useMapDns: Boolean = false): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(1500)
            .addAddress("10.245.240.101", 24)
            .addRoute("0.0.0.0", 0)

        if (useMapDns) {
            builder.addDnsServer("198.18.0.2")
        } else {
            builder.addDnsServer(prefs.customDnsPrimary.ifBlank { "1.1.1.1" })
            builder.addDnsServer(prefs.customDnsSecondary.ifBlank { "8.8.8.8" })
        }

        runCatching { builder.addDisallowedApplication(packageName) }
        prefs.splitTunnelDisallowedPackages.forEach { pkg ->
            runCatching { builder.addDisallowedApplication(pkg) }
        }

        return builder.establish()
    }

    private fun startTelemetryLoop(initialRemainingMillis: Long) {
        telemetryJob?.cancel()
        telemetryJob = serviceScope.launch {
            var remaining = initialRemainingMillis
            var elapsed = 0L
            while (isActive) {
                delay(1000L)
                elapsed++
                if (elapsed == 30L) {
                    liveReconnectCount.set(0L)
                }

                val activeProto = activeSessionProtocol
                val droppedReason = when (activeProto) {
                    ProtocolType.SSH ->
                        if (sshEngine?.isSessionConnected() == false) "SSH session dropped" else null
                    ProtocolType.HYSTERIA2 ->
                        if (nativeProcess != null && runCatching { nativeProcess?.exitValue() }.isSuccess) {
                            "UDP Hysteria connection dropped"
                        } else {
                            null
                        }
                    ProtocolType.DNSTT -> when {
                        nativeProcess != null && runCatching { nativeProcess?.exitValue() }.isSuccess ->
                            "DNSTT process exited"
                        sshEngine != null && sshEngine?.isSessionConnected() == false ->
                            "DNSTT SSH session dropped"
                        else -> null
                    }
                    ProtocolType.V2RAY ->
                        if (!XrayCoreBridge.isRunning()) "V2Ray core stopped" else null
                    ProtocolType.OPENVPN, null -> null
                }
                if (droppedReason != null && !userRequestedStop.get()) {
                    triggerAutoReconnectOnDrop(droppedReason)
                    break
                }

                if (nativeTProxyActive) {
                    runCatching {
                        val stats = TProxyService.TProxyGetStats()
                        // stats = [txPackets, txBytes, rxPackets, rxBytes]
                        if (stats.size >= 4) {
                            totalUp.set(stats[1])
                            totalDown.set(stats[3])
                        }
                    }
                }

                val upNow = totalUp.get()
                val downNow = totalDown.get()
                val upDelta = (upNow - prevUp).coerceAtLeast(0L)
                val downDelta = (downNow - prevDown).coerceAtLeast(0L)
                prevUp = upNow
                prevDown = downNow

                remaining = (remaining - 1000L).coerceAtLeast(0L)

                VpnRuntimeState.updateTelemetry {
                    it.copy(
                        bytesUp = upNow,
                        bytesDown = downNow,
                        upSpeedBps = upDelta,
                        downSpeedBps = downDelta,
                        durationSeconds = elapsed,
                    )
                }

                if (elapsed % 5L == 0L) {
                    val currentPrefs = repository.loadPreferences()
                    repository.savePreferences(currentPrefs.copy(remainingMillis = remaining))
                }

                if (remaining == 0L) {
                    userRequestedStop.set(true)
                    VpnRuntimeState.log(LogLevel.WARN, "Session time expired. Disconnecting tunnel.")
                    disconnectVpn("Session Expired")
                    break
                }
            }
        }
    }

    private fun disconnectVpn(reason: String) {
        userRequestedStop.set(true)
        val stoppedProto = activeSessionProtocol
        val hadActiveSession = stoppedProto != null ||
            connectJob?.isActive == true ||
            openVpnEngine != null ||
            sshEngine != null ||
            nativeTProxyActive ||
            nativeProcess != null ||
            tunInterface != null
        connectAttemptCounter.incrementAndGet()
        connectJob?.cancel()
        telemetryJob?.cancel()
        cleanupActiveTunnel(clearSensitive = true)
        VpnRuntimeState.updateTelemetry {
            it.copy(
                status = ConnectionStatus.DISCONNECTED,
                upSpeedBps = 0L,
                downSpeedBps = 0L,
                durationSeconds = 0L,
                statusDetail = reason,
            )
        }
        if (hadActiveSession && stoppedProto != ProtocolType.SSH) {
            VpnRuntimeState.log(LogLevel.INFO, "Tunnel closed ($reason)")
        }
        activeSessionProtocol = null
        stopSelfSafely()
    }

    private fun cleanupActiveTunnel(clearSensitive: Boolean = true) {
        VpnTetheringProxy.setUpstreamSocksPort(null)
        val stoppedProto = activeSessionProtocol
        val hadTProxy = nativeTProxyActive

        runCatching { sshEngine?.stop(emitStopLogs = true) }
        sshEngine = null

        if (hadTProxy) {
            if (stoppedProto == ProtocolType.SSH) {
                VpnRuntimeState.log(LogLevel.INFO, "Stopping UDP Tunnel", LogStyle.DEFAULT)
            }
            runCatching { TProxyService.TProxyStopService() }
            nativeTProxyActive = false
            if (stoppedProto == ProtocolType.SSH) {
                VpnRuntimeState.log(LogLevel.INFO, "tun2socks stopped", LogStyle.DEFAULT)
                VpnRuntimeState.log(LogLevel.INFO, "UDP Tunnel stopped", LogStyle.DEFAULT)
            }
        }
        runCatching { openVpnEngine?.stop() }
        openVpnEngine = null
        runCatching { openVpnRelay?.stop() }
        openVpnRelay = null
        runCatching { XrayCoreBridge.stop() }
        runCatching { nativeProcess?.destroy() }
        nativeProcess = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        releaseWakeLock()
        if (clearSensitive) {
            VpnRuntimeState.clearSensitiveTerms()
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AtNetVpn::TunnelWakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(12 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    private fun promoteToForeground(statusText: String) {
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopSelfSafely() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val disconnectIntent = Intent(this, AtNetVpnService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPending = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .addAction(0, "Disconnect", disconnectPending)
            .build()
    }

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        private const val CHANNEL_ID = "atnet_vpn_tunnel"
        private const val NOTIFICATION_ID = 1001
    }
}
