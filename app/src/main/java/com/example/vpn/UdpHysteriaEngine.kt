package com.example.vpn

import android.content.Context
import android.os.Build
import com.example.data.model.ServerProfile
import com.example.data.model.TweakProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dedicated UDP Hysteria tunnel engine modeled after SocksDNSService / DNSTunnelThread / ConfigUtil,
 * wired directly to the bundled Hysteria v1 binary (`libhysteria.so`, Go 1.20.5) with IPv4
 * pre-resolution, native `udpconfig.json` v1 schema (`auth_str`, `obfs`, `up_mbps`, `down_mbps`,
 * `retry`, `retry_interval`, `socks5.disable_udp`, `http`, `insecure`, `ca`, `recv_window_conn`,
 * `recv_window`, `hop_interval`), live log/auth/reconnect monitoring, and automatic failover.
 */
class UdpHysteriaEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onLog: (LogLevel, String, LogStyle) -> Unit,
    private val onStatusDetail: (String) -> Unit = {},
    private val onConnectionLost: (String) -> Unit = {},
) {
    @Volatile
    private var process: Process? = null

    @Volatile
    private var gobblerJob: Job? = null

    private val connected = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    private val runningNoticeEmitted = AtomicBoolean(false)

    private val udpPrefs by lazy { UdpConfigPrefs(context) }

    suspend fun start(
        hysteriaBinary: File,
        server: ServerProfile,
        tweak: TweakProfile,
        socksPort: Int,
        disableUdp: Boolean = false,
    ): Int = withContext(Dispatchers.IO) {
        stopping.set(false)
        connected.set(false)
        runningNoticeEmitted.set(false)

        val rawJsonTrimmed = server.udpConfigJson.trim()
        val retryPolicy = if (rawJsonTrimmed.isNotBlank()) {
            val validation = validateUdpConfigJson(rawJsonTrimmed)
            validation.warnings.forEach { warn ->
                onLog(LogLevel.WARN, "UDP JSON warning: $warn", LogStyle.WARNING)
            }
            if (!validation.isValid) {
                val err = validation.errors.joinToString("; ")
                onLog(LogLevel.ERROR, "Invalid UDP Config JSON: $err", LogStyle.ERROR)
                throw IllegalArgumentException("Invalid UDP Config JSON: $err")
            }
            validation.retryPolicy
        } else {
            UdpConfigValidator.UdpRetryPolicy(maxRetries = 0, retryIntervalSeconds = 1)
        }

        val rawHostToResolve = resolveRawHostForDns(server)
        val resolvedIpv4 = if (rawHostToResolve.isNotBlank()) {
            resolveServerIpv4(rawHostToResolve)
        } else {
            null
        }
        if (!resolvedIpv4.isNullOrBlank()) {
            VpnRuntimeState.addSensitiveTerms(listOf(resolvedIpv4))
            udpPrefs.setSSHHost(resolvedIpv4)
        } else if (rawHostToResolve.isNotBlank()) {
            udpPrefs.setSSHHost(rawHostToResolve)
        }
        extractSensitiveTermsFromUdpJson(rawJsonTrimmed).takeIf { it.isNotEmpty() }?.let { extra ->
            VpnRuntimeState.addSensitiveTerms(extra)
        }

        val effectiveConfig = buildEffectiveConfigJson(
            server = server,
            tweak = tweak,
            socksPort = socksPort,
            resolvedServerIpv4 = resolvedIpv4,
            disableUdp = disableUdp,
        )
        udpPrefs.setUDPConfig(effectiveConfig)
        udpPrefs.setUdp(true)

        val cfgFile = writeUdpConfigFile(context.filesDir, effectiveConfig)
        val maxAttempts = (retryPolicy.maxRetries.coerceIn(0, 10)) + 1
        var lastError: Throwable? = null

        for (attempt in 1..maxAttempts) {
            if (stopping.get()) {
                throw IllegalStateException("UDP Hysteria stopped")
            }
            if (attempt > 1) {
                onLog(
                    LogLevel.WARN,
                    "Retrying UDP Hysteria ($attempt/$maxAttempts) in ${retryPolicy.retryIntervalSeconds}s...",
                    LogStyle.READY_ORANGE,
                )
                onStatusDetail("Retrying UDP ($attempt/$maxAttempts)...")
                delay(retryPolicy.retryIntervalSeconds.coerceIn(1, 30) * 1000L)
                if (stopping.get()) throw IllegalStateException("UDP Hysteria stopped")
            }

            try {
                runSingleAttempt(hysteriaBinary, cfgFile, socksPort)
                return@withContext socksPort
            } catch (t: Throwable) {
                lastError = t
                val msg = t.message.orEmpty()
                val nonRetryable = msg.contains("Invalid Authentication", ignoreCase = true) ||
                    msg.contains("command error", ignoreCase = true) ||
                    msg.contains("unknown flag", ignoreCase = true) ||
                    msg.contains("failed to parse", ignoreCase = true)
                destroyProcessSilently()
                runCatching { gobblerJob?.cancel() }
                gobblerJob = null
                if (nonRetryable || stopping.get() || attempt >= maxAttempts) {
                    stop(emitDisconnectLog = false)
                    throw t
                }
            }
        }
        stop(emitDisconnectLog = false)
        throw (lastError ?: IllegalStateException("UDP Hysteria failed to start"))
    }

    private suspend fun runSingleAttempt(
        hysteriaBinary: File,
        cfgFile: File,
        socksPort: Int,
    ) {
        runningNoticeEmitted.set(false)
        // Hysteria v1 CLI convention matching DNSTunnelThread.java: libhysteria.so -c udpconfig.json client
        val pb = ProcessBuilder(
            listOf(hysteriaBinary.absolutePath, "-c", cfgFile.absolutePath, "client"),
        ).redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = context.applicationInfo.nativeLibraryDir

        val proc = pb.start()
        process = proc
        onLog(LogLevel.INFO, "Waiting for UDP response", LogStyle.DEFAULT)

        val ready = CompletableDeferred<Result<Unit>>()
        gobblerJob = scope.launch(Dispatchers.IO) {
            runCatching {
                proc.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { rawLine ->
                        val line = rawLine.trim()
                        if (line.isEmpty()) return@forEach
                        handleEngineOutputLine(line, ready)
                    }
                }
            }
            val exitCode = runCatching { proc.waitFor() }.getOrNull()
            if (!stopping.get()) {
                val wasConnected = connected.getAndSet(false)
                if (!ready.isCompleted) {
                    ready.complete(
                        Result.failure(
                            IllegalStateException("Hysteria exited (code ${exitCode ?: -1})"),
                        ),
                    )
                } else if (wasConnected) {
                    onConnectionLost("UDP Hysteria exited (code ${exitCode ?: -1})")
                }
            }
        }

        withTimeout(14_000L) {
            ready.await().getOrThrow()
        }
        waitForLocalSocks("127.0.0.1", socksPort, timeoutMs = 2_500L)
        connected.set(true)
        onLog(LogLevel.PROTOCOL, "UDP Connected Successfully", LogStyle.SUCCESS_GREEN)
        onLog(LogLevel.INFO, "You are ready to go", LogStyle.READY_ORANGE)
        onLog(LogLevel.INFO, "Connected", LogStyle.BOLD)
    }

    private fun handleEngineOutputLine(line: String, ready: CompletableDeferred<Result<Unit>>) {
        when (val event = classifyHysteriaLogLine(line)) {
            is HysteriaLogEvent.AuthError -> {
                onLog(LogLevel.ERROR, "Invalid Authentication!", LogStyle.ERROR)
                if (!ready.isCompleted) {
                    ready.complete(Result.failure(IllegalStateException("Invalid Authentication! ($line)")))
                } else if (!stopping.get() && connected.getAndSet(false)) {
                    onConnectionLost("Invalid Authentication!")
                }
                destroyProcessSilently()
            }

            is HysteriaLogEvent.FatalError -> {
                if (!ready.isCompleted) {
                    ready.complete(Result.failure(IllegalStateException(event.reason)))
                } else if (!stopping.get() && connected.getAndSet(false)) {
                    onConnectionLost(event.reason)
                }
                destroyProcessSilently()
            }

            is HysteriaLogEvent.Reconnecting -> {
                onLog(LogLevel.WARN, "Reconnecting UDP Hysteria...", LogStyle.READY_ORANGE)
                onStatusDetail("Reconnecting UDP...")
            }

            is HysteriaLogEvent.NetworkUnreachable -> {
                onLog(LogLevel.WARN, "Network is unreachable", LogStyle.WARNING)
                if (!stopping.get() && connected.getAndSet(false)) {
                    onConnectionLost("Network is unreachable")
                }
            }

            is HysteriaLogEvent.UdpRunning -> {
                if (runningNoticeEmitted.compareAndSet(false, true)) {
                    onLog(LogLevel.INFO, "UDP is running", LogStyle.DEFAULT)
                }
            }

            is HysteriaLogEvent.Connected -> {
                if (runningNoticeEmitted.compareAndSet(false, true)) {
                    onLog(LogLevel.INFO, "UDP is running", LogStyle.DEFAULT)
                }
                if (!ready.isCompleted) {
                    ready.complete(Result.success(Unit))
                }
            }

            HysteriaLogEvent.Ignore -> Unit
        }
    }

    private suspend fun waitForLocalSocks(host: String, port: Int, timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val open = runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), 150)
                    true
                }
            }.getOrDefault(false)
            if (open) return
            val proc = process
            if (proc != null && runCatching { proc.exitValue() }.isSuccess) {
                throw IllegalStateException("UDP Hysteria exited before binding local SOCKS5 port")
            }
            delay(60L)
        }
    }

    fun isRunning(): Boolean {
        val proc = process ?: return false
        return runCatching {
            proc.exitValue()
            false
        }.getOrDefault(true)
    }

    fun isConnected(): Boolean = connected.get() && isRunning()

    fun stop(emitDisconnectLog: Boolean = true) {
        val wasRunning = process != null
        stopping.set(true)
        connected.set(false)
        if (wasRunning && emitDisconnectLog) {
            onLog(LogLevel.INFO, "Disconnected", LogStyle.DEFAULT)
        }
        destroyProcessSilently()
        runCatching { gobblerJob?.cancel() }
        gobblerJob = null
    }

    private fun destroyProcessSilently() {
        val proc = process
        process = null
        if (proc != null) {
            runCatching { proc.destroy() }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching {
                    if (proc.isAlive) {
                        proc.destroyForcibly()
                    }
                }
            }
        }
    }

    sealed class HysteriaLogEvent {
        data object Connected : HysteriaLogEvent()
        data object UdpRunning : HysteriaLogEvent()
        data object AuthError : HysteriaLogEvent()
        data class FatalError(val reason: String) : HysteriaLogEvent()
        data object Reconnecting : HysteriaLogEvent()
        data object NetworkUnreachable : HysteriaLogEvent()
        data object Ignore : HysteriaLogEvent()
    }

    companion object {
        private val IPV4_LITERAL_REGEX = Regex("^(\\d{1,3}\\.){3}\\d{1,3}$")

        fun validateUdpConfigJson(rawJson: String): UdpConfigValidator.UdpConfigValidationResult =
            UdpConfigValidator.validateJson(rawJson)

        fun classifyHysteriaLogLine(line: String): HysteriaLogEvent {
            val lower = line.lowercase()
            return when {
                lower.contains("auth error") ||
                    lower.contains("authentication failed") ||
                    lower.contains("bad authentication") -> HysteriaLogEvent.AuthError

                lower.contains("unknown command") ||
                    lower.contains("unknown flag") ->
                    HysteriaLogEvent.FatalError("UDP Hysteria command error: $line")

                lower.contains("network is unreachable") -> HysteriaLogEvent.NetworkUnreachable

                lower.contains("reconnecting") -> HysteriaLogEvent.Reconnecting

                lower.contains("out of retries") ||
                    lower.contains("failed to connect") ||
                    lower.contains("exiting") ||
                    lower.contains("fatal") ||
                    lower.contains("failed to parse") ||
                    lower.contains("failed to serve") ->
                    HysteriaLogEvent.FatalError(line)

                lower.contains("socks5 server up and running") ||
                    lower.contains("socks5 server listening") ||
                    lower.contains("connected to server") ||
                    lower.contains("client connected") ||
                    (lower.contains("connected") && !lower.contains("disconnected")) ->
                    HysteriaLogEvent.Connected

                lower.contains("udp running") ||
                    lower.contains("udp forwarding listening") ->
                    HysteriaLogEvent.UdpRunning

                else -> HysteriaLogEvent.Ignore
            }
        }

        fun resolveFirstIpv4Address(addresses: Array<InetAddress>): Inet4Address? {
            for (addr in addresses) {
                if (addr is Inet4Address) return addr
            }
            return null
        }

        fun resolveServerIpv4(host: String): String? {
            val clean = host.trim().removeSurrounding("[", "]")
            if (clean.isBlank()) return null
            if (IPV4_LITERAL_REGEX.matches(clean)) return clean
            return runCatching {
                val all = InetAddress.getAllByName(clean)
                resolveFirstIpv4Address(all)?.hostAddress
            }.getOrNull()
        }

        fun writeUdpConfigFile(dir: File, content: String): File {
            val f = File(dir, "udpconfig.json")
            if (f.exists()) {
                f.delete()
            }
            f.writeText(content)
            if (!f.exists()) {
                runCatching { f.createNewFile() }
            }
            return f
        }

        fun parseEndpointParts(rawEndpoint: String, defaultPort: Int): Pair<String, String> {
            val trimmed = rawEndpoint.trim()
                .replace('\u2013', '-')
                .replace('\u2014', '-')
            if (trimmed.isBlank()) return "" to defaultPort.toString()
            if (trimmed.startsWith("[")) {
                val close = trimmed.indexOf(']')
                if (close > 0) {
                    val h = trimmed.substring(1, close).trim()
                    val rest = trimmed.substring(close + 1).trim()
                    val p = if (rest.startsWith(":")) rest.substring(1).trim() else defaultPort.toString()
                    return h to p.ifBlank { defaultPort.toString() }
                }
            }
            val colonIdx = trimmed.indexOf(':')
            if (colonIdx > 0 && trimmed.count { it == ':' } == 1) {
                val h = trimmed.substring(0, colonIdx).trim()
                val p = trimmed.substring(colonIdx + 1).trim()
                return h to p.ifBlank { defaultPort.toString() }
            }
            return trimmed to defaultPort.toString()
        }

        fun extractSensitiveTermsFromUdpJson(rawJson: String): List<String> {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return emptyList()
            return runCatching {
                val jo = JSONObject(trimmed)
                buildList {
                    val srv = jo.optString("server").trim()
                    if (srv.isNotBlank()) {
                        add(srv)
                        add(parseEndpointParts(srv, 443).first)
                    }
                    jo.optString("auth").trim().takeIf { it.isNotBlank() }?.let { add(it) }
                    jo.optString("auth_str").trim().takeIf { it.isNotBlank() }?.let { add(it) }
                    jo.optString("server_name").trim().takeIf { it.isNotBlank() }?.let { add(it) }
                    jo.optJSONObject("tls")?.optString("sni")?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
                    val obfsAny: Any? = jo.opt("obfs")
                    when (obfsAny) {
                        is String -> obfsAny.trim().takeIf { it.isNotBlank() }?.let { add(it) }
                        is JSONObject -> {
                            obfsAny.optJSONObject("salamander")?.optString("password")?.trim()
                                ?.takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                        else -> Unit
                    }
                }
            }.getOrDefault(emptyList())
        }

        private fun resolveRawHostForDns(server: ServerProfile): String {
            val fallbackPort = server.udpPort.takeIf { it > 0 } ?: server.port.takeIf { it > 0 } ?: 443
            val rawJson = server.udpConfigJson.trim()
            if (rawJson.isNotBlank()) {
                val fromJson = runCatching {
                    val jo = JSONObject(rawJson)
                    parseEndpointParts(jo.optString("server"), fallbackPort).first
                }.getOrNull()
                if (!fromJson.isNullOrBlank()) return fromJson
            }
            return parseEndpointParts(server.host.trim(), fallbackPort).first
        }

        /**
         * Builds a valid native Hysteria v1 config JSON matching the bundled `libhysteria.so` schema.
         * Supports both structured [ServerProfile] fields and raw `udpconfig.json` overrides
         * (including unwrapping legacy v2 fields like `bandwidth`, `tls`, `quic`, `obfs.salamander`
         * into their native Hysteria v1 equivalents).
         */
        fun buildEffectiveConfigJson(
            server: ServerProfile,
            tweak: TweakProfile,
            socksPort: Int,
            resolvedServerIpv4: String? = null,
            disableUdp: Boolean = false,
        ): String {
            val rawJson = server.udpConfigJson.trim()
            if (rawJson.isNotBlank()) {
                val parsed = runCatching { JSONObject(rawJson) }.getOrNull()
                if (parsed != null) {
                    return normalizeRawUdpJsonToV1(
                        jo = parsed,
                        server = server,
                        tweak = tweak,
                        socksPort = socksPort,
                        resolvedServerIpv4 = resolvedServerIpv4,
                        disableUdp = disableUdp,
                    ).toString(2)
                }
            }

            val fallbackPort = when {
                server.udpPort > 0 -> server.udpPort
                server.port > 0 -> server.port
                else -> 443
            }
            val rawHostInput = server.host.trim()
            val (parsedHost, parsedPortOrRange) = parseEndpointParts(rawHostInput, fallbackPort)
            val normalizedHopRange = server.portHoppingRange
                .trim()
                .replace('\u2013', '-')
                .replace('\u2014', '-')
            val effectivePortOrRange = when {
                rawHostInput.contains(':') && parsedPortOrRange.isNotBlank() -> parsedPortOrRange
                normalizedHopRange.isNotBlank() -> normalizedHopRange
                else -> fallbackPort.toString()
            }

            val dialHost = resolvedServerIpv4?.takeIf { it.isNotBlank() } ?: parsedHost
            val formattedDialHost = if (dialHost.contains(':') && !dialHost.startsWith("[")) {
                "[$dialHost]"
            } else {
                dialHost
            }
            val serverEndpoint = "$formattedDialHost:$effectivePortOrRange"

            val effectiveAuth = when {
                server.username.isNotBlank() && server.password.isNotBlank() && !server.password.contains(":") ->
                    "${server.username}:${server.password}"
                server.password.isNotBlank() -> server.password
                else -> server.username
            }
            val effectiveSni = tweak.sniHost.trim().ifBlank {
                parsedHost.takeIf { it.isNotBlank() && !IPV4_LITERAL_REGEX.matches(it) }.orEmpty()
            }
            val effectiveUpMbps = (tweak.udpUpMbps?.takeIf { it > 0 } ?: server.upMbps).coerceAtLeast(1)
            val effectiveDownMbps = (tweak.udpDownMbps?.takeIf { it > 0 } ?: server.downMbps).coerceAtLeast(1)
            val recvConn = tweak.udpRecvWindowConn?.takeIf { it > 0L }

            val root = JSONObject()
                .put("server", serverEndpoint)
                .put("obfs", server.obfsPassword.trim())
                .put("auth_str", effectiveAuth)
                .put("up_mbps", effectiveUpMbps)
                .put("down_mbps", effectiveDownMbps)
                .put("retry", 3)
                .put("retry_interval", 1)
                .put(
                    "socks5",
                    JSONObject()
                        .put("listen", "127.0.0.1:$socksPort")
                        .put("disable_udp", disableUdp),
                )
                .put("insecure", server.allowInsecure)

            if (effectiveSni.isNotBlank()) {
                root.put("server_name", effectiveSni)
            }
            if (recvConn != null) {
                val recvTotal = if (recvConn == 196608L) 491520L else (recvConn * 2L).coerceAtLeast(recvConn)
                root.put("recv_window_conn", recvConn)
                root.put("recv_window", recvTotal)
            }
            if (server.fastOpen) {
                root.put("fast_open", true)
            }
            if (server.disableMtuDiscovery) {
                root.put("disable_mtu_discovery", true)
            }
            if (effectivePortOrRange.contains('-')) {
                root.put("hop_interval", server.hopIntervalSeconds.coerceIn(5, 3600))
            }
            return root.toString(2)
        }

        private fun normalizeRawUdpJsonToV1(
            jo: JSONObject,
            server: ServerProfile,
            tweak: TweakProfile,
            socksPort: Int,
            resolvedServerIpv4: String?,
            disableUdp: Boolean,
        ): JSONObject {
            val out = JSONObject(jo.toString())
            val fallbackPort = server.udpPort.takeIf { it > 0 } ?: server.port.takeIf { it > 0 } ?: 443
            val rawHost = parseEndpointParts(server.host.trim(), fallbackPort).first
            val rawServerField = out.optString("server").trim().ifBlank {
                val normalizedHop = server.portHoppingRange.trim()
                    .replace('\u2013', '-')
                    .replace('\u2014', '-')
                if (server.host.contains(':')) {
                    server.host.trim()
                } else if (normalizedHop.isNotBlank()) {
                    "$rawHost:$normalizedHop"
                } else {
                    "$rawHost:$fallbackPort"
                }
            }
            val (parsedJsonHost, portPart) = parseEndpointParts(rawServerField, fallbackPort)
            val dialHost = resolvedServerIpv4?.takeIf { it.isNotBlank() } ?: parsedJsonHost
            val formattedDial = if (dialHost.contains(':') && !dialHost.startsWith("[")) "[$dialHost]" else dialHost
            out.put("server", "$formattedDial:$portPart")

            // Native Hysteria v1 uses `auth_str` (string); `auth` in v1 expects base64 bytes, so migrate & drop `auth`.
            val existingAuthStr = out.optString("auth_str", "").trim()
            val legacyV2Auth = out.optString("auth", "").trim()
            val fallbackServerAuth = when {
                server.username.isNotBlank() && server.password.isNotBlank() && !server.password.contains(":") ->
                    "${server.username}:${server.password}"
                server.password.isNotBlank() -> server.password
                else -> server.username
            }
            val effectiveAuthStr = existingAuthStr.ifBlank { legacyV2Auth }.ifBlank { fallbackServerAuth }
            if (effectiveAuthStr.isNotBlank()) {
                out.put("auth_str", effectiveAuthStr)
            }
            out.remove("auth")

            // Native Hysteria v1 uses integer `up_mbps` / `down_mbps` (not `bandwidth` object).
            val bwObj = out.optJSONObject("bandwidth")
            val jsonUp = out.optInt("up_mbps", 0).takeIf { it > 0 }
                ?: bwObj?.optString("up")?.filter { it.isDigit() }?.toIntOrNull()?.takeIf { it > 0 }
                ?: server.upMbps
            val jsonDown = out.optInt("down_mbps", 0).takeIf { it > 0 }
                ?: bwObj?.optString("down")?.filter { it.isDigit() }?.toIntOrNull()?.takeIf { it > 0 }
                ?: server.downMbps
            out.put("up_mbps", (tweak.udpUpMbps?.takeIf { it > 0 } ?: jsonUp).coerceAtLeast(1))
            out.put("down_mbps", (tweak.udpDownMbps?.takeIf { it > 0 } ?: jsonDown).coerceAtLeast(1))
            out.remove("bandwidth")

            // Native Hysteria v1 expects `obfs` as a plain string.
            val obfsAny = out.opt("obfs")
            when (obfsAny) {
                is JSONObject -> {
                    val pw = obfsAny.optJSONObject("salamander")?.optString("password", "").orEmpty().trim()
                    out.put("obfs", pw)
                }
                is String -> out.put("obfs", obfsAny.trim())
                else -> out.put("obfs", server.obfsPassword.trim())
            }

            // Native Hysteria v1 retry fields.
            val retryVal = if (out.has("retry")) out.optInt("retry", 3) else 3
            val retryIntervalVal = if (out.has("retry_interval")) out.optInt("retry_interval", 1) else 1
            out.put("retry", retryVal.coerceIn(0, 10))
            out.put("retry_interval", retryIntervalVal.coerceIn(1, 30))

            // Native Hysteria v1 top-level TLS keys (`server_name`, `insecure`, `ca`).
            val tlsObj = out.optJSONObject("tls")
            val explicitTweakSni = tweak.sniHost.trim()
            val resolvedSni = when {
                explicitTweakSni.isNotBlank() -> explicitTweakSni
                out.optString("server_name", "").isNotBlank() -> out.optString("server_name").trim()
                tlsObj?.optString("sni", "")?.isNotBlank() == true -> tlsObj.optString("sni").trim()
                parsedJsonHost.isNotBlank() && !IPV4_LITERAL_REGEX.matches(parsedJsonHost) -> parsedJsonHost
                else -> ""
            }
            if (resolvedSni.isNotBlank()) {
                out.put("server_name", resolvedSni)
            }
            if (!out.has("insecure")) {
                out.put("insecure", tlsObj?.optBoolean("insecure", server.allowInsecure) ?: server.allowInsecure)
            }
            val effectiveCa = out.optString("ca", "").trim().ifBlank { tlsObj?.optString("ca", "").orEmpty().trim() }
            if (effectiveCa.isNotBlank()) {
                out.put("ca", effectiveCa)
            } else {
                out.remove("ca")
            }
            out.remove("tls")

            // Native Hysteria v1 QUIC receive window & MTU discovery fields.
            val quicObj = out.optJSONObject("quic")
            val tweakRecvConn = tweak.udpRecvWindowConn?.takeIf { it > 0L }
            val recvConn = tweakRecvConn
                ?: out.optLong("recv_window_conn", 0L).takeIf { it > 0L }
                ?: quicObj?.optLong("initConnReceiveWindow", 0L)?.takeIf { it > 0L }
                ?: 0L
            val recvTotal = out.optLong("recv_window", 0L).takeIf { it > 0L }
                ?: quicObj?.optLong("maxConnReceiveWindow", 0L)?.takeIf { it > 0L }
                ?: 0L
            if (recvConn > 0L) {
                out.put("recv_window_conn", recvConn)
                val safeTotal = if (recvTotal >= recvConn) {
                    recvTotal
                } else if (recvConn == 196608L) {
                    491520L
                } else {
                    (recvConn * 2L).coerceAtLeast(recvConn)
                }
                out.put("recv_window", safeTotal)
            } else if (recvTotal > 0L) {
                out.put("recv_window", recvTotal)
            }
            if (!out.has("disable_mtu_discovery")) {
                val disableMtu = quicObj?.optBoolean("disablePathMTUDiscovery", server.disableMtuDiscovery)
                    ?: server.disableMtuDiscovery
                if (disableMtu) out.put("disable_mtu_discovery", true)
            }
            out.remove("quic")

            // Native Hysteria v1 `fast_open`.
            if (!out.has("fast_open") && out.has("fastOpen")) {
                out.put("fast_open", out.optBoolean("fastOpen", false))
            }
            out.remove("fastOpen")

            // Native Hysteria v1 `hop_interval` (seconds int) when port hopping range is used.
            val transportHopStr = out.optJSONObject("transport")?.optJSONObject("udp")?.optString("hopInterval", "").orEmpty()
            val parsedTransportHop = transportHopStr.filter { it.isDigit() }.toIntOrNull()
            if (portPart.contains('-')) {
                val hopSec = (out.optInt("hop_interval", 0).takeIf { it > 0 }
                    ?: parsedTransportHop?.takeIf { it > 0 }
                    ?: server.hopIntervalSeconds).coerceIn(5, 3600)
                out.put("hop_interval", hopSec)
            }

            // Drop v2-only keys so Hysteria v1 config parser stays clean.
            out.remove("transport")
            out.remove("lazy")

            // Native Hysteria v1 `socks5` uses `disable_udp` (snake_case).
            val socksObj = out.optJSONObject("socks5") ?: JSONObject()
            val targetSocksListen = "127.0.0.1:$socksPort"
            socksObj.put("listen", targetSocksListen)
            socksObj.put("disable_udp", disableUdp)
            socksObj.remove("disableUDP")
            out.put("socks5", socksObj)

            val httpObj = out.optJSONObject("http")
            if (httpObj != null) {
                val httpListen = httpObj.optString("listen", "").trim()
                val (_, hPort) = UdpConfigValidator.parseHostAndPortPart(httpListen)
                if (httpListen.isBlank() ||
                    !UdpConfigValidator.isValidPortOrRange(hPort, allowRange = false) ||
                    httpListen.equals(targetSocksListen, ignoreCase = true)
                ) {
                    out.remove("http")
                }
            }

            return out
        }
    }
}
