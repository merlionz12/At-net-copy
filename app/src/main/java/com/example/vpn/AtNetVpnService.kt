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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

class AtNetVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: ConfigRepository

    private var tunInterface: ParcelFileDescriptor? = null
    private var sshEngine: SshTunnelEngine? = null
    private var openVpnEngine: OpenVpnManagementEngine? = null
    private var openVpnRelay: OpenVpnTransportRelay? = null
    private var tunForwarder: TunPacketForwarder? = null
    private var nativeTProxyActive: Boolean = false
    private var nativeProcess: Process? = null
    private var telemetryJob: Job? = null
    private var connectJob: Job? = null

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
                connectJob?.cancel()
                connectJob = serviceScope.launch {
                    connectPipeline()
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
        disconnectVpn("Disconnected")
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun validateAndPublishCapabilities(): NativeCapabilities {
        val caps = NativeBinaryLocator.inspect(applicationContext)
        VpnRuntimeState.updateTelemetry { it.copy(nativeCapabilities = caps) }
        return caps
    }

    private suspend fun connectPipeline() {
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

        val selectedRawServer = servers.firstOrNull { it.id == prefs.selectedServerId }
            ?: servers.first()
        val selectedTweak = tweaks.firstOrNull { it.id == prefs.selectedTweakId }
            ?: tweaks.first()

        val resolvedServer = if (selectedRawServer.isAutoSelect) {
            resolveBestServer(servers, selectedTweak)
        } else {
            selectedRawServer
        }

        VpnRuntimeState.updateTelemetry {
            it.copy(
                status = ConnectionStatus.CONNECTING,
                activeProtocol = resolvedServer.protocol,
                activeServerName = if (selectedRawServer.isAutoSelect) {
                    "Auto (${resolvedServer.name})"
                } else {
                    resolvedServer.name
                },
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
                        val relay = OpenVpnTransportRelay(this, serviceScope) { level, msg, style ->
                            VpnRuntimeState.log(level, msg, style)
                        }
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
                            delay(450L)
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
                )
                openVpnEngine = engine
                val assignedIp = withTimeout(25_000L) {
                    engine.start(ovpnBin, resolvedServer, selectedTweak, prefs, localRelayPort = relayPort)
                }
                val pingPort = if (selectedTweak.setupMode == SetupMode.SSL_SNI || selectedTweak.setupMode == SetupMode.SSL_PAYLOAD) {
                    resolvedServer.sslPort
                } else {
                    resolvedServer.tcpPort.takeIf { it > 0 } ?: resolvedServer.port
                }
                val ping = PublicIpChecker.measureTcpLatency(resolvedServer.host, pingPort)
                VpnRuntimeState.updateTelemetry {
                    it.copy(
                        status = ConnectionStatus.CONNECTED,
                        tunnelIp = assignedIp,
                        latencyMs = ping,
                        statusDetail = "Connected (OpenVPN)",
                    )
                }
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
            } catch (t: Throwable) {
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

        val networkType = IpHunterTool.detectNetworkTransportLabel(applicationContext)
        VpnRuntimeState.log(LogLevel.INFO, "CONNECTED to $networkType", LogStyle.DEFAULT)
        val localIp = IpHunterTool.findLanHotspotIp()
            ?: IpHunterTool.scanLocalInterfaces().firstOrNull { !it.ipAddress.startsWith("10.245.") }?.ipAddress
        if (!localIp.isNullOrBlank()) {
            VpnRuntimeState.log(LogLevel.INFO, "Ip Local: $localIp", LogStyle.DEFAULT)
        }

        val upstreamSocksPort: Int?
        try {
            upstreamSocksPort = startProtocolCore(resolvedServer, selectedTweak, prefs, caps)
        } catch (t: Throwable) {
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

        val useMapDns = resolvedServer.protocol == ProtocolType.SSH && upstreamSocksPort != null
        VpnRuntimeState.log(LogLevel.INFO, "starting tunnel service", LogStyle.DEFAULT)
        VpnRuntimeState.log(LogLevel.INFO, "Routes: 0.0.0.0/0", LogStyle.DEFAULT)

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

        val startedNativeTun = if (upstreamSocksPort != null && caps.hasHevSocks5Tunnel && TProxyService.isLibraryLoaded) {
            startHevSocks5Tunnel(
                tun = tun,
                socksPort = upstreamSocksPort,
                isTcpOnlySocks = (resolvedServer.protocol == ProtocolType.SSH),
            )
        } else {
            false
        }

        if (!startedNativeTun) {
            val forwarder = TunPacketForwarder(
                vpnService = this,
                tunFd = tun,
                upstreamSocksPort = upstreamSocksPort,
                primaryDns = prefs.customDnsPrimary.ifBlank { "1.1.1.1" },
                scope = serviceScope,
                onTrafficBytes = { upDelta, downDelta ->
                    totalUp.addAndGet(upDelta)
                    totalDown.addAndGet(downDelta)
                },
                onLog = { level, msg -> VpnRuntimeState.log(level, msg) },
            )
            tunForwarder = forwarder
            forwarder.start()
        }

        if (resolvedServer.protocol == ProtocolType.HYSTERIA2) {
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
    ): Boolean {
        return runCatching {
            val configFile = TProxyService.writeHevConfigYaml(
                targetFile = File(filesDir, "hev_tproxy.yml"),
                mtu = 1500,
                tunnelIpv4 = "10.245.240.101",
                socksHost = "127.0.0.1",
                socksPort = socksPort,
                udpMode = if (isTcpOnlySocks) "tcp" else "udp",
                enableMapDns = isTcpOnlySocks,
                mapDnsAddress = "198.18.0.2",
            )
            val ok = TProxyService.TProxyStartService(configFile.absolutePath, tun.fd)
            nativeTProxyActive = ok
            if (!ok) {
                VpnRuntimeState.log(
                    LogLevel.WARN,
                    "TProxyStartService returned false; falling back to Kotlin TUN forwarder",
                    LogStyle.WARNING,
                )
            }
            ok
        }.getOrElse { err ->
            VpnRuntimeState.log(
                LogLevel.WARN,
                "libhev-socks5-tunnel.so error (${err.message}); falling back to Kotlin TUN forwarder",
                LogStyle.WARNING,
            )
            false
        }
    }

    private suspend fun resolveBestServer(
        servers: List<ServerProfile>,
        tweak: TweakProfile,
    ): ServerProfile {
        val candidates = servers.filter { !it.isAutoSelect }
        val compatible = when {
            tweak.targetProtocol != null ->
                candidates.filter { it.protocol == tweak.targetProtocol }
            else ->
                candidates.filter { it.protocol in tweak.supportedProtocols }
        }.ifEmpty { candidates }
        if (compatible.isEmpty()) return servers.first()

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
                engine.start(server, tweak, localSocksPort = socksPort)
                socksPort
            }

            ProtocolType.V2RAY -> {
                val xrayValidation = caps.validations.firstOrNull { it.name.contains("libv2ray") }
                if (!caps.hasXrayAar && !XrayCoreBridge.isAvailable()) {
                    throw IllegalStateException(
                        "libv2ray.aar unavailable: ${xrayValidation?.detail ?: "class not found"}",
                    )
                }
                if (!caps.hasXrayAar && xrayValidation != null) {
                    VpnRuntimeState.log(
                        LogLevel.WARN,
                        "libv2ray.aar notice (${xrayValidation.detail}); attempting direct core init",
                        LogStyle.WARNING,
                    )
                }
                val baseJson = when {
                    tweak.v2rayUseUri && tweak.v2rayUri.isNotBlank() ->
                        V2RayJsonConverter.convertUriToJson(tweak.v2rayUri)
                    server.v2rayFullJson.isNotBlank() -> server.v2rayFullJson
                    server.v2rayRawUri.isNotBlank() -> V2RayJsonConverter.convertUriToJson(server.v2rayRawUri)
                    else -> throw IllegalArgumentException("No V2Ray URI or JSON provided for ${server.name}")
                }
                val tweakedJson = V2RayJsonConverter.applyTweakToXrayJson(baseJson, tweak, server.host)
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
                    throw IllegalStateException("XrayCoreBridge failed to start libv2ray.aar loop")
                }
                val liveVer = XrayCoreBridge.coreVersion().ifBlank { caps.xrayCoreVersion }
                VpnRuntimeState.log(
                    LogLevel.PROTOCOL,
                    "libv2ray.aar ($liveVer) listening on :$socksPort (${finalJson.length}B config)",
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
                            lower.contains("connected") && !lower.contains("disconnected") -> {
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

                // If SSH credentials are present (AT NET DNSTT server form), tunnel SSH over DNSTT
                if (server.username.isNotBlank()) {
                    val dnsttForwardPort = socksPort + 1
                    val cmd = listOf(dnsttBin.absolutePath) +
                        transportFlag +
                        listOf("-pubkey", server.publicKey, server.nameserverDomain, "127.0.0.1:$dnsttForwardPort")
                    launchNativeProcess(cmd, "DNSTT")
                    delay(450L)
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
                    socksPort
                }
            }

            ProtocolType.OPENVPN -> null
        }
    }

    private fun buildHysteriaConfigJson(server: ServerProfile, tweak: TweakProfile, socksPort: Int): String {
        val serverEndpoint = if (server.portHoppingRange.isNotBlank()) {
            "${server.host}:${server.portHoppingRange}"
        } else {
            "${server.host}:${server.port}"
        }
        val root = JSONObject()
            .put("server", serverEndpoint)
            .put("auth", server.password)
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
            VpnRuntimeState.log(LogLevel.PROTOCOL, "Executing validated $tag binary: ${command.first()}", LogStyle.DEFAULT)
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
        VpnRuntimeState.log(LogLevel.INFO, "Tunnel closed ($reason)")
        stopSelfSafely()
    }

    private fun cleanupActiveTunnel() {
        VpnTetheringProxy.setUpstreamSocksPort(null)
        if (nativeTProxyActive) {
            runCatching { TProxyService.TProxyStopService() }
            nativeTProxyActive = false
        }
        runCatching { tunForwarder?.stop() }
        tunForwarder = null
        runCatching { openVpnEngine?.stop() }
        openVpnEngine = null
        runCatching { openVpnRelay?.stop() }
        openVpnRelay = null
        runCatching { sshEngine?.stop() }
        sshEngine = null
        runCatching { XrayCoreBridge.stop() }
        runCatching { nativeProcess?.destroy() }
        nativeProcess = null
        runCatching { tunInterface?.close() }
        tunInterface = null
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
