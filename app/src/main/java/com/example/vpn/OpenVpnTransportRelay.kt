package com.example.vpn

import android.net.VpnService
import com.example.data.converter.PayloadFormatter
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Local loopback TCP relay for OpenVPN (libopenvpn.so), mirroring injector/stunnel workflows
 * (TRP Tunnel / AT NET VPN):
 *  - SetupMode.HTTP_PAYLOAD: acts as local HTTP CONNECT proxy (127.0.0.1:port), intercepts
 *    OpenVPN's `CONNECT host:port`, injects custom HTTP/WS payload (with [split], [crlf], etc.)
 *    to the upstream proxy/server, confirms `200 Connection established` to OpenVPN, and relays bytes.
 *  - SetupMode.SSL_SNI: acts as local Stunnel client (127.0.0.1:port), wraps upstream TCP in
 *    TLS with SNI (`tweak.sniHost`), and relays raw OpenVPN traffic over TLS.
 *  - SetupMode.SSL_PAYLOAD: wraps upstream TCP in TLS with SNI, injects custom WSS/HTTP payload,
 *    consumes the HTTP 101/200 upgrade header, and relays raw OpenVPN traffic.
 */
class OpenVpnTransportRelay(
    private val vpnService: VpnService,
    private val scope: CoroutineScope,
    private val onLog: (LogLevel, String, LogStyle) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    val localPort: Int
        get() = serverSocket?.localPort ?: 0

    fun start(server: ServerProfile, tweak: TweakProfile): Int {
        stop()
        stopped.set(false)

        val bound = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        serverSocket = bound
        val port = bound.localPort
        onLog(
            LogLevel.PROTOCOL,
            "Contacting 127.0.0.1:$port via ${if (tweak.setupMode == SetupMode.HTTP_PAYLOAD) "HTTP Proxy" else tweak.setupMode.displayName}",
            LogStyle.DEFAULT,
        )

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !stopped.get() && !bound.isClosed) {
                val client = runCatching { bound.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) {
                    handleOpenVpnClient(client, server, tweak)
                }
            }
        }
        return port
    }

    private fun handleOpenVpnClient(
        client: Socket,
        server: ServerProfile,
        tweak: TweakProfile,
    ) {
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 0
            val clientIn = client.getInputStream()
            val clientOut = client.getOutputStream()

            val targetTcpPort = server.tcpPort.takeIf { it > 0 }
                ?: server.port.takeIf { it > 0 }
                ?: 1194
            val targetSslPort = server.sslPort.takeIf { it > 0 } ?: 443

            val resolvedSni = tweak.sniHost
                .trim()
                .replace("[host]", server.host)
                .ifBlank { server.host }

            when (tweak.setupMode) {
                SetupMode.HTTP_PAYLOAD -> {
                    val connectRequest = readHttpHeaderBlock(clientIn, maxBytes = 16 * 1024)
                    val parsedConnect = parseConnectTarget(connectRequest.headerText)
                    val ovpnTargetHost = parsedConnect?.first ?: server.host
                    val ovpnTargetPort = parsedConnect?.second ?: targetTcpPort
                    val effectiveServer = server.copy(
                        host = ovpnTargetHost.ifBlank { server.host },
                        port = ovpnTargetPort,
                        tcpPort = ovpnTargetPort,
                    )

                    val proxyHost = when {
                        !tweak.useDefaultProxy && tweak.remoteProxyHost.isNotBlank() ->
                            tweak.remoteProxyHost.trim()
                        else -> effectiveServer.host
                    }
                    val proxyPort = tweak.remoteProxyPort.takeIf { it > 0 } ?: ovpnTargetPort

                    onLog(
                        LogLevel.PROTOCOL,
                        "Connecting to: ${effectiveServer.host} : ${effectiveServer.serverType}",
                        LogStyle.DEFAULT,
                    )
                    onLog(LogLevel.PROTOCOL, "Selected Network: ${tweak.name}", LogStyle.DEFAULT)
                    if (tweak.customPayload.isNotBlank()) {
                        onLog(
                            LogLevel.PROTOCOL,
                            "Payload: ${"*".repeat(tweak.customPayload.length.coerceIn(24, 96))}",
                            LogStyle.DEFAULT,
                        )
                    }
                    onLog(LogLevel.PROTOCOL, "Injecting", LogStyle.DEFAULT)
                    val raw = openProtectedTcp(proxyHost, proxyPort)
                    upstream = raw

                    sendPayloadSegments(raw.getOutputStream(), effectiveServer, tweak, ovpnTargetPort)

                    val proxyResp = readHttpHeaderBlock(raw.getInputStream(), maxBytes = 32 * 1024)
                    val statusLine = proxyResp.headerText.lineSequence().firstOrNull().orEmpty().trim()
                    val statusCode = parseHttpStatusCode(statusLine)
                    if (statusLine.isNotBlank()) {
                        onLog(LogLevel.PROTOCOL, formatStatusLogLine(statusLine), LogStyle.BOLD)
                    }

                    if (statusCode in 200..299 || statusCode == 101) {
                        clientOut.write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                        clientOut.flush()
                        if (proxyResp.trailingBytes.isNotEmpty()) {
                            clientOut.write(proxyResp.trailingBytes)
                            clientOut.flush()
                        }
                        if (connectRequest.trailingBytes.isNotEmpty()) {
                            raw.getOutputStream().write(connectRequest.trailingBytes)
                            raw.getOutputStream().flush()
                        }
                    } else {
                        val errReply = if (proxyResp.headerText.isNotBlank()) {
                            proxyResp.headerText
                        } else {
                            "HTTP/1.1 502 Bad Gateway\r\n\r\n"
                        }
                        onLog(LogLevel.ERROR, "OpenVPN proxy handshake rejected ($statusLine)", LogStyle.ERROR)
                        clientOut.write(errReply.toByteArray(Charsets.ISO_8859_1))
                        clientOut.flush()
                        return
                    }
                }

                SetupMode.SSL_SNI -> {
                    onLog(
                        LogLevel.PROTOCOL,
                        "Connecting to: ${server.host} : ${server.serverType}",
                        LogStyle.DEFAULT,
                    )
                    onLog(LogLevel.PROTOCOL, "Selected Network: ${tweak.name}", LogStyle.DEFAULT)
                    onLog(LogLevel.PROTOCOL, "TLS SNI: $resolvedSni", LogStyle.DEFAULT)
                    val raw = openProtectedTcp(server.host, targetSslPort)
                    val ssl = wrapWithSniTls(
                        rawSocket = raw,
                        host = server.host,
                        port = targetSslPort,
                        sni = resolvedSni,
                        allowInsecure = server.allowInsecure,
                    )
                    upstream = ssl
                }

                SetupMode.SSL_PAYLOAD -> {
                    val upstreamHost = when {
                        !tweak.useDefaultProxy && tweak.remoteProxyHost.isNotBlank() ->
                            tweak.remoteProxyHost.trim()
                        else -> server.host
                    }
                    val upstreamPort = tweak.remoteProxyPort.takeIf { it > 0 } ?: targetSslPort

                    onLog(
                        LogLevel.PROTOCOL,
                        "Connecting to: $upstreamHost : ${server.serverType}",
                        LogStyle.DEFAULT,
                    )
                    onLog(LogLevel.PROTOCOL, "Selected Network: ${tweak.name}", LogStyle.DEFAULT)
                    if (tweak.customPayload.isNotBlank()) {
                        onLog(
                            LogLevel.PROTOCOL,
                            "Payload: ${"*".repeat(tweak.customPayload.length.coerceIn(24, 96))}",
                            LogStyle.DEFAULT,
                        )
                    }
                    onLog(LogLevel.PROTOCOL, "Injecting", LogStyle.DEFAULT)
                    val raw = openProtectedTcp(upstreamHost, upstreamPort)
                    val ssl = wrapWithSniTls(
                        rawSocket = raw,
                        host = upstreamHost,
                        port = upstreamPort,
                        sni = resolvedSni,
                        allowInsecure = server.allowInsecure,
                    )
                    upstream = ssl

                    if (tweak.customPayload.isNotBlank()) {
                        sendPayloadSegments(ssl.outputStream, server, tweak, upstreamPort)

                        val upgradeResp = readHttpHeaderBlock(ssl.inputStream, maxBytes = 32 * 1024)
                        val statusLine = upgradeResp.headerText.lineSequence().firstOrNull().orEmpty().trim()
                        if (statusLine.isNotBlank()) {
                            onLog(LogLevel.PROTOCOL, formatStatusLogLine(statusLine), LogStyle.BOLD)
                        }
                        if (upgradeResp.trailingBytes.isNotEmpty()) {
                            clientOut.write(upgradeResp.trailingBytes)
                            clientOut.flush()
                        }
                    }
                }

                else -> {
                    val raw = openProtectedTcp(server.host, targetTcpPort)
                    upstream = raw
                }
            }

            val remote = upstream ?: return
            remote.soTimeout = 0
            relayBidirectional(client, remote)
        } catch (t: Throwable) {
            if (!stopped.get()) {
                onLog(LogLevel.WARN, "OpenVPN relay notice: ${t.message ?: t.javaClass.simpleName}", LogStyle.WARNING)
            }
        } finally {
            runCatching { upstream?.close() }
            runCatching { client.close() }
        }
    }

    private fun openProtectedTcp(host: String, port: Int): Socket {
        val sock = Socket()
        val protected = vpnService.protect(sock)
        if (protected) {
            onLog(LogLevel.PROTOCOL, "Socket Protected!", LogStyle.DEFAULT)
        } else {
            onLog(LogLevel.WARN, "VpnService.protect() returned false for OpenVPN upstream socket", LogStyle.WARNING)
        }
        sock.tcpNoDelay = true
        sock.soTimeout = 15_000
        sock.connect(InetSocketAddress(host, port), 12_000)
        return sock
    }

    private fun wrapWithSniTls(
        rawSocket: Socket,
        host: String,
        port: Int,
        sni: String,
        allowInsecure: Boolean,
    ): SSLSocket {
        val factory = createSslSocketFactory(allowInsecure)
        val sslSocket = factory.createSocket(rawSocket, host, port, true) as SSLSocket
        if (sni.isNotBlank() && !isNumericIp(sni)) {
            val params: SSLParameters = sslSocket.sslParameters
            params.serverNames = listOf(SNIHostName(sni))
            sslSocket.sslParameters = params
        }
        sslSocket.startHandshake()
        return sslSocket
    }

    private fun createSslSocketFactory(allowInsecure: Boolean): SSLSocketFactory {
        if (!allowInsecure) {
            return SSLSocketFactory.getDefault() as SSLSocketFactory
        }
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            },
        )
        return SSLContext.getInstance("TLS").apply {
            init(null, trustAll, SecureRandom())
        }.socketFactory
    }

    private fun sendPayloadSegments(
        out: OutputStream,
        server: ServerProfile,
        tweak: TweakProfile,
        targetPort: Int,
    ) {
        val segments = if (tweak.customPayload.isNotBlank()) {
            PayloadFormatter.formatPayloadSegments(tweak.customPayload, server, tweak)
        } else {
            listOf(
                "CONNECT ${server.host}:$targetPort HTTP/1.1\r\nHost: ${server.host}:$targetPort\r\nConnection: Keep-Alive\r\n\r\n"
                    .toByteArray(Charsets.ISO_8859_1),
            )
        }
        segments.forEachIndexed { idx, bytes ->
            out.write(bytes)
            out.flush()
            if (idx < segments.lastIndex) {
                Thread.sleep(60L)
            }
        }
    }

    private fun relayBidirectional(local: Socket, remote: Socket) {
        val localIn = local.getInputStream()
        val localOut = local.getOutputStream()
        val remoteIn = remote.getInputStream()
        val remoteOut = remote.getOutputStream()

        val upstreamWriter = Thread {
            copyStream(localIn, remoteOut)
            runCatching { remote.shutdownOutput() }
        }.apply {
            isDaemon = true
            start()
        }

        copyStream(remoteIn, localOut)
        runCatching { local.shutdownOutput() }
        upstreamWriter.join(500L)
    }

    private fun copyStream(inp: InputStream, out: OutputStream) {
        runCatching {
            val buf = ByteArray(16 * 1024)
            while (!stopped.get()) {
                val read = inp.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
                out.flush()
            }
        }
    }

    fun stop() {
        stopped.set(true)
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private data class HttpHeaderRead(
        val headerText: String,
        val trailingBytes: ByteArray,
    )

    private fun readHttpHeaderBlock(input: InputStream, maxBytes: Int): HttpHeaderRead {
        val collected = ByteArrayOutputStream()
        var headerEndIndex = -1
        while (collected.size() < maxBytes) {
            val b = input.read()
            if (b < 0) break
            collected.write(b)
            val arr = collected.toByteArray()
            val len = arr.size
            if (len >= 4 &&
                arr[len - 4] == '\r'.code.toByte() &&
                arr[len - 3] == '\n'.code.toByte() &&
                arr[len - 2] == '\r'.code.toByte() &&
                arr[len - 1] == '\n'.code.toByte()
            ) {
                headerEndIndex = len
                break
            }
        }
        val all = collected.toByteArray()
        return if (headerEndIndex > 0) {
            HttpHeaderRead(
                headerText = String(all, 0, headerEndIndex, Charsets.ISO_8859_1),
                trailingBytes = all.copyOfRange(headerEndIndex, all.size),
            )
        } else {
            HttpHeaderRead(
                headerText = String(all, Charsets.ISO_8859_1),
                trailingBytes = ByteArray(0),
            )
        }
    }

    companion object {
        internal fun parseConnectTarget(httpHeader: String): Pair<String, Int>? {
            val firstLine = httpHeader.lineSequence().firstOrNull()?.trim().orEmpty()
            if (!firstLine.startsWith("CONNECT ", ignoreCase = true)) return null
            val target = firstLine.split(Regex("\\s+")).getOrNull(1).orEmpty()
            val colon = target.lastIndexOf(':')
            if (colon <= 0) return null
            val host = target.substring(0, colon).trim('[', ']')
            val port = target.substring(colon + 1).toIntOrNull() ?: return null
            return host to port
        }

        internal fun formatStatusLogLine(statusLine: String): String {
            val parts = statusLine.trim().split(Regex("\\s+"), limit = 3)
            val code = parts.getOrNull(1)?.toIntOrNull()
            val reason = parts.getOrNull(2).orEmpty().trim()
            return if (code != null) {
                if (reason.isNotBlank()) "Status: $code ($reason)" else "Status: $code"
            } else {
                "Status: $statusLine"
            }
        }

        internal fun parseHttpStatusCode(statusLine: String): Int {
            val parts = statusLine.trim().split(Regex("\\s+"))
            return parts.getOrNull(1)?.toIntOrNull() ?: 0
        }

        private fun isNumericIp(host: String): Boolean {
            val h = host.trim('[', ']')
            if (h.contains(':')) return true
            val parts = h.split('.')
            return parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
        }
    }
}
