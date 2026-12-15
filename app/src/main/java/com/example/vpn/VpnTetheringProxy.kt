package com.example.vpn

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

data class TetheringState(
    val isRunning: Boolean = false,
    val httpProxyPort: Int = 8088,
    val lanIp: String = "192.168.43.1",
    val activeClients: Int = 0,
    val relayedBytes: Long = 0L,
    val error: String? = null,
)

/**
 * Local LAN HTTP CONNECT / HTTP proxy server bound on 0.0.0.0:8088 so hotspot/Wi-Fi
 * tethered devices can route traffic through the active VPN SOCKS5 tunnel (127.0.0.1:10808).
 */
object VpnTetheringProxy {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    @Volatile
    private var upstreamSocksPort: Int? = null

    private val _state = MutableStateFlow(TetheringState())
    val state: StateFlow<TetheringState> = _state.asStateFlow()

    fun setUpstreamSocksPort(port: Int?) {
        upstreamSocksPort = port
    }

    fun start(httpPort: Int = 8088) {
        stop()
        val lanIp = IpHunterTool.findLanHotspotIp() ?: "0.0.0.0"
        runCatching {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress("0.0.0.0", httpPort))
            serverSocket = ss
            _state.value = TetheringState(
                isRunning = true,
                httpProxyPort = httpPort,
                lanIp = lanIp,
                activeClients = 0,
                relayedBytes = 0L,
                error = null,
            )
            VpnRuntimeState.log(LogLevel.INFO, "VPN Tethering proxy started on $lanIp:$httpPort")

            acceptJob = scope.launch {
                while (isActive && !ss.isClosed) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    launch(Dispatchers.IO) {
                        handleClient(client)
                    }
                }
            }
        }.onFailure { err ->
            _state.update {
                it.copy(
                    isRunning = false,
                    lanIp = lanIp,
                    error = err.message ?: "Failed to bind port $httpPort",
                )
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.update { it.copy(isRunning = false, activeClients = 0) }
    }

    private fun handleClient(client: Socket) {
        _state.update { it.copy(activeClients = it.activeClients + 1) }
        try {
            client.use { c ->
                c.soTimeout = 30_000
                val inp = c.getInputStream()
                val out = c.getOutputStream()

                val headerText = readHttpHeader(inp) ?: return
                val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
                val parts = firstLine.split(" ")
                if (parts.size < 2) return

                val method = parts[0].uppercase()
                val target = parts[1]

                if (method == "CONNECT") {
                    val host = target.substringBefore(":")
                    val port = target.substringAfter(":", "443").toIntOrNull() ?: 443
                    val upstream = openUpstreamSocket(host, port)
                    upstream.use { up ->
                        out.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                        out.flush()
                        relayBidirectional(c, up)
                    }
                } else {
                    val uri = java.net.URI(target)
                    val host = uri.host ?: extractHostHeader(headerText) ?: return
                    val port = if (uri.port > 0) uri.port else 80
                    val path = buildString {
                        append(uri.rawPath?.ifEmpty { "/" } ?: "/")
                        if (!uri.rawQuery.isNullOrEmpty()) append("?${uri.rawQuery}")
                    }
                    val rewritten = headerText.replaceFirst(target, path)
                    val upstream = openUpstreamSocket(host, port)
                    upstream.use { up ->
                        up.getOutputStream().write(rewritten.toByteArray())
                        up.getOutputStream().flush()
                        relayBidirectional(c, up)
                    }
                }
            }
        } catch (_: Exception) {
            // Client closed
        } finally {
            _state.update { it.copy(activeClients = (it.activeClients - 1).coerceAtLeast(0)) }
        }
    }

    private fun openUpstreamSocket(host: String, port: Int): Socket {
        val socksPort = upstreamSocksPort
        val s = Socket()
        s.tcpNoDelay = true
        s.soTimeout = 30_000
        if (socksPort != null) {
            s.connect(InetSocketAddress("127.0.0.1", socksPort), 10_000)
            socks5ConnectDomain(s, host, port)
        } else {
            s.connect(InetSocketAddress(host, port), 10_000)
        }
        return s
    }

    private fun socks5ConnectDomain(sock: Socket, host: String, port: Int) {
        val out = sock.getOutputStream()
        val inp = sock.getInputStream()
        out.write(byteArrayOf(0x05, 0x01, 0x00))
        out.flush()
        val greet = ByteArray(2)
        readExact(inp, greet)
        if (greet[0].toInt() != 0x05 || greet[1].toInt() != 0x00) {
            throw IllegalStateException("SOCKS5 greeting rejected")
        }
        val hostBytes = host.toByteArray()
        val req = ByteArray(4 + 1 + hostBytes.size + 2)
        req[0] = 0x05
        req[1] = 0x01
        req[2] = 0x00
        req[3] = 0x03
        req[4] = hostBytes.size.toByte()
        System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
        req[5 + hostBytes.size] = ((port ushr 8) and 0xFF).toByte()
        req[6 + hostBytes.size] = (port and 0xFF).toByte()
        out.write(req)
        out.flush()

        val head = ByteArray(4)
        readExact(inp, head)
        if (head[1].toInt() != 0x00) {
            throw IllegalStateException("SOCKS5 connect error ${head[1]}")
        }
        val skipLen = when (head[3].toInt()) {
            0x01 -> 4
            0x03 -> inp.read().coerceAtLeast(0)
            0x04 -> 16
            else -> 0
        }
        if (skipLen > 0) readExact(inp, ByteArray(skipLen))
        readExact(inp, ByteArray(2))
    }

    private fun readExact(inp: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val r = inp.read(buf, off, buf.size - off)
            if (r < 0) throw IllegalStateException("EOF")
            off += r
        }
    }

    private fun relayBidirectional(a: Socket, b: Socket) {
        val t = Thread {
            runCatching { copyStream(a.getInputStream(), b.getOutputStream()) }
            runCatching { b.shutdownOutput() }
        }
        t.start()
        runCatching { copyStream(b.getInputStream(), a.getOutputStream()) }
        t.join(500)
    }

    private fun copyStream(inp: InputStream, out: OutputStream) {
        val buf = ByteArray(8192)
        while (true) {
            val r = inp.read(buf)
            if (r <= 0) break
            out.write(buf, 0, r)
            out.flush()
            _state.update { it.copy(relayedBytes = it.relayedBytes + r.toLong()) }
        }
    }

    private fun readHttpHeader(inp: InputStream): String? {
        val buf = ByteArray(4096)
        var total = 0
        while (total < buf.size) {
            val b = inp.read()
            if (b < 0) break
            buf[total++] = b.toByte()
            if (total >= 4 &&
                buf[total - 4] == '\r'.code.toByte() &&
                buf[total - 3] == '\n'.code.toByte() &&
                buf[total - 2] == '\r'.code.toByte() &&
                buf[total - 1] == '\n'.code.toByte()
            ) {
                return String(buf, 0, total)
            }
        }
        return null
    }

    private fun extractHostHeader(headers: String): String? {
        return headers.lineSequence()
            .firstOrNull { it.startsWith("Host:", ignoreCase = true) }
            ?.substringAfter(":")
            ?.trim()
            ?.substringBefore(":")
    }
}
