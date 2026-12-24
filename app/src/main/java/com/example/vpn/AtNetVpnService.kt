package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.TrafficStats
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
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

abstract class AtNetVpnService : VpnService() {

    protected abstract val enforcedProtocol: ProtocolType
    protected abstract val notificationTitleResId: Int
    protected abstract val notificationChannelId: String
    protected abstract val notificationId: Int

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: ConfigRepository

    private var tunInterface: ParcelFileDescriptor? = null
    private var sshEngine: SshTunnelEngine? = null
    private var openVpnEngine: OpenVpnManagementEngine? = null
    private var openVpnRelay: OpenVpnTransportRelay? = null
    private var v2rayProxyRelay: V2rayProxyPayloadRelay? = null
    private var udpHysteriaEngine: UdpHysteriaEngine? = null
    private var tun2SocksEngine: Tun2SocksEngine? = null
    private var tun2SocksActive: Boolean = false
    private var baselineUidTxBytes: Long = 0L
    private var baselineUidRxBytes: Long = 0L
    private var nativeTProxyActive: Boolean = false
    private var nativeProcess: Process? = null
    private var nativeProcessJob: Job? = null
    @Volatile
    private var nativeProcessStopping = AtomicBoolean(false)
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeSessionProtocol: ProtocolType? = null
    private var telemetryJob: Job? = null
    private var connectJob: Job? = null
    private val connectAttemptCounter = AtomicLong(0L)
    private val userRequestedStop = AtomicBoolean(false)
    private val liveReconnectCount = AtomicLong(0L)
    private val networkCallbackRegistered = AtomicBoolean(false)
    @Volatile
    private var activeCandidateCursor = 0
    @Volatile
    private var activeSessionServerName: String = ""
    @Volatile
    private var activeNotificationStatus: String = "Connecting..."
    @Volatile
    private var connectedSinceMs: Long = 0L
    @Volatile
    private var lastKnownRemainingMillis: Long = 0L

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            VpnRuntimeState.log(LogLevel.INFO, "Available network", LogStyle.DEFAULT)
            logNetworkStateChange(showIfUnchanged = false)
        }

        override fun onLost(network: Network) {
            VpnRuntimeState.log(LogLevel.WARN, "Network lost", LogStyle.WARNING)
            logNetworkStateChange(showIfUnchanged = false)
        }

        override fun onUnavailable() {
            VpnRuntimeState.log(LogLevel.WARN, "Network unavailable", LogStyle.WARNING)
        }
    }

    @Volatile
    private var lastNetworkStateLog: String = ""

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
                AdsTimerNotificationHelper.cancelTimerNotification(applicationContext)
                disconnectVpn("Disconnected")
            }
            ACTION_RECONNECT -> {
                userRequestedStop.set(false)
                liveReconnectCount.set(0L)
                connectedSinceMs = 0L
                activeSessionServerName = resolveSelectedServerDisplayName()
                AdsTimerNotificationHelper.showTimerNotification(
                    context = applicationContext,
                    remainingMillis = VpnRuntimeState.telemetry.value.remainingTimeMillis
                        ?: lastKnownRemainingMillis.takeIf { it > 0L }
                        ?: 3_600_000L,
                    isCountingDown = false,
                )
                VpnRuntimeState.updateTelemetry {
                    it.copy(
                        status = ConnectionStatus.RECONNECTING,
                        upSpeedBps = 0L,
                        downSpeedBps = 0L,
                        statusDetail = "Reconnecting...",
                    )
                }
                VpnRuntimeState.log(LogLevel.INFO, "Reconnecting tunnel...", LogStyle.READY_ORANGE)
                promoteToForeground("Reconnecting...")
                val previousJob = connectJob
                val nextStart = if (activeSessionProtocol != null) activeCandidateCursor else 0
                val attemptId = connectAttemptCounter.incrementAndGet()
                connectJob = serviceScope.launch {
                    telemetryJob?.cancel()
                    cleanupActiveTunnel(clearSensitive = false)
                    runCatching { previousJob?.cancelAndJoin() }
                    if (attemptId == connectAttemptCounter.get() && !userRequestedStop.get()) {
                        connectPipeline(attemptId, startIndex = nextStart, isReconnect = true)
                    }
                }
            }
            ACTION_CONNECT, null -> {
                userRequestedStop.set(false)
                liveReconnectCount.set(0L)
                connectedSinceMs = 0L
                activeSessionServerName = resolveSelectedServerDisplayName()
                AdsTimerNotificationHelper.showTimerNotification(
                    context = applicationContext,
                    remainingMillis = VpnRuntimeState.telemetry.value.remainingTimeMillis
                        ?: lastKnownRemainingMillis.takeIf { it > 0L }
                        ?: 3_600_000L,
                    isCountingDown = false,
                )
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
            telemetry.status == ConnectionStatus.RECONNECTING ||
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

    private suspend fun connectPipeline(
        attemptId: Long,
        startIndex: Int = 0,
        isReconnect: Boolean = false,
    ) {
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
            if (enforcedProtocol != ProtocolType.V2RAY) {
                val msg = "Active payload requires V2Ray service (${enforcedProtocol.badgeLabel} service started)."
                VpnRuntimeState.log(LogLevel.ERROR, msg, LogStyle.ERROR)
                AdsTimerNotificationHelper.cancelTimerNotification(applicationContext)
                VpnRuntimeState.updateTelemetry {
                    it.copy(status = ConnectionStatus.ERROR, statusDetail = msg)
                }
                stopSelfSafely()
                return
            }
            val isProxyPayloadMode = selectedTweak.isV2rayProxyPayloadMode()
            val usesUriSource = selectedTweak.v2rayUseUri || isProxyPayloadMode
            val uriHost = if (usesUriSource && selectedTweak.v2rayUri.isNotBlank()) {
                runCatching { android.net.Uri.parse(selectedTweak.v2rayUri.trim()).host.orEmpty() }
                    .getOrDefault("")
            } else {
                ""
            }
            val uriPort = if (usesUriSource && selectedTweak.v2rayUri.isNotBlank()) {
                runCatching { android.net.Uri.parse(selectedTweak.v2rayUri.trim()).port.takeIf { it > 0 } ?: 443 }
                    .getOrDefault(443)
            } else {
                443
            }
            val (overrideServerIp, overrideServerPort) = V2RayJsonConverter.parseHostAndOptionalPort(
                selectedTweak.v2rayAddress.trim().takeUnless { it == "[host]" }.orEmpty(),
                uriPort,
            )
            val targetHostRaw = when {
                isProxyPayloadMode -> overrideServerIp.ifBlank { uriHost }
                selectedTweak.v2rayUseUri -> uriHost
                else -> selectedTweak.v2rayAddress.trim().takeUnless { it == "[host]" }.orEmpty()
            }
            val targetPortDefault = when {
                isProxyPayloadMode -> overrideServerPort
                selectedTweak.v2rayUseUri -> uriPort
                else -> selectedTweak.v2rayPort.takeIf { it > 0 } ?: 443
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
                v2rayRawUri = if (usesUriSource) selectedTweak.v2rayUri else "",
            )
            val v2rayHostCandidates = if (!usesUriSource) {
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
                            v2rayAddress = if (isProxyPayloadMode) selectedTweak.v2rayAddress else singleHost.ifBlank { selectedTweak.v2rayAddress },
                            v2rayPort = effPort,
                        ),
                    ),
                )
            }
            displayServerName = selectedTweak.name
        } else {
            val compatibleProtocols = selectedTweak.compatibleProtocols()
                .filter { it == enforcedProtocol }
                .toSet()
                .ifEmpty { setOf(enforcedProtocol) }
            val requiredServerType = selectedTweak.takeIf { it.requiresServerTypeMatch() }?.effectivePayloadType()
            val compatibleServers = servers.filter { srv ->
                srv.isAutoSelect || (
                    srv.protocol in compatibleProtocols &&
                        (requiredServerType == null || srv.matchesPayloadType(requiredServerType))
                    )
            }
            val concreteCompatible = compatibleServers.filter { !it.isAutoSelect }
            val rawServer = compatibleServers.firstOrNull { it.id == prefs.selectedServerId }
                ?: concreteCompatible.firstOrNull()
                ?: compatibleServers.firstOrNull()
            rawSelectedServer = rawServer
            if (rawServer == null || concreteCompatible.isEmpty()) {
                val requiredLabel = enforcedProtocol.badgeLabel
                val typeSuffix = requiredServerType?.let { " ($it)" }.orEmpty()
                val msg = "No $requiredLabel$typeSuffix Server configured for '${selectedTweak.name}'. Add a matching server via Custom Setup."
                VpnRuntimeState.log(LogLevel.ERROR, msg, LogStyle.ERROR)
                AdsTimerNotificationHelper.cancelTimerNotification(applicationContext)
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
        registerNetworkCallback()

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
            activeSessionServerName = candidateDisplayName
            updateActiveNotification(
                statusText = activeNotificationStatus,
                bytesIn = 0L,
                bytesOut = 0L,
                showChronometer = false,
            )
            if (candidates.size > 1 && (step > 0 || startIndex > 0)) {
                VpnRuntimeState.log(
                    LogLevel.INFO,
                    "Failover server slot ${candIdx + 1}/${candidates.size}: $candidateDisplayName",
                    LogStyle.READY_ORANGE,
                )
            }

            val stepStatus = if (isReconnect || step > 0) {
                ConnectionStatus.RECONNECTING
            } else {
                ConnectionStatus.CONNECTING
            }
            val verb = if (stepStatus == ConnectionStatus.RECONNECTING) "Reconnecting" else "Connecting"
            VpnRuntimeState.updateTelemetry {
                it.copy(
                    status = stepStatus,
                    activeProtocol = resolvedServer.protocol,
                    activeServerName = candidateDisplayName,
                    activeTweakName = effectiveTweak.name,
                    bytesUp = 0L,
                    bytesDown = 0L,
                    upSpeedBps = 0L,
                    downSpeedBps = 0L,
                    durationSeconds = 0L,
                    statusDetail = if (candidates.size > 1) {
                        "$verb ${resolvedServer.protocol.badgeLabel} (${candIdx + 1}/${candidates.size})..."
                    } else if (stepStatus == ConnectionStatus.RECONNECTING) {
                        "Reconnecting ${resolvedServer.protocol.badgeLabel}..."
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
                promoteToForeground("Reconnecting...")
                VpnRuntimeState.updateTelemetry {
                    it.copy(
                        status = ConnectionStatus.RECONNECTING,
                        upSpeedBps = 0L,
                        downSpeedBps = 0L,
                        statusDetail = "Switching server & reconnecting...",
                    )
                }
                delay(1200L)
                continue
            }

            cleanupActiveTunnel(clearSensitive = true)
            AdsTimerNotificationHelper.cancelTimerNotification(applicationContext)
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
            errMsg.contains("Invalid Authentication", ignoreCase = true) ||
            errMsg.contains("auth error", ignoreCase = true) ||
            errMsg.contains("unknown command", ignoreCase = true) ||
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
                if (srv.udpConfigJson.isNotBlank()) {
                    addAll(UdpHysteriaEngine.extractSensitiveTermsFromUdpJson(srv.udpConfigJson))
                }
            }
            ovpnRemotes.forEach { ep -> add(ep.host) }
            add(tweak.remoteProxyHost)
            add(tweak.sniHost)
            add(tweak.wsHost)
            add(tweak.v2rayAddress)
            val (parsedV2Addr, _) = V2RayJsonConverter.parseHostAndOptionalPort(tweak.v2rayAddress, 443)
            if (parsedV2Addr.isNotBlank() && parsedV2Addr != "[host]") add(parsedV2Addr)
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
        connectedSinceMs = System.currentTimeMillis()
        promoteToForeground("Connected", showChronometer = true)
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
            logNetworkStateChange(showIfUnchanged = true)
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
        val wantsTun2Socks = Tun2SocksEngine.usesTun2SocksForProtocol(resolvedServer.protocol)
        val canUseTun2Socks = wantsTun2Socks && caps.hasTun2Socks && caps.hasSystemBridge
        val useMapDns = !canUseTun2Socks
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

        var usedTun2Socks = false
        if (canUseTun2Socks) {
            val engine = Tun2SocksEngine(
                context = applicationContext,
                scope = serviceScope,
                onLog = { level, msg, style -> VpnRuntimeState.log(level, msg, style) },
            )
            tun2SocksEngine = engine
            usedTun2Socks = engine.start(
                tunFd = tun.fd,
                socksPort = upstreamSocksPort,
                protocol = resolvedServer.protocol,
                primaryDns = prefs.customDnsPrimary.ifBlank { "1.1.1.1" },
                secondaryDns = prefs.customDnsSecondary.ifBlank { "8.8.8.8" },
            )
            if (usedTun2Socks) {
                tun2SocksActive = true
                val uid = android.os.Process.myUid()
                baselineUidTxBytes = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0L)
                baselineUidRxBytes = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
            } else {
                tun2SocksEngine = null
                tun2SocksActive = false
            }
        }

        if (!usedTun2Socks) {
            if (!TProxyService.isLibraryLoaded || !caps.hasHevSocks5Tunnel) {
                throw IllegalStateException(
                    if (wantsTun2Socks) {
                        "Neither libtun2socks.so nor libhev-socks5-tunnel.so could start"
                    } else {
                        "Built-in libhev-socks5-tunnel.so failed to load (${TProxyService.loadError ?: "missing in jniLibs"})"
                    },
                )
            }
            val startedTun = startHevSocks5Tunnel(
                tun = tun,
                socksPort = upstreamSocksPort,
                isTcpOnlySocks = isTcpOnlySocks,
                enableMapDns = true,
            )
            if (!startedTun) {
                throw IllegalStateException("libhev-socks5-tunnel.so failed to start TUN service")
            }
            VpnRuntimeState.log(LogLevel.INFO, "tun2socks started", LogStyle.DEFAULT)
            if (resolvedServer.protocol == ProtocolType.HYSTERIA2 ||
                resolvedServer.protocol == ProtocolType.DNSTT
            ) {
                VpnRuntimeState.log(LogLevel.INFO, "pdnsd started", LogStyle.DEFAULT)
            }
        }

        if (isSshSession) {
            VpnRuntimeState.log(LogLevel.INFO, "AT NET VPN Ready to use:)", LogStyle.SUCCESS_GREEN)
        } else if (resolvedServer.protocol == ProtocolType.HYSTERIA2 || resolvedServer.protocol == ProtocolType.V2RAY) {
            VpnRuntimeState.log(LogLevel.INFO, "Connected", LogStyle.SUCCESS_GREEN)
        }

        val ping = when (resolvedServer.protocol) {
            ProtocolType.V2RAY ->
                XrayCoreBridge.measureDelay() ?: PublicIpChecker.measureTcpLatency(resolvedServer.host, resolvedServer.port)
            ProtocolType.HYSTERIA2 ->
                PublicIpChecker.measureTcpLatency(resolvedServer.host, resolvedServer.port, timeoutMs = 900)
            else ->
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
        connectedSinceMs = System.currentTimeMillis()
        promoteToForeground("Connected", showChronometer = true)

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
                    status = ConnectionStatus.RECONNECTING,
                    upSpeedBps = 0L,
                    downSpeedBps = 0L,
                    statusDetail = "Switching server & reconnecting...",
                )
            }
            connectedSinceMs = 0L
            promoteToForeground("Reconnecting...")
            runCatching { previousJob?.cancelAndJoin() }
            if (!userRequestedStop.get() && newAttemptId == connectAttemptCounter.get()) {
                delay(1200L)
                if (!userRequestedStop.get() && newAttemptId == connectAttemptCounter.get()) {
                    connectPipeline(newAttemptId, startIndex = nextStartIndex, isReconnect = true)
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
                val isV2rayProxyPayload = tweak.isV2rayProxyPayloadMode()
                val baseJson = when {
                    isV2rayProxyPayload && tweak.v2rayUri.isNotBlank() ->
                        V2RayJsonConverter.convertUriToJson(tweak.v2rayUri)
                    isV2rayProxyPayload ->
                        throw IllegalArgumentException("Please enter V2Ray URL for '${tweak.name}'")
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
                var finalJson = V2RayJsonConverter.applySettingsToXrayJson(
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

                if (isV2rayProxyPayload) {
                    val (realTargetHost, realTargetPort) = V2RayJsonConverter.extractOutboundEndpoint(finalJson)
                    val cleanSni = tweak.sniHost.trim().takeUnless { it == "[host]" }.orEmpty()
                    val cleanProxy = tweak.remoteProxyHost.trim()
                    val cleanPayload = tweak.customPayload.trim()
                    val effectivePayloadLog = cleanPayload.ifBlank {
                        if (cleanProxy.isNotBlank()) "CONNECT [host_port] HTTP/1.1" else ""
                    }
                    VpnRuntimeState.addSensitiveTerms(
                        listOfNotNull(
                            realTargetHost.takeIf { it.isNotBlank() },
                            cleanSni.takeIf { it.isNotBlank() },
                            cleanProxy.takeIf { it.isNotBlank() },
                            cleanPayload.takeIf { it.isNotBlank() },
                        ),
                    )
                    VpnRuntimeState.log(LogLevel.PROTOCOL, "Selected Network: ${tweak.name}", LogStyle.DEFAULT)
                    if (realTargetHost.isNotBlank()) {
                        VpnRuntimeState.log(
                            LogLevel.PROTOCOL,
                            "Server IP: ${VpnRuntimeState.maskDisplayValue(realTargetHost, minStars = 10, maxStars = 28)}",
                            LogStyle.DEFAULT,
                        )
                    }
                    if (cleanSni.isNotBlank()) {
                        VpnRuntimeState.log(
                            LogLevel.PROTOCOL,
                            "SNI: ${VpnRuntimeState.maskDisplayValue(cleanSni, minStars = 10, maxStars = 32)}",
                            LogStyle.DEFAULT,
                        )
                    }
                    if (cleanProxy.isNotBlank()) {
                        val (pHost, pPort) = OpenVpnTransportRelay.resolveCustomProxyEndpoint(
                            rawProxy = cleanProxy,
                            fallbackHost = realTargetHost,
                            configuredPort = tweak.remoteProxyPort,
                            defaultPort = realTargetPort,
                        )
                        VpnRuntimeState.addSensitiveTerms(listOf(pHost))
                        VpnRuntimeState.log(
                            LogLevel.PROTOCOL,
                            "Remote Proxy: ${VpnRuntimeState.maskDisplayValue(pHost, minStars = 10, maxStars = 28)}:${OpenVpnTransportRelay.maskPort(pPort)}",
                            LogStyle.DEFAULT,
                        )
                    }
                    if (effectivePayloadLog.isNotBlank()) {
                        VpnRuntimeState.log(
                            LogLevel.PROTOCOL,
                            "Payload: ${VpnRuntimeState.maskDisplayValue(effectivePayloadLog, minStars = 24, maxStars = 96)}",
                            LogStyle.DEFAULT,
                        )
                    }
                    if ((cleanProxy.isNotBlank() || cleanPayload.isNotBlank()) && realTargetHost.isNotBlank()) {
                        val relay = V2rayProxyPayloadRelay(
                            vpnService = this,
                            scope = serviceScope,
                            onLog = { level, msg, style -> VpnRuntimeState.log(level, msg, style) },
                        )
                        v2rayProxyRelay = relay
                        val relayPort = relay.start(
                            targetServerHost = realTargetHost,
                            targetServerPort = realTargetPort,
                            tweak = tweak,
                            displayServer = server,
                        )
                        finalJson = V2RayJsonConverter.rewriteOutboundEndpoint(
                            json = finalJson,
                            address = "127.0.0.1",
                            port = relayPort,
                        )
                    }
                }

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
                    ?: throw IllegalStateException("libhysteria.so not found in nativeLibraryDir")
                if (server.host.isBlank() && server.udpConfigJson.isBlank()) {
                    throw IllegalArgumentException("UDP Hysteria host or UDP Config JSON is empty")
                }
                VpnRuntimeState.log(LogLevel.INFO, "Starting UDP", LogStyle.DEFAULT)
                VpnRuntimeState.log(LogLevel.PROTOCOL, "Starting UDP Hysteria", LogStyle.BOLD)

                val engine = UdpHysteriaEngine(
                    context = applicationContext,
                    scope = serviceScope,
                    onLog = { level, msg, style -> VpnRuntimeState.log(level, msg, style) },
                    onStatusDetail = { detail ->
                        VpnRuntimeState.updateTelemetry {
                            val nextStatus = if (
                                detail.contains("Reconnecting", ignoreCase = true) &&
                                it.status != ConnectionStatus.DISCONNECTED &&
                                it.status != ConnectionStatus.ERROR
                            ) {
                                ConnectionStatus.RECONNECTING
                            } else {
                                it.status
                            }
                            it.copy(status = nextStatus, statusDetail = detail)
                        }
                    },
                    onConnectionLost = { reason -> triggerAutoReconnectOnDrop(reason) },
                )
                udpHysteriaEngine = engine
                engine.start(
                    hysteriaBinary = hy2Bin,
                    server = server,
                    tweak = tweak,
                    socksPort = socksPort,
                    disableUdp = !prefs.udpForwardingEnabled,
                )
            }

            ProtocolType.DNSTT -> {
                val dnsttBin = NativeBinaryLocator.findDnsttBinary(applicationContext)
                    ?: throw IllegalStateException("libdnstt.so not found in nativeLibraryDir")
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

    private fun stopNativeProcessSafely() {
        nativeProcessStopping.set(true)
        val job = nativeProcessJob
        nativeProcessJob = null
        val proc = nativeProcess
        nativeProcess = null
        runCatching { job?.cancel() }
        if (proc != null) {
            runCatching { proc.destroy() }
            runCatching { proc.inputStream.close() }
            runCatching { proc.errorStream.close() }
            runCatching { proc.outputStream.close() }
        }
    }

    private fun launchNativeProcess(
        command: List<String>,
        tag: String,
        streamRawLogs: Boolean = true,
        onLine: ((String) -> Unit)? = null,
        onExit: ((Int) -> Unit)? = null,
    ) {
        stopNativeProcessSafely()
        if (streamRawLogs) {
            VpnRuntimeState.log(LogLevel.PROTOCOL, "Starting $tag tunnel engine", LogStyle.DEFAULT)
        }
        val pb = ProcessBuilder(command).redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = applicationInfo.nativeLibraryDir
        val process = pb.start()
        val stopping = AtomicBoolean(false)
        nativeProcessStopping = stopping
        nativeProcess = process
        nativeProcessJob = serviceScope.launch(Dispatchers.IO) {
            readProcessLinesSafely(
                input = process.inputStream,
                isStopping = { stopping.get() || !isActive },
            ) { line ->
                onLine?.invoke(line)
                if (streamRawLogs) {
                    VpnRuntimeState.log(LogLevel.PROTOCOL, "$tag: $line", LogStyle.DEFAULT)
                }
            }
            if (stopping.get() || userRequestedStop.get()) return@launch
            val exitCode = runCatching { process.waitFor() }.getOrNull()
            if (exitCode != null && !stopping.get() && !userRequestedStop.get()) {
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
            var remaining = initialRemainingMillis.coerceAtLeast(0L) + VpnRuntimeState.consumePendingTimeMillis()
            lastKnownRemainingMillis = remaining
            AdsTimerNotificationHelper.showTimerNotification(
                context = applicationContext,
                remainingMillis = remaining,
                isCountingDown = VpnRuntimeState.telemetry.value.status == ConnectionStatus.CONNECTED,
            )
            VpnRuntimeState.updateTelemetry {
                it.copy(remainingTimeMillis = remaining)
            }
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
                        if (udpHysteriaEngine?.isRunning() == false) {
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
                } else if (tun2SocksActive) {
                    runCatching {
                        val uid = android.os.Process.myUid()
                        val txNow = TrafficStats.getUidTxBytes(uid)
                        val rxNow = TrafficStats.getUidRxBytes(uid)
                        if (txNow >= 0L) {
                            totalUp.set((txNow - baselineUidTxBytes).coerceAtLeast(0L))
                        }
                        if (rxNow >= 0L) {
                            totalDown.set((rxNow - baselineUidRxBytes).coerceAtLeast(0L))
                        }
                    }
                }

                val upNow = totalUp.get()
                val downNow = totalDown.get()
                val upDelta = (upNow - prevUp).coerceAtLeast(0L)
                val downDelta = (downNow - prevDown).coerceAtLeast(0L)
                prevUp = upNow
                prevDown = downNow

                val currentStatus = VpnRuntimeState.telemetry.value.status
                val extraAdMillis = VpnRuntimeState.consumePendingTimeMillis()
                remaining = VpnRuntimeState.computeNextRemainingMillis(
                    currentRemainingMillis = remaining,
                    pendingAddedMillis = extraAdMillis,
                    status = currentStatus,
                    tickMillis = 1000L,
                )
                lastKnownRemainingMillis = remaining

                VpnRuntimeState.updateTelemetry {
                    it.copy(
                        bytesUp = upNow,
                        bytesDown = downNow,
                        upSpeedBps = upDelta,
                        downSpeedBps = downDelta,
                        durationSeconds = elapsed,
                        remainingTimeMillis = remaining,
                    )
                }
                updateActiveNotification(
                    statusText = activeNotificationStatus,
                    bytesIn = downNow,
                    bytesOut = upNow,
                    showChronometer = connectedSinceMs > 0L,
                )
                if (AdsTimerNotificationHelper.shouldShowTimerNotification(currentStatus)) {
                    AdsTimerNotificationHelper.showTimerNotification(
                        context = applicationContext,
                        remainingMillis = remaining,
                        isCountingDown = currentStatus == ConnectionStatus.CONNECTED,
                    )
                } else {
                    AdsTimerNotificationHelper.cancelTimerNotification(applicationContext)
                }

                if (elapsed % 5L == 0L) {
                    val currentPrefs = repository.loadPreferences()
                    repository.savePreferences(currentPrefs.copy(remainingMillis = remaining))
                }

                if (currentStatus == ConnectionStatus.CONNECTED && remaining == 0L) {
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
            udpHysteriaEngine != null ||
            tun2SocksEngine != null ||
            tun2SocksActive ||
            nativeTProxyActive ||
            nativeProcess != null ||
            tunInterface != null
        connectAttemptCounter.incrementAndGet()
        connectJob?.cancel()
        telemetryJob?.cancel()
        cleanupActiveTunnel(clearSensitive = true)
        val syncedRemaining = if (hadActiveSession && (lastKnownRemainingMillis > 0L || reason == "Session Expired")) {
            lastKnownRemainingMillis
        } else {
            null
        }
        VpnRuntimeState.updateTelemetry {
            it.copy(
                status = ConnectionStatus.DISCONNECTED,
                upSpeedBps = 0L,
                downSpeedBps = 0L,
                durationSeconds = 0L,
                remainingTimeMillis = syncedRemaining ?: it.remainingTimeMillis,
                statusDetail = reason,
            )
        }
        if (syncedRemaining != null) {
            serviceScope.launch(Dispatchers.IO) {
                runCatching {
                    val currentPrefs = repository.loadPreferences()
                    repository.savePreferences(currentPrefs.copy(remainingMillis = syncedRemaining))
                }
            }
        }
        if (hadActiveSession && stoppedProto != ProtocolType.SSH) {
            VpnRuntimeState.log(LogLevel.INFO, "Tunnel closed ($reason)")
        }
        AdsTimerNotificationHelper.cancelTimerNotification(applicationContext)
        activeSessionProtocol = null
        activeSessionServerName = ""
        connectedSinceMs = 0L
        stopSelfSafely()
    }

    private fun cleanupActiveTunnel(clearSensitive: Boolean = true) {
        unregisterNetworkCallback()
        VpnTetheringProxy.setUpstreamSocksPort(null)
        val stoppedProto = activeSessionProtocol
        val hadTProxy = nativeTProxyActive

        runCatching { sshEngine?.stop(emitStopLogs = true) }
        sshEngine = null

        runCatching { udpHysteriaEngine?.stop(emitDisconnectLog = true) }
        udpHysteriaEngine = null

        val hadTun2Socks = tun2SocksActive || tun2SocksEngine != null
        runCatching { tun2SocksEngine?.stop() }
        tun2SocksEngine = null
        tun2SocksActive = false
        baselineUidTxBytes = 0L
        baselineUidRxBytes = 0L
        if (hadTun2Socks && stoppedProto == ProtocolType.SSH) {
            VpnRuntimeState.log(LogLevel.INFO, "tun2socks stopped", LogStyle.DEFAULT)
        }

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
        runCatching { v2rayProxyRelay?.stop() }
        v2rayProxyRelay = null
        runCatching { XrayCoreBridge.stop() }
        stopNativeProcessSafely()
        runCatching { tunInterface?.close() }
        tunInterface = null
        releaseWakeLock()
        if (clearSensitive) {
            VpnRuntimeState.clearSensitiveTerms()
        }
    }

    private fun registerNetworkCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        if (!networkCallbackRegistered.compareAndSet(false, true)) return
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.registerDefaultNetworkCallback(networkCallback)
        }.onFailure {
            networkCallbackRegistered.set(false)
        }
    }

    private fun unregisterNetworkCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        if (!networkCallbackRegistered.compareAndSet(true, false)) return
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(networkCallback)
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

    private fun logNetworkStateChange(showIfUnchanged: Boolean) {
        val stateLine = runCatching {
            val networkType = IpHunterTool.detectNetworkTransportLabel(applicationContext)
            if (networkType.isBlank() || networkType.equals("OFFLINE", ignoreCase = true)) {
                "not connected"
            } else {
                "CONNECTED to $networkType"
            }
        }.getOrDefault("not connected")
        if (showIfUnchanged || stateLine != lastNetworkStateLog) {
            VpnRuntimeState.log(LogLevel.INFO, stateLine, LogStyle.DEFAULT)
            lastNetworkStateLog = stateLine
        }
    }

    private fun resolveSelectedServerDisplayName(): String {
        return VpnRuntimeState.telemetry.value.activeServerName.trim()
            .ifBlank { getString(notificationTitleResId) }
    }

    private fun promoteToForeground(statusText: String, showChronometer: Boolean = false) {
        activeNotificationStatus = statusText
        val t = VpnRuntimeState.telemetry.value
        val notification = buildNotification(
            statusText = statusText,
            bytesIn = totalDown.get().takeIf { it > 0L } ?: t.bytesDown,
            bytesOut = totalUp.get().takeIf { it > 0L } ?: t.bytesUp,
            showChronometer = showChronometer,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(notificationId, notification)
        }
    }

    private fun updateActiveNotification(
        statusText: String,
        bytesIn: Long,
        bytesOut: Long,
        showChronometer: Boolean,
    ) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notification = buildNotification(
                statusText = statusText,
                bytesIn = bytesIn,
                bytesOut = bytesOut,
                showChronometer = showChronometer,
            )
            nm.notify(notificationId, notification)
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
                notificationChannelId,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        statusText: String,
        bytesIn: Long = 0L,
        bytesOut: Long = 0L,
        showChronometer: Boolean = false,
    ): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val reconnectIntent = Intent(this, this::class.java).apply {
            action = ACTION_RECONNECT
        }
        val reconnectPending = PendingIntent.getService(
            this,
            notificationId * 10 + 2,
            reconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val disconnectIntent = Intent(this, this::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPending = PendingIntent.getService(
            this,
            notificationId * 10 + 1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val content = buildNotificationContent(
            serverName = activeSessionServerName.ifBlank { VpnRuntimeState.telemetry.value.activeServerName },
            bytesIn = bytesIn,
            bytesOut = bytesOut,
            vpnStatus = statusText,
            fallbackTitle = getString(notificationTitleResId),
        )

        return NotificationCompat.Builder(this, notificationChannelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(content.title)
            .setContentText(content.summaryText)
            .setSubText(content.subText)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(content.title)
                    .bigText(content.expandedText),
            )
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setLocalOnly(true)
            .apply {
                val since = connectedSinceMs
                if (showChronometer && since > 0L) {
                    setWhen(since)
                    setShowWhen(true)
                    setUsesChronometer(true)
                } else {
                    setShowWhen(false)
                    setUsesChronometer(false)
                }
            }
            .addAction(0, "Reconnect", reconnectPending)
            .addAction(0, "Disconnect", disconnectPending)
            .build()
    }

    data class VpnNotificationContent(
        val title: String,
        val summaryText: String,
        val expandedText: String,
        val subText: String,
    )

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        const val ACTION_RECONNECT = "com.example.vpn.ACTION_RECONNECT"

        fun formatNotificationBytes(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe < 1024L -> "$safe B"
                safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
                safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
                else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            }
        }

        fun buildNotificationContent(
            serverName: String,
            bytesIn: Long,
            bytesOut: Long,
            vpnStatus: String,
            fallbackTitle: String = "AT NET VPN",
        ): VpnNotificationContent {
            val title = serverName.trim().ifBlank { fallbackTitle }
            val inStr = formatNotificationBytes(bytesIn)
            val outStr = formatNotificationBytes(bytesOut)
            val trafficLine = "Bytes In: $inStr  |  Bytes Out: $outStr"
            val statusLine = "VPN Status: ${vpnStatus.trim().ifBlank { "Disconnected" }}"
            return VpnNotificationContent(
                title = title,
                summaryText = trafficLine,
                expandedText = "$trafficLine\n$statusLine",
                subText = statusLine,
            )
        }

        fun readProcessLinesSafely(
            input: InputStream,
            isStopping: () -> Boolean,
            onLine: (String) -> Unit,
        ) {
            try {
                input.bufferedReader().use { reader ->
                    while (!isStopping()) {
                        val line = reader.readLine() ?: break
                        if (isStopping()) break
                        onLine(line)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: InterruptedIOException) {
                // Expected when the native process stdout pipe is closed on another thread during stop/reconnect
            } catch (_: IOException) {
                // Expected when the native process exits or its pipe is torn down
            }
        }

        fun serviceClassFor(protocol: ProtocolType): Class<out AtNetVpnService> =
            when (protocol) {
                ProtocolType.OPENVPN -> OpenVpnService::class.java
                ProtocolType.SSH -> SshVpnService::class.java
                ProtocolType.DNSTT -> DnsttVpnService::class.java
                ProtocolType.HYSTERIA2 -> UdpHysteriaVpnService::class.java
                ProtocolType.V2RAY -> V2rayVpnService::class.java
            }
    }
}
