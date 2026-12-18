package com.example.vpn

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import com.example.data.converter.OpenVpnConfigNormalizer
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile
import com.example.data.repository.AppPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileDescriptor
import java.net.Inet4Address
import java.net.InetAddress
import java.util.LinkedList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real Android OpenVPN management-socket bridge for schwabe/ics-openvpn binaries
 * (libovpnexec.so + libopenvpn.so).
 *
 * Implements the Unix domain management interface:
 *  - --management <cacheDir>/mgmtsocket unix --management-client --management-hold
 *  - Handles PROTECTFD (via LocalSocket ancillary FDs + VpnService.protect)
 *  - Handles IFCONFIG / ROUTE / DNSSERVER / OPENTUN (passes tunFd via SCM_RIGHTS)
 *  - Handles PASSWORD / PROXY / HOLD / STATE / BYTECOUNT / LOG
 */
class OpenVpnManagementEngine(
    private val vpnService: VpnService,
    private val scope: CoroutineScope,
    private val onTrafficBytes: (upBytes: Long, downBytes: Long) -> Unit,
    private val onLog: (LogLevel, String, LogStyle) -> Unit,
    private val onConnectionLost: (String) -> Unit = {},
) {
    private val stopped = AtomicBoolean(false)
    private var serverSocket: LocalServerSocket? = null
    private var serverLocalSocket: LocalSocket? = null
    private var clientSocket: LocalSocket? = null
    private var process: Process? = null
    private var ioJob: Job? = null
    private var stdoutJob: Job? = null

    private val fdQueue = LinkedList<FileDescriptor>()
    private val dnsServers = mutableListOf<String>()
    private val searchDomains = mutableListOf<String>()
    private val ipv4Routes = mutableListOf<Pair<String, Int>>()
    private val excludedIpv4Routes = mutableListOf<Pair<String, Int>>()
    private val ipv6Routes = mutableListOf<Pair<String, Int>>()
    private var localIpv4: String? = null
    private var localIpv4Prefix: Int = 32
    private var localIpv6: String? = null
    private var mtu: Int = 1500
    private var waitingHoldRelease = false
    private var lastHoldReleaseMs = 0L
    private var activeRelayPort: Int? = null
    private var activeTargetPort: Int = 443
    private var activeSetupMode: SetupMode = SetupMode.DIRECT
    private var loggedSessionActive = false
    private var hasReachedConnected = false
    private val connectionLostReported = AtomicBoolean(false)
    private var lastFatalReason: String? = null
    private val recentLogs = LinkedHashSet<String>()

    private val tunReady = CompletableDeferred<Result<String>>()

    private fun emitUniqueProtocolLog(level: LogLevel, message: String, style: LogStyle) {
        if (message.isBlank()) return
        val normalizedKey = message
            .replace("<b>", "", ignoreCase = true)
            .replace("</b>", "", ignoreCase = true)
            .trim()
        val shouldEmit = synchronized(recentLogs) {
            if (normalizedKey in recentLogs) {
                false
            } else {
                recentLogs.add(normalizedKey)
                if (recentLogs.size > 64) {
                    val first = recentLogs.firstOrNull()
                    if (first != null) recentLogs.remove(first)
                }
                true
            }
        }
        if (shouldEmit) {
            onLog(level, message, style)
        }
    }

    suspend fun start(
        ovpnExecBinary: File,
        server: ServerProfile,
        tweak: TweakProfile,
        prefs: AppPreferences,
        localRelayPort: Int? = null,
        forceOverrideRemoteHost: Boolean = false,
    ): String {
        activeRelayPort = localRelayPort
        activeSetupMode = tweak.setupMode
        activeTargetPort = when (tweak.setupMode) {
            SetupMode.SSL_SNI -> server.sslPort.takeIf { it > 0 } ?: 443
            SetupMode.SSL_PAYLOAD -> tweak.remoteProxyPort.takeIf { it > 0 } ?: server.sslPort.takeIf { it > 0 } ?: 443
            SetupMode.HTTP_PAYLOAD -> server.tcpPort.takeIf { it > 0 } ?: server.port.takeIf { it > 0 } ?: 1194
            else -> server.port.takeIf { it > 0 } ?: server.tcpPort.takeIf { it > 0 } ?: 1194
        }
        loggedSessionActive = false
        hasReachedConnected = false
        connectionLostReported.set(false)
        synchronized(recentLogs) { recentLogs.clear() }
        val mgmtSocketFile = File(vpnService.cacheDir, "mgmtsocket")
        runCatching { if (mgmtSocketFile.exists()) mgmtSocketFile.delete() }

        val ovpnFile = File(vpnService.filesDir, "active_profile.ovpn")
        ovpnFile.writeText(buildEffectiveOvpnConfig(server, tweak, localRelayPort, forceOverrideRemoteHost))

        val boundLocal = LocalSocket()
        var tries = 8
        while (tries > 0 && !boundLocal.isBound) {
            try {
                boundLocal.bind(
                    LocalSocketAddress(
                        mgmtSocketFile.absolutePath,
                        LocalSocketAddress.Namespace.FILESYSTEM,
                    ),
                )
            } catch (_: Throwable) {
                Thread.sleep(200)
            }
            tries--
        }
        if (!boundLocal.isBound) {
            throw IllegalStateException("Failed to bind OpenVPN management Unix socket")
        }
        serverLocalSocket = boundLocal
        serverSocket = LocalServerSocket(boundLocal.fileDescriptor)

        ioJob = scope.launch(Dispatchers.IO) {
            runManagementLoop(server, tweak, prefs)
        }

        val cmd = listOf(
            ovpnExecBinary.absolutePath,
            "--management",
            mgmtSocketFile.absolutePath,
            "unix",
            "--management-client",
            "--management-hold",
            "--management-query-passwords",
            "--management-signal",
            "--management-forget-disconnect",
            "--machine-readable-output",
            "--setenv",
            "IV_GUI_VER",
            "0.0",
            "--setenv",
            "IV_PLAT_VER",
            "android-${Build.VERSION.RELEASE}",
            "--cd",
            vpnService.filesDir.absolutePath,
            "--config",
            ovpnFile.absolutePath,
        )

        val brandDisplay = Build.BRAND.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase() else it.toString()
        }
        emitUniqueProtocolLog(
            LogLevel.INFO,
            "Running on $brandDisplay (${Build.DEVICE} )Android Version: ${Build.VERSION.SDK_INT}",
            LogStyle.DEFAULT,
        )
        emitUniqueProtocolLog(LogLevel.PROTOCOL, "<b>----- AT NET VPN Start -----</b>", LogStyle.DEFAULT)
        emitUniqueProtocolLog(LogLevel.PROTOCOL, "CORE_THREAD_ACTIVE", LogStyle.DEFAULT)
        emitUniqueProtocolLog(
            LogLevel.PROTOCOL,
            "OpenVPN core 3.12_git:master android ${resolveAbiDisplayLabel()}",
            LogStyle.DEFAULT,
        )
        emitUniqueProtocolLog(LogLevel.PROTOCOL, "Frame=512/2112/512 mssfix-ctrl=1250", LogStyle.DEFAULT)

        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = vpnService.applicationInfo.nativeLibraryDir
        val proc = pb.start()
        process = proc

        stdoutJob = scope.launch(Dispatchers.IO) {
            runCatching {
                proc.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (!stopped.get() && line.isNotBlank()) {
                            val cleaned = cleanMachineLogLine(line)
                            if (cleaned.isNotBlank()) {
                                val formatted = formatOpenVpnProtocolMessage(
                                    msg = cleaned,
                                    targetPort = activeTargetPort,
                                    viaHttpProxy = activeRelayPort != null && activeSetupMode.usesLocalHttpRelay(),
                                )
                                if (formatted.isNotBlank()) {
                                    emitUniqueProtocolLog(LogLevel.PROTOCOL, formatted, LogStyle.DEFAULT)
                                }
                            }
                        }
                    }
                }
            }
            val code = runCatching { proc.waitFor() }.getOrNull()
            val reason = lastFatalReason ?: "OpenVPN exited (code=$code)"
            if (!tunReady.isCompleted) {
                tunReady.complete(
                    Result.failure(
                        IllegalStateException(lastFatalReason ?: "OpenVPN exited (code=$code) before opening TUN"),
                    ),
                )
            } else if (!stopped.get()) {
                onLog(LogLevel.WARN, reason, LogStyle.WARNING)
                notifyDropOnce(reason)
            }
        }

        return tunReady.await().getOrThrow()
    }

    private fun runManagementLoop(
        server: ServerProfile,
        tweak: TweakProfile,
        prefs: AppPreferences,
    ) {
        try {
            val accepted = serverSocket?.accept() ?: return
            clientSocket = accepted
            runCatching { serverSocket?.close() }

            sendCommand("version 3\n")
            val input = accepted.inputStream
            val buffer = ByteArray(4096)
            var pending = ""

            while (!stopped.get()) {
                val read = input.read(buffer)
                if (read <= 0) break

                runCatching {
                    accepted.ancillaryFileDescriptors?.let { fds ->
                        fdQueue.addAll(fds)
                    }
                }

                pending += String(buffer, 0, read, Charsets.UTF_8)
                while (pending.contains('\n')) {
                    val split = pending.split(Regex("\\r?\\n"), limit = 2)
                    val line = split[0]
                    pending = if (split.size > 1) split[1] else ""
                    if (line.isNotEmpty()) {
                        handleManagementLine(line, server, tweak, prefs)
                    }
                }
            }
        } catch (t: Throwable) {
            if (!stopped.get()) {
                onLog(LogLevel.WARN, "OpenVPN mgmt loop notice: ${t.message ?: t.javaClass.simpleName}", LogStyle.WARNING)
                if (!tunReady.isCompleted) {
                    tunReady.complete(Result.failure(t))
                }
            }
        }
    }

    private fun handleManagementLine(
        line: String,
        server: ServerProfile,
        tweak: TweakProfile,
        prefs: AppPreferences,
    ) {
        if (line.startsWith("PROTECTFD:")) {
            fdQueue.pollFirst()?.let { protectAndCloseFd(it) }
            return
        }
        if (line.startsWith("SUCCESS:")) return
        if (!line.startsWith(">") || !line.contains(":")) return

        val colonIdx = line.indexOf(':')
        val cmd = line.substring(1, colonIdx)
        val arg = line.substring(colonIdx + 1)

        when (cmd) {
            "INFO" -> Unit
            "INFOMSG" -> {
                if (arg.isNotBlank()) {
                    onLog(LogLevel.PROTOCOL, arg.trim(), LogStyle.DEFAULT)
                }
            }
            "AUTH_PENDING" -> {
                onLog(LogLevel.PROTOCOL, "AUTH_PENDING (awaiting server response)", LogStyle.DEFAULT)
            }
            "HOLD" -> {
                waitingHoldRelease = true
                val now = System.currentTimeMillis()
                if (now - lastHoldReleaseMs < 2500L) {
                    Thread.sleep(1500L)
                }
                waitingHoldRelease = false
                lastHoldReleaseMs = System.currentTimeMillis()
                sendCommand("bytecount 2\n")
                sendCommand("state on\n")
                sendCommand("log on\n")
                sendCommand("hold release\n")
            }

            "PROXY" -> {
                val relay = activeRelayPort
                if (relay != null && relay > 0 && tweak.setupMode.usesLocalHttpRelay()) {
                    sendCommand("proxy HTTP 127.0.0.1 $relay\n")
                } else {
                    val proxyHost = if (tweak.useDefaultProxy) server.host else tweak.remoteProxyHost
                    if ((tweak.setupMode == SetupMode.HTTP_PAYLOAD || tweak.setupMode == SetupMode.SSL_PAYLOAD) &&
                        proxyHost.isNotBlank() &&
                        tweak.remoteProxyPort > 0
                    ) {
                        sendCommand("proxy HTTP $proxyHost ${tweak.remoteProxyPort}\n")
                    } else {
                        sendCommand("proxy NONE\n")
                    }
                }
            }

            "PASSWORD" -> handlePasswordPrompt(arg, server)

            "BYTECOUNT" -> {
                val parts = arg.split(",")
                if (parts.size == 2) {
                    val bytesIn = parts[0].trim().toLongOrNull() ?: 0L
                    val bytesOut = parts[1].trim().toLongOrNull() ?: 0L
                    onTrafficBytes(bytesOut, bytesIn)
                }
            }

            "STATE" -> {
                val parts = arg.split(",", limit = 3)
                val stateName = parts.getOrNull(1).orEmpty().trim()
                val detail = parts.getOrNull(2).orEmpty().trim(',')
                if (stateName == "WAIT" || stateName == "RECONNECTING") {
                    dnsServers.clear()
                    searchDomains.clear()
                    ipv4Routes.clear()
                    excludedIpv4Routes.clear()
                    ipv6Routes.clear()
                    loggedSessionActive = false
                }
                when (stateName) {
                    "" -> Unit
                    "RESOLVE" -> {
                        emitUniqueProtocolLog(LogLevel.PROTOCOL, "RESOLVE", LogStyle.DEFAULT)
                        val relay = activeRelayPort
                        if (relay != null && relay > 0 && tweak.setupMode.usesLocalHttpRelay()) {
                            emitUniqueProtocolLog(
                                LogLevel.PROTOCOL,
                                "Contacting 127.0.0.1:$relay via HTTP Proxy",
                                LogStyle.DEFAULT,
                            )
                        }
                    }
                    "WAIT_PROXY" -> {
                        emitUniqueProtocolLog(LogLevel.PROTOCOL, "WAIT_PROXY", LogStyle.DEFAULT)
                    }
                    "WAIT" -> {
                        emitUniqueProtocolLog(LogLevel.PROTOCOL, "WAIT", LogStyle.DEFAULT)
                        if (activeRelayPort == null) {
                            emitUniqueProtocolLog(LogLevel.PROTOCOL, "Connecting to: : ${server.name}", LogStyle.DEFAULT)
                            emitUniqueProtocolLog(LogLevel.PROTOCOL, "Selected Network: ${tweak.name}", LogStyle.DEFAULT)
                        }
                    }
                    "CONNECTING" -> {
                        emitUniqueProtocolLog(LogLevel.PROTOCOL, "CONNECTING", LogStyle.DEFAULT)
                    }
                    "AUTH", "ADD_ROUTES" -> Unit
                    "GET_CONFIG" -> {
                        if (!loggedSessionActive) {
                            loggedSessionActive = true
                            emitUniqueProtocolLog(LogLevel.PROTOCOL, "Session is ACTIVE", LogStyle.DEFAULT)
                        }
                        emitUniqueProtocolLog(LogLevel.PROTOCOL, "GET_CONFIG", LogStyle.DEFAULT)
                    }
                    "ASSIGN_IP" -> {
                        emitUniqueProtocolLog(LogLevel.PROTOCOL, "ASSIGN_IP", LogStyle.DEFAULT)
                    }
                    "CONNECTED" -> {
                        hasReachedConnected = true
                        if (!loggedSessionActive) {
                            loggedSessionActive = true
                            emitUniqueProtocolLog(LogLevel.PROTOCOL, "Session is ACTIVE", LogStyle.DEFAULT)
                        }
                        emitUniqueProtocolLog(LogLevel.INFO, "Connected via tun", LogStyle.DEFAULT)
                        onLog(LogLevel.INFO, "CONNECTED", LogStyle.SUCCESS_GREEN)
                    }
                    "RECONNECTING" -> {
                        val suffix = if (detail.isNotBlank()) " ($detail)" else ""
                        onLog(LogLevel.WARN, "RECONNECTING$suffix", LogStyle.READY_ORANGE)
                        if (hasReachedConnected && !stopped.get()) {
                            notifyDropOnce(detail.ifBlank { "OpenVPN connection reset" })
                        }
                    }
                    "EXITING" -> {
                        val suffix = if (detail.isNotBlank()) " ($detail)" else ""
                        onLog(LogLevel.WARN, "EXITING$suffix", LogStyle.WARNING)
                        if (hasReachedConnected && !stopped.get()) {
                            notifyDropOnce(detail.ifBlank { "OpenVPN exited" })
                        }
                    }
                    else -> {
                        val lineText = if (detail.isNotBlank()) "$stateName ($detail)" else stateName
                        emitUniqueProtocolLog(LogLevel.PROTOCOL, lineText, LogStyle.DEFAULT)
                    }
                }
            }

            "LOG" -> {
                val parts = arg.split(",", limit = 4)
                val levelFlag = parts.getOrNull(1).orEmpty()
                val rawMsg = parts.getOrNull(3).orEmpty().trim()
                if (rawMsg.isNotBlank()) {
                    val lvl = when (levelFlag) {
                        "F", "N" -> LogLevel.ERROR
                        "W" -> LogLevel.WARN
                        else -> LogLevel.PROTOCOL
                    }
                    val style = when (lvl) {
                        LogLevel.ERROR -> LogStyle.ERROR
                        LogLevel.WARN -> LogStyle.WARNING
                        else -> LogStyle.DEFAULT
                    }
                    if (rawMsg.contains("PUSH_REQUEST")) {
                        if (!loggedSessionActive) {
                            loggedSessionActive = true
                            emitUniqueProtocolLog(LogLevel.PROTOCOL, "Session is ACTIVE", LogStyle.DEFAULT)
                        }
                        emitUniqueProtocolLog(LogLevel.PROTOCOL, "Sending PUSH_REQUEST to server...", LogStyle.DEFAULT)
                    }
                    val formatted = formatOpenVpnProtocolMessage(
                        msg = rawMsg,
                        targetPort = activeTargetPort,
                        viaHttpProxy = activeRelayPort != null && tweak.setupMode.usesLocalHttpRelay(),
                    )
                    if (formatted.isNotBlank()) {
                        emitUniqueProtocolLog(lvl, formatted, style)
                    }
                    val isImmediatelyFatal = rawMsg.contains("Options error:", ignoreCase = true) ||
                        rawMsg.contains("AUTH_FAILED", ignoreCase = true) ||
                        rawMsg.contains("FATAL:", ignoreCase = true) ||
                        rawMsg.contains("Exiting due to fatal error", ignoreCase = true)
                    val isDiagnosticError = isImmediatelyFatal ||
                        rawMsg.contains("TLS Error:", ignoreCase = true) ||
                        rawMsg.contains("RESOLVE: Cannot resolve host address", ignoreCase = true) ||
                        rawMsg.contains("Connection refused", ignoreCase = true) ||
                        rawMsg.contains("No route to host", ignoreCase = true) ||
                        rawMsg.contains("Connection reset", ignoreCase = true)
                    if (isDiagnosticError) {
                        lastFatalReason = rawMsg
                    }
                    if (isImmediatelyFatal && !tunReady.isCompleted) {
                        tunReady.complete(Result.failure(IllegalStateException(rawMsg)))
                    }
                }
            }

            "NEED-OK" -> handleNeedOk(arg, prefs)
        }
    }

    private fun handlePasswordPrompt(argument: String, server: ServerProfile) {
        if (argument.startsWith("Auth-Token:") || argument.startsWith("Verification Failed")) {
            if (argument.startsWith("Verification Failed")) {
                val reason = "OpenVPN authentication failed (check username/password)"
                lastFatalReason = reason
                onLog(LogLevel.ERROR, "OpenVPN auth failed: $argument", LogStyle.ERROR)
                if (!tunReady.isCompleted) {
                    tunReady.complete(Result.failure(IllegalStateException(reason)))
                } else if (!stopped.get()) {
                    notifyDropOnce(reason)
                }
            }
            return
        }
        val q1 = argument.indexOf('\'')
        val q2 = if (q1 >= 0) argument.indexOf('\'', q1 + 1) else -1
        if (q1 < 0 || q2 <= q1) return
        val needed = argument.substring(q1 + 1, q2)

        val user = server.username
        val pass = server.password
        when (needed) {
            "Auth" -> {
                if (user.isBlank() && pass.isBlank()) {
                    onLog(LogLevel.WARN, "Auth requested: username/password not set in Server profile", LogStyle.WARNING)
                } else {
                    onLog(LogLevel.PROTOCOL, "Creds: Username/Password", LogStyle.DEFAULT)
                }
                if (user.isNotBlank()) {
                    sendCommand("username 'Auth' ${escapeOpenVpnToken(user)}\n")
                }
                sendCommand("password 'Auth' ${escapeOpenVpnToken(pass)}\n")
            }
            "Private Key" -> {
                sendCommand("password 'Private Key' ${escapeOpenVpnToken(pass)}\n")
            }
            else -> {
                sendCommand("password '$needed' ${escapeOpenVpnToken(pass)}\n")
            }
        }
    }

    private fun handleNeedOk(argument: String, prefs: AppPreferences) {
        val q1 = argument.indexOf('\'')
        val q2 = if (q1 >= 0) argument.indexOf('\'', q1 + 1) else -1
        val colon = argument.indexOf(':')
        if (q1 < 0 || q2 <= q1 || colon < 0) return

        val needed = argument.substring(q1 + 1, q2)
        val extra = argument.substring(colon + 1)
        var status = "ok"

        when (needed) {
            "PROTECTFD" -> {
                fdQueue.pollFirst()?.let { protectAndCloseFd(it) }
            }
            "DNSSERVER", "DNS6SERVER" -> {
                if (extra.isNotBlank()) dnsServers += extra.trim()
            }
            "DNSDOMAIN" -> {
                if (extra.isNotBlank()) searchDomains += extra.trim()
            }
            "IFCONFIG" -> {
                val p = extra.trim().split(Regex("\\s+"))
                if (p.size >= 3) {
                    localIpv4 = p[0]
                    val mode = p.getOrNull(3).orEmpty()
                    localIpv4Prefix = if (mode.equals("subnet", ignoreCase = true) ||
                        (mode.isBlank() && isIpv4Netmask(p[1]))
                    ) {
                        netmaskToPrefixLength(p[1])
                    } else {
                        32
                    }
                    mtu = p[2].toIntOrNull()?.coerceIn(1200, 1600) ?: 1500
                }
            }
            "IFCONFIG6" -> {
                val p = extra.trim().split(Regex("\\s+"))
                if (p.isNotEmpty()) {
                    localIpv6 = p[0]
                    if (p.size >= 2) {
                        mtu = p[1].toIntOrNull()?.coerceIn(1200, 1600) ?: mtu
                    }
                }
            }
            "ROUTE" -> {
                val p = extra.trim().split(Regex("\\s+"))
                if (p.size >= 2) {
                    val prefix = netmaskToPrefixLength(p[1])
                    val maskedNet = maskIpv4Network(p[0], prefix)
                    val gatewayToken = p.getOrNull(2).orEmpty()
                    if (gatewayToken.equals("net_gateway", ignoreCase = true)) {
                        excludedIpv4Routes += (maskedNet to prefix)
                    } else {
                        ipv4Routes += (maskedNet to prefix)
                    }
                }
            }
            "ROUTE6" -> {
                val p = extra.trim().split(Regex("\\s+"))
                if (p.isNotEmpty() && p[0].contains("/")) {
                    val seg = p[0].split("/")
                    val prefix = seg.getOrNull(1)?.toIntOrNull() ?: 64
                    ipv6Routes += (seg[0] to prefix)
                }
            }
            "PERSIST_TUN_ACTION" -> {
                status = "OPEN_BEFORE_CLOSE"
            }
            "OPENTUN" -> {
                val tunPfd = buildAndEstablishTun(prefs)
                if (tunPfd != null) {
                    val sent = sendTunFileDescriptor("needok 'OPENTUN' ok\n", tunPfd)
                    if (sent) {
                        val ip = localIpv4 ?: "10.8.0.2"
                        if (!tunReady.isCompleted) {
                            tunReady.complete(Result.success(ip))
                        }
                        return
                    }
                }
                status = "cancel"
                if (!tunReady.isCompleted) {
                    tunReady.complete(Result.failure(IllegalStateException("OpenVPN failed to open Android TUN")))
                }
            }
        }
        sendCommand("needok '$needed' $status\n")
    }

    private fun buildAndEstablishTun(prefs: AppPreferences): ParcelFileDescriptor? {
        val builder = vpnService.Builder()
            .setSession("AT NET VPN • OpenVPN")
            .setMtu(mtu)

        val ip4 = localIpv4 ?: "10.8.0.2"
        builder.addAddress(ip4, localIpv4Prefix)

        localIpv6?.let { cidr ->
            val seg = cidr.split("/")
            val addr6 = seg.getOrNull(0).orEmpty()
            val p6 = seg.getOrNull(1)?.toIntOrNull() ?: 64
            if (addr6.isNotBlank()) {
                runCatching { builder.addAddress(addr6, p6) }
            }
        }

        val resolvedRoutes = OpenVpnNetworkSpace.resolvePositiveIpv4Routes(ipv4Routes, excludedIpv4Routes)
        if (resolvedRoutes.isEmpty()) {
            builder.addRoute("0.0.0.0", 0)
        } else {
            resolvedRoutes.forEach { (net, prefix) ->
                runCatching { builder.addRoute(net, prefix) }
            }
        }

        ipv6Routes.distinct().forEach { (net, prefix) ->
            runCatching { builder.addRoute(net, prefix) }
        }

        val effectiveDns = dnsServers.ifEmpty {
            listOf(
                prefs.customDnsPrimary.ifBlank { "1.1.1.1" },
                prefs.customDnsSecondary.ifBlank { "8.8.8.8" },
            )
        }
        effectiveDns.forEach { dns ->
            runCatching { builder.addDnsServer(dns) }
        }
        searchDomains.forEach { dom ->
            runCatching { builder.addSearchDomain(dom) }
        }

        runCatching { builder.addDisallowedApplication(vpnService.packageName) }
        prefs.splitTunnelDisallowedPackages.forEach { pkg ->
            runCatching { builder.addDisallowedApplication(pkg) }
        }

        return builder.establish()
    }

    private fun sendTunFileDescriptor(cmd: String, pfd: ParcelFileDescriptor): Boolean {
        return try {
            val sock = clientSocket ?: return false
            sock.setFileDescriptorsForSend(arrayOf(pfd.fileDescriptor))
            val sent = sendCommand(cmd)
            sock.setFileDescriptorsForSend(null)
            runCatching { pfd.close() }
            sent
        } catch (t: Throwable) {
            onLog(LogLevel.ERROR, "Failed passing TUN fd to OpenVPN: ${t.message}", LogStyle.ERROR)
            runCatching { pfd.close() }
            false
        }
    }

    private fun protectAndCloseFd(fd: FileDescriptor) {
        runCatching {
            ParcelFileDescriptor.dup(fd).use { duped ->
                val ok = vpnService.protect(duped.fd)
                if (ok) {
                    if (activeRelayPort == null) {
                        emitUniqueProtocolLog(LogLevel.PROTOCOL, "Socket Protected!", LogStyle.DEFAULT)
                    }
                } else {
                    onLog(LogLevel.WARN, "OpenVPN VpnService.protect(${duped.fd}) returned false", LogStyle.WARNING)
                }
            }
        }
        runCatching { Os.close(fd) }
    }

    private fun sendCommand(cmd: String): Boolean {
        return try {
            val out = clientSocket?.outputStream ?: return false
            out.write(cmd.toByteArray(Charsets.UTF_8))
            out.flush()
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun notifyDropOnce(reason: String) {
        if (!stopped.get() && connectionLostReported.compareAndSet(false, true)) {
            onConnectionLost(reason)
        }
    }

    fun notifyFatalTransportError(reason: String) {
        lastFatalReason = reason
        if (!tunReady.isCompleted) {
            tunReady.complete(Result.failure(IllegalStateException(reason)))
        } else if (!stopped.get()) {
            notifyDropOnce(reason)
        }
        stop()
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        runCatching { sendCommand("signal SIGINT\n") }
        runCatching { clientSocket?.close() }
        clientSocket = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { serverLocalSocket?.close() }
        serverLocalSocket = null
        runCatching { process?.destroy() }
        process = null
        ioJob?.cancel()
        stdoutJob?.cancel()
        if (!tunReady.isCompleted) {
            val fatal = lastFatalReason
            if (!fatal.isNullOrBlank()) {
                tunReady.complete(Result.failure(IllegalStateException(fatal)))
            } else {
                tunReady.cancel()
            }
        }
    }

    companion object {
        private fun SetupMode.usesLocalHttpRelay(): Boolean =
            this == SetupMode.HTTP_PAYLOAD || this == SetupMode.SSL_SNI || this == SetupMode.SSL_PAYLOAD

        fun buildEffectiveOvpnConfig(
            server: ServerProfile,
            tweak: TweakProfile,
            localRelayPort: Int? = null,
            forceTargetHost: Boolean = false,
        ): String =
            OpenVpnConfigNormalizer.buildEffectiveOvpnConfig(server, tweak, localRelayPort, forceTargetHost)

        internal fun cleanMachineLogLine(raw: String): String {
            // Strip `--machine-readable-output` epoch/flag prefix like `1700000000.123456 1a `
            val match = Regex("^\\d+\\.\\d+\\s+[0-9a-fA-F]+\\s+(.*)$").matchEntire(raw.trim())
            return (match?.groupValues?.getOrNull(1) ?: raw).trim()
        }

        private fun resolveAbiDisplayLabel(): String {
            val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty().lowercase()
            return when {
                primaryAbi.contains("arm64") -> "arm64 64-bit"
                primaryAbi.contains("armeabi") -> "arm 32-bit"
                primaryAbi.contains("x86_64") -> "x86_64 64-bit"
                primaryAbi.contains("x86") -> "x86 32-bit"
                else -> primaryAbi.ifBlank { "arm64 64-bit" }
            }
        }

        internal fun formatOpenVpnProtocolMessage(
            msg: String,
            targetPort: Int = 443,
            viaHttpProxy: Boolean = false,
        ): String {
            val clean = msg.trim()
            if (clean.isEmpty()) return ""
            return when {
                clean.startsWith("MANAGEMENT:", ignoreCase = true) ||
                    clean.startsWith("PROTECTFD:", ignoreCase = true) ||
                    clean.startsWith("OpenVPN 2.", ignoreCase = true) ||
                    clean.startsWith("library versions:", ignoreCase = true) ||
                    clean.startsWith("Expected Remote Options String", ignoreCase = true) ||
                    clean.startsWith("Socket Buffers:", ignoreCase = true) ||
                    clean.startsWith("TCP/UDP: Preserving", ignoreCase = true) ||
                    clean.startsWith("Control Channel MTU parms", ignoreCase = true) ||
                    clean.startsWith("Data Channel MTU parms", ignoreCase = true) ||
                    clean.startsWith("Incoming Control Channel Encryption", ignoreCase = true) ||
                    clean.startsWith("Outgoing Control Channel Encryption", ignoreCase = true) ||
                    clean.startsWith("SENT CONTROL", ignoreCase = true) ||
                    clean.startsWith("Initialization Sequence Completed", ignoreCase = true) ->
                    ""
                clean.startsWith("TCP connection established with", ignoreCase = true) ->
                    if (viaHttpProxy) "" else clean
                        .replace(Regex("\\[[^\\]]+\\]"), "[****************]")
                        .replace(Regex(":\\d+\\b"), ":****")
                clean.startsWith("Local Options String (VER=V4):", ignoreCase = true) -> {
                    val raw = clean.substringAfter(':').trim().trim('\'')
                    "Tunnel Options:$raw"
                }
                clean.startsWith("Control Channel:", ignoreCase = true) ->
                    "TLS Handshake: ${clean.substringAfter(':').trim()}"
                clean.startsWith("Sending Peer Info:", ignoreCase = true) ||
                    clean.startsWith("PUSH_PEER_INFO:", ignoreCase = true) ->
                    "Sending Peer Info: ${clean.substringAfter(':').trim()}"
                clean.startsWith("Attempting to establish TCP connection with", ignoreCase = true) ->
                    if (viaHttpProxy) {
                        ""
                    } else {
                        "Connecting to [****************]:**** via TCPv4"
                    }
                clean.startsWith("Connecting to ", ignoreCase = true) ->
                    if (viaHttpProxy && clean.contains("127.0.0.1")) {
                        ""
                    } else {
                        clean
                            .replace(Regex("\\[[^\\]]+\\]"), "[****************]")
                            .replace(Regex(":\\d+\\b"), ":****")
                    }
                clean.startsWith("Data Channel:", ignoreCase = true) ->
                    "PROTOCOL OPTIONS: ${clean.substringAfter(':').trim()}"
                clean.startsWith("PUSH: Received control message:", ignoreCase = true) ->
                    formatPushReplyOptions(clean.substringAfter("Received control message:").trim())
                clean.startsWith("OPTIONS IMPORT:", ignoreCase = true) ->
                    "OPTIONS: ${clean.substringAfter(':').trim()}"
                else -> clean
            }
        }

        internal fun formatPushReplyOptions(rawPayload: String): String {
            val stripped = rawPayload.trim().trim('\'')
            if (!stripped.startsWith("PUSH_REPLY", ignoreCase = true)) {
                return "OPTIONS: $stripped"
            }
            val directives = stripped.split(',')
                .drop(1)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (directives.isEmpty()) return "OPTIONS: $stripped"
            val formatted = directives.mapIndexed { idx, item ->
                val tokens = item.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ") { "[$it]" }
                "$idx $tokens"
            }.joinToString(" ")
            return "OPTIONS: $formatted"
        }

        fun escapeOpenVpnToken(raw: String): String {
            val escaped = raw
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
            return "\"$escaped\""
        }

        fun maskIpv4Network(ip: String, prefix: Int): String {
            return runCatching {
                val addr = InetAddress.getByName(ip.trim())
                if (addr !is Inet4Address) return ip.trim()
                val bytes = addr.address
                val ipInt = ((bytes[0].toInt() and 0xFF) shl 24) or
                    ((bytes[1].toInt() and 0xFF) shl 16) or
                    ((bytes[2].toInt() and 0xFF) shl 8) or
                    (bytes[3].toInt() and 0xFF)
                val mask = if (prefix <= 0) 0 else (-1 shl (32 - prefix.coerceIn(0, 32)))
                val masked = ipInt and mask
                "${(masked ushr 24) and 0xFF}.${(masked ushr 16) and 0xFF}.${(masked ushr 8) and 0xFF}.${masked and 0xFF}"
            }.getOrDefault(ip.trim())
        }

        fun isIpv4Netmask(value: String): Boolean {
            return runCatching {
                val parts = value.trim().split('.')
                if (parts.size != 4) return false
                val octets = parts.map { it.toIntOrNull() ?: return false }
                if (octets.any { it !in 0..255 }) return false
                val mask = (octets[0] shl 24) or (octets[1] shl 16) or (octets[2] shl 8) or octets[3]
                if (mask == 0) return true
                val inv = mask.inv()
                (inv and (inv + 1)) == 0
            }.getOrDefault(false)
        }

        fun netmaskToPrefixLength(netmask: String): Int {
            return runCatching {
                val addr = InetAddress.getByName(netmask.trim())
                if (addr is Inet4Address) {
                    val bytes = addr.address
                    var mask = ((bytes[0].toInt() and 0xFF) shl 24) or
                        ((bytes[1].toInt() and 0xFF) shl 16) or
                        ((bytes[2].toInt() and 0xFF) shl 8) or
                        (bytes[3].toInt() and 0xFF)
                    var prefix = 0
                    while ((mask and Int.MIN_VALUE) != 0) {
                        prefix++
                        mask = mask shl 1
                    }
                    prefix.coerceIn(0, 32)
                } else {
                    24
                }
            }.getOrDefault(24)
        }
    }
}
