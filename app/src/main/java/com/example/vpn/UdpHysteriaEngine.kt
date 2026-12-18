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
 * adapted to native Hysteria v2 (`libhysteria.so`) with IPv4 pre-resolution, raw `udpconfig.json`
 * compatibility (including v1 -> v2 key translation), live log/auth/reconnect monitoring,
 * and automatic failover triggers.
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

        val rawHostToResolve = resolveRawHostForDns(server)
        val resolvedIpv4 = if (rawHostToResolve.isNotBlank()) {
            resolveServerIpv4(rawHostToResolve)
        } else {
            null
        }
        if (!resolvedIpv4.isNullOrBlank()) {
            VpnRuntimeState.addSensitiveTerms(listOf(resolvedIpv4))
        }
        extractSensitiveTermsFromUdpJson(server.udpConfigJson).takeIf { it.isNotEmpty() }?.let { extra ->
            VpnRuntimeState.addSensitiveTerms(extra)
        }

        val effectiveConfig = buildEffectiveConfigJson(
            server = server,
            tweak = tweak,
            socksPort = socksPort,
            resolvedServerIpv4 = resolvedIpv4,
            disableUdp = disableUdp,
        )

        val cfgFile = writeUdpConfigFile(context.filesDir, effectiveConfig)
        val pb = ProcessBuilder(
            listOf(hysteriaBinary.absolutePath, "client", "-c", cfgFile.absolutePath),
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
                            IllegalStateException("Hysteria2 exited (code ${exitCode ?: -1})"),
                        ),
                    )
                } else if (wasConnected) {
                    onConnectionLost("UDP Hysteria exited (code ${exitCode ?: -1})")
                }
            }
        }

        try {
            withTimeout(14_000L) {
                ready.await().getOrThrow()
            }
            waitForLocalSocks("127.0.0.1", socksPort, timeoutMs = 2_500L)
            connected.set(true)
            onLog(LogLevel.PROTOCOL, "UDP Connected Successfully", LogStyle.SUCCESS_GREEN)
            onLog(LogLevel.INFO, "You are ready to go", LogStyle.READY_ORANGE)
            onLog(LogLevel.INFO, "Connected", LogStyle.BOLD)
            socksPort
        } catch (t: Throwable) {
            stop(emitDisconnectLog = false)
            throw t
        }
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

        fun classifyHysteriaLogLine(line: String): HysteriaLogEvent {
            val lower = line.lowercase()
            return when {
                lower.contains("auth error") ||
                    lower.contains("authentication failed") ||
                    lower.contains("bad authentication") -> HysteriaLogEvent.AuthError

                lower.contains("unknown command") ->
                    HysteriaLogEvent.FatalError("UDP Hysteria command error: $line")

                lower.contains("network is unreachable") -> HysteriaLogEvent.NetworkUnreachable

                lower.contains("reconnecting") -> HysteriaLogEvent.Reconnecting

                lower.contains("failed to connect") ||
                    lower.contains("exiting") ||
                    lower.contains("fatal") ||
                    lower.contains("failed to parse") ||
                    lower.contains("failed to serve") ->
                    HysteriaLogEvent.FatalError(line)

                lower.contains("connected to server") ||
                    lower.contains("socks5 server listening") ||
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
         * Builds a valid Hysteria v2 config JSON matching `libhysteria.so` schema.
         * Supports both structured [ServerProfile] fields and raw `udpconfig.json` overrides
         * (automatically normalizing Hysteria v1 keys from ConfigUtil / DNSTunnelThread templates).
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
                    return normalizeRawUdpJsonToV2(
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
            val effectiveSni = tweak.sniHost.trim().ifBlank { parsedHost }
            val effectiveUpMbps = (tweak.udpUpMbps?.takeIf { it > 0 } ?: server.upMbps).coerceAtLeast(1)
            val effectiveDownMbps = (tweak.udpDownMbps?.takeIf { it > 0 } ?: server.downMbps).coerceAtLeast(1)
            val recvConn = tweak.udpRecvWindowConn?.takeIf { it > 0L }

            val quicObj = JSONObject()
                .put("maxIdleTimeout", "30s")
                .put("keepAlivePeriod", "10s")
                .put("disablePathMTUDiscovery", server.disableMtuDiscovery)
            if (recvConn != null) {
                quicObj.put("initConnReceiveWindow", recvConn)
                quicObj.put("maxConnReceiveWindow", (recvConn * 2L).coerceAtLeast(recvConn))
            }

            val root = JSONObject()
                .put("server", serverEndpoint)
                .put("auth", effectiveAuth)
                .put("lazy", false)
                .put(
                    "bandwidth",
                    JSONObject()
                        .put("up", "$effectiveUpMbps mbps")
                        .put("down", "$effectiveDownMbps mbps"),
                )
                .put(
                    "tls",
                    JSONObject()
                        .put("sni", effectiveSni)
                        .put("insecure", server.allowInsecure),
                )
                .put(
                    "socks5",
                    JSONObject()
                        .put("listen", "127.0.0.1:$socksPort")
                        .put("disableUDP", disableUdp),
                )
                .put("quic", quicObj)

            if (server.fastOpen) {
                root.put("fastOpen", true)
            }
            if (effectivePortOrRange.contains('-')) {
                val hopSec = server.hopIntervalSeconds.coerceIn(5, 3600)
                root.put(
                    "transport",
                    JSONObject()
                        .put("type", "udp")
                        .put("udp", JSONObject().put("hopInterval", "${hopSec}s")),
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

        private fun normalizeRawUdpJsonToV2(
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

            // Translate Hysteria v1 `auth_str` -> `auth`
            if (!out.has("auth") || out.optString("auth").isBlank()) {
                val legacyAuth = out.optString("auth_str").trim()
                if (legacyAuth.isNotBlank()) {
                    out.put("auth", legacyAuth)
                }
            }
            out.remove("auth_str")

            // Translate Hysteria v1 `up_mbps` / `down_mbps` -> `bandwidth` and apply preset overrides
            val existingBw = out.optJSONObject("bandwidth")
            val jsonUp = existingBw?.optString("up")?.filter { it.isDigit() }?.toIntOrNull()
                ?: out.optInt("up_mbps", server.upMbps)
            val jsonDown = existingBw?.optString("down")?.filter { it.isDigit() }?.toIntOrNull()
                ?: out.optInt("down_mbps", server.downMbps)
            val finalUp = (tweak.udpUpMbps?.takeIf { it > 0 } ?: jsonUp).coerceAtLeast(1)
            val finalDown = (tweak.udpDownMbps?.takeIf { it > 0 } ?: jsonDown).coerceAtLeast(1)
            if (!out.has("bandwidth") || tweak.udpUpMbps != null || tweak.udpDownMbps != null) {
                out.put(
                    "bandwidth",
                    JSONObject()
                        .put("up", "$finalUp mbps")
                        .put("down", "$finalDown mbps"),
                )
            }
            out.remove("up_mbps")
            out.remove("down_mbps")

            // Translate Hysteria v1 string `obfs` -> `obfs.salamander`
            val obfsAny = out.opt("obfs")
            if (obfsAny is String) {
                if (obfsAny.isNotBlank()) {
                    out.put(
                        "obfs",
                        JSONObject()
                            .put("type", "salamander")
                            .put("salamander", JSONObject().put("password", obfsAny)),
                    )
                } else {
                    out.remove("obfs")
                }
            }

            // Translate Hysteria v1 top-level TLS keys (`server_name`, `insecure`, `ca`) -> `tls`
            val tlsObj = out.optJSONObject("tls") ?: JSONObject()
            val explicitTweakSni = tweak.sniHost.trim()
            if (explicitTweakSni.isNotBlank()) {
                tlsObj.put("sni", explicitTweakSni)
            } else if (!tlsObj.has("sni") || tlsObj.optString("sni").isBlank()) {
                val legacySni = out.optString("server_name").trim().ifBlank { parsedJsonHost }
                if (legacySni.isNotBlank()) tlsObj.put("sni", legacySni)
            }
            if (!tlsObj.has("insecure")) {
                tlsObj.put("insecure", out.optBoolean("insecure", server.allowInsecure))
            }
            if (out.has("ca") && !tlsObj.has("ca")) {
                tlsObj.put("ca", out.optString("ca"))
            }
            out.put("tls", tlsObj)
            out.remove("server_name")
            out.remove("insecure")
            out.remove("ca")

            // Translate Hysteria v1 receive window / MTU flags -> `quic`
            val quicObj = out.optJSONObject("quic") ?: JSONObject()
            val tweakRecvConn = tweak.udpRecvWindowConn?.takeIf { it > 0L }
            val recvConn = tweakRecvConn ?: out.optLong("recv_window_conn", 0L)
            val recvStream = out.optLong("recv_window", 0L)
            if (tweakRecvConn != null) {
                quicObj.put("initConnReceiveWindow", tweakRecvConn)
                quicObj.put("maxConnReceiveWindow", (tweakRecvConn * 2L).coerceAtLeast(tweakRecvConn))
            } else if (recvConn > 0L && !quicObj.has("initConnReceiveWindow")) {
                quicObj.put("initConnReceiveWindow", recvConn)
            }
            if (recvStream > 0L && !quicObj.has("initStreamReceiveWindow")) {
                quicObj.put("initStreamReceiveWindow", recvStream)
            }
            if (out.has("disable_mtu_discovery") && !quicObj.has("disablePathMTUDiscovery")) {
                quicObj.put("disablePathMTUDiscovery", out.optBoolean("disable_mtu_discovery", false))
            }
            if (!quicObj.has("maxIdleTimeout")) quicObj.put("maxIdleTimeout", "30s")
            if (!quicObj.has("keepAlivePeriod")) quicObj.put("keepAlivePeriod", "10s")
            out.put("quic", quicObj)
            out.remove("recv_window_conn")
            out.remove("recv_window")
            out.remove("disable_mtu_discovery")

            // Translate Hysteria v1 `fast_open` -> `fastOpen`
            if (out.has("fast_open") && !out.has("fastOpen")) {
                out.put("fastOpen", out.optBoolean("fast_open", false))
            }
            out.remove("fast_open")

            // Remove unsupported v1 top-level keys so Hysteria v2 parser never rejects them
            listOf("protocol", "retry", "retry_interval", "alpn", "resolve_preference", "acl", "http").forEach {
                out.remove(it)
            }

            if (portPart.contains('-') && !out.has("transport")) {
                val hopSec = server.hopIntervalSeconds.coerceIn(5, 3600)
                out.put(
                    "transport",
                    JSONObject()
                        .put("type", "udp")
                        .put("udp", JSONObject().put("hopInterval", "${hopSec}s")),
                )
            }

            val socksObj = out.optJSONObject("socks5") ?: JSONObject()
            socksObj.put("listen", "127.0.0.1:$socksPort")
            socksObj.put("disableUDP", disableUdp)
            out.put("socks5", socksObj)

            return out
        }
    }
}
