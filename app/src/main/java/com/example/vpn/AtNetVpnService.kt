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

    private val totalUp = AtomicLong(0L)
    private val totalDown = AtomicLong(0L)
    private var prevUp = 0L
    private var prevDown = 0L

    override fun onCreate() {
        super.onCreate()
        repository = ConfigRepository(applicationContext)
        ensureNotificationChannel()
        validateAndPublishCapabilities()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                disconnectVpn("Disconnected")
            }
            ACTION_CONNECT, null -> {
                promoteToForeground("Connecting...")
                val previousJob = connectJob
                val attemptId = connectAttemptCounter.incrementAndGet()
                connectJob = serviceScope.launch {
                    runCatching { previousJob?.cancelAndJoin() }
                    if (attemptId == connectAttemptCounter.get()) {
                        connectPipeline(attemptId)
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        disconnectVpn("VPN permission revoked")
        super.onRevoke()
    }

    override fun onDestroy() {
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

    private suspend fun connectPipeline(attemptId: Long) {
        cleanupActiveTunnel()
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

        val resolvedServer: ServerProfile
        val displayServerName: String
        if (isV2rayTweak) {
            // Never read Server Spinner when V2Ray is selected in Payload Spinner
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
            val targetHost = if (selectedTweak.v2rayUseUri) {
                uriHost
            } else {
                selectedTweak.v2rayAddress.trim().takeUnless { it == "[host]" }.orEmpty()
            }
            val targetPort = if (selectedTweak.v2rayUseUri) {
                uriPort
            } else {
                selectedTweak.v2rayPort.takeIf { it > 0 } ?: 443
            }
            resolvedServer = ServerProfile(
                id = selectedTweak.id,
                name = selectedTweak.name,
                countryCode = "UN",
                isCustom = true,
                protocol = ProtocolType.V2RAY,
                host = targetHost,
                port = targetPort,
                sslPort = targetPort,
                v2rayRawUri = if (selectedTweak.v2rayUseUri) selectedTweak.v2rayUri else "",
            )
            displayServerName = selectedTweak.name
        } else {
            val compatibleProtocols = selectedTweak.compatibleProtocols()
            val compatibleServers = servers.filter { it.isAutoSelect || it.protocol in compatibleProtocols }
            val concreteCompatible = compatibleServers.filter { !it.isAutoSelect }
            val rawServer = compatibleServers.firstOrNull { it.id == prefs.selectedServerId }
                ?: concreteCompatible.firstOrNull()
                ?: compatibleServers.firstOrNull()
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
            resolvedServer = if (rawServer.isAutoSelect) {
                resolveBestServer(concreteCompatible, selectedTweak) ?: concreteCompatible.first()
            } else {
                rawServer
            }
            displayServerName = resolvedServer.name
        }

        activeSessionProtocol = resolvedServer.protocol
        VpnRuntimeState.setSensitiveTerms(
            listOf(
                selectedTweak.sniHost,
                selectedTweak.wsHost,
                selectedTweak.customPayload,
                resolvedServer.host.takeIf { selectedTweak.sniHost.contains("[host]") }.orEmpty(),
            ),
        )
        if (prefs.wakeLockEnabled) {
            acquireWakeLock()
        }

        VpnRuntimeState.updateTelemetry {
            it.copy(
                status = ConnectionStatus.CONNECTING,
                activeProtocol = resolvedServer.protocol,
                activeServerName = displayServerName,
                activeTweakName = selectedTweak.name,
                bytesUp = 0L,
                bytesDown = 0L,
                upSpeedBps = 0L,
                downSpeedBps = 0L,
                durationSeconds = 0L,
                statusDetail = "Validating & starting ${resolvedServer.protocol.badgeLabel}...",
            )
        }

        if (resolvedServer.protocol == ProtocolType.OPENVPN) {
            try {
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
                    onConnectionLost = { reason ->
                        serviceScope.launch {
                            if (VpnRuntimeState.telemetry.value.status == ConnectionStatus.CONNECTED) {
                                cleanupActiveTunnel()
                                VpnRuntimeState.updateTelemetry {
                                    it.copy(
                                        status = ConnectionStatus.ERROR,
                                        upSpeedBps = 0L,
                                        downSpeedBps = 0L,
                                        statusDetail = reason,
                                    )
                                }
                                stopSelfSafely()
                            }
                        }
                    },
                )
                openVpnEngine = engine
                val assignedIp = withTimeout(35_000L) {
                    engine.start(ovpnBin, resolvedServer, selectedTweak, prefs, localRelayPort = relayPort)
                }
                val ovpnRemote = com.example.data.converter.OpenVpnConfigNormalizer
                    .extractRemoteEndpoint(resolvedServer.ovpnRawContent)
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
                val pingHost = ovpnRemote?.host?.takeIf { it.isNotBlank() && resolvedServer.host.isBlank() }
                    ?: resolvedServer.host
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
                return
            } catch (timeout: TimeoutCancellationException) {
                if (attemptId != connectAttemptCounter.get()) return
                val errMsg = "OpenVPN handshake timed out (35s)"
                VpnRuntimeState.log(LogLevel.ERROR, errMsg, LogStyle.ERROR)
                cleanupActiveTunnel()
                VpnRuntimeState.updateTelemetry {
                    it.copy(status = ConnectionStatus.ERROR, statusDetail = errMsg)
                }
                stopSelfSafely()
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                if (attemptId != connectAttemptCounter.get()) return
                val errMsg = t.message ?: t.javaClass.simpleName
                VpnRuntimeState.log(LogLevel.ERROR, "OpenVPN startup error: $errMsg", LogStyle.ERROR)
                cleanupActiveTunnel()
                VpnRuntimeState.updateTelemetry {
                    it.copy(
                        status = ConnectionStatus.ERROR,
                        statusDetail = errMsg,
                    )
                }
                stopSelfSafely()
                return
            }
        }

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

        val upstreamSocksPort: Int?
        try {
            upstreamSocksPort = startProtocolCore(resolvedServer, selectedTweak, prefs, caps)
        } catch (timeout: TimeoutCancellationException) {
            if (attemptId != connectAttemptCounter.get()) return
            val errMsg = "${resolvedServer.protocol.badgeLabel} connection timed out"
            VpnRuntimeState.log(LogLevel.ERROR, errMsg, LogStyle.ERROR)
            cleanupActiveTunnel()
            VpnRuntimeState.updateTelemetry {
                it.copy(status = ConnectionStatus.ERROR, statusDetail = errMsg)
            }
            stopSelfSafely()
            return
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            if (attemptId != connectAttemptCounter.get()) return
            val errMsg = t.message ?: t.javaClass.simpleName
            VpnRuntimeState.log(LogLevel.ERROR, "Connection error: $errMsg", LogStyle.ERROR)
            cleanupActiveTunnel()
            VpnRuntimeState.updateTelemetry {
                it.copy(
                    status = ConnectionStatus.ERROR,
                    statusDetail = errMsg,
                )
            }
            stopSelfSafely()
            return
        }
        VpnTetheringProxy.setUpstreamSocksPort(upstreamSocksPort)

        if (upstreamSocksPort == null) {
            val msg = "No local SOCKS5 upstream available from built-in jniLibs core"
            VpnRuntimeState.log(LogLevel.ERROR, msg, LogStyle.ERROR)
            cleanupActiveTunnel()
            VpnRuntimeState.updateTelemetry {
                it.copy(status = ConnectionStatus.ERROR, statusDetail = msg)
            }
            stopSelfSafely()
            return
        }
        if (!TProxyService.isLibraryLoaded || !caps.hasHevSocks5Tunnel) {
            val msg = "Built-in libhev-socks5-tunnel.so failed to load (${TProxyService.loadError ?: "missing in jniLibs"})"
            VpnRuntimeState.log(LogLevel.ERROR, msg, LogStyle.ERROR)
            cleanupActiveTunnel()
            VpnRuntimeState.updateTelemetry {
                it.copy(status = ConnectionStatus.ERROR, statusDetail = msg)
            }
            stopSelfSafely()
            return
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
        if (tun == null) {
            VpnRuntimeState.updateTelemetry {
                it.copy(
                    status = ConnectionStatus.ERROR,
                    statusDetail = "Failed to establish Android TUN interface",
                )
            }
            VpnRuntimeState.log(LogLevel.ERROR, "VpnService.Builder.establish() returned null", LogStyle.ERROR)
            stopSelfSafely()
            return
        }
        tunInterface = tun

        val startedTun = startHevSocks5Tunnel(
            tun = tun,
            socksPort = upstreamSocksPort,
            isTcpOnlySocks = isTcpOnlySocks,
            enableMapDns = useMapDns,
        )
        if (!startedTun) {
            val msg = "libhev-socks5-tunnel.so failed to start TUN service"
            VpnRuntimeState.log(LogLevel.ERROR, msg, LogStyle.ERROR)
            cleanupActiveTunnel()
            VpnRuntimeState.updateTelemetry {
                it.copy(status = ConnectionStatus.ERROR, statusDetail = msg)
            }
            stopSelfSafely()
            return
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

    private suspend fun resolveBestServer(
        servers: List<ServerProfile>,
        tweak: TweakProfile,
    ): ServerProfile? {
        val allowedProtocols = tweak.compatibleProtocols()
        val compatible = servers.filter { !it.isAutoSelect && it.protocol in allowedProtocols }
        if (compatible.isEmpty()) return null

        VpnRuntimeState.log(LogLevel.INFO, "Auto Select probing ${compatible.size} server nodes...")
        var best = compatible.first()
        var bestPing = Long.MAX_VALUE
        for (node in compatible) {
            val ping = PublicIpChecker.measureTcpLatency(node.host, node.port, timeoutMs = 1500)
            if (ping != null && ping < bestPing) {
                bestPing = ping
                best = node
            }
        }
        VpnRuntimeState.log(
            LogLevel.INFO,
            "Auto Select picked ${best.name} (${if (bestPing < Long.MAX_VALUE) "${bestPing}ms" else "default"})",
        )
        return best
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
                    VpnRuntimeState.log(LogLevel.WARN, "Session time expired. Disconnecting tunnel.")
                    disconnectVpn("Session Expired")
                    break
                }
            }
        }
    }

    private fun disconnectVpn(reason: String) {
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
        cleanupActiveTunnel()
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

    private fun cleanupActiveTunnel() {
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
        VpnRuntimeState.clearSensitiveTerms()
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
