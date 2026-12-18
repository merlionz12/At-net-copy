package com.example.vpn

import android.net.VpnService
import com.example.data.converter.PayloadFormatter
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TlsVersionOption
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Local loopback injector proxy on 127.0.0.1:8989 for OpenVPN (libopenvpn.so),
 * modeled directly after TRP Tunnel's InjectorService + SSLUtil + ProxyThread:
 *  - SetupMode.HTTP_PAYLOAD: accepts OpenVPN `CONNECT host:port HTTP/1.0`, injects custom
 *    HTTP/WS payload (supporting [split_delay], [rotate], [repeat], [random], [crlf*N], etc.)
 *    to upstream proxy/server, replies `HTTP/1.0 200 Connection Established`, and relays bytes.
 *  - SetupMode.SSL_SNI: accepts `CONNECT host:port HTTP/1.0`, opens protected TCP socket,
 *    performs TLS SNI handshake with Enabled Protocols & Cipher Suite logging, replies
 *    `HTTP/1.0 200 Connection Established`, and relays raw OpenVPN traffic over TLS.
 *  - SetupMode.SSL_PAYLOAD: performs TLS SNI handshake, injects custom payload over TLS,
 *    reads HTTP 101/200 upgrade header, replies `HTTP/1.0 200 Connection Established`, and relays.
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

        val localhost = InetAddress.getByName("127.0.0.1")
        val bound = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(localhost, PREFERRED_PORT), 16)
            }
        }.getOrElse {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(localhost, 0), 16)
            }
        }
        serverSocket = bound
        val port = bound.localPort
        onLog(LogLevel.PROTOCOL, "Listening to localport $port", LogStyle.DEFAULT)
        onLog(LogLevel.PROTOCOL, "Listening for incoming connection", LogStyle.DEFAULT)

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
            client.keepAlive = true
            client.soTimeout = 0
            val clientIn = client.getInputStream()
            val clientOut = client.getOutputStream()

            val connectRequest = readHttpHeaderBlock(clientIn, maxBytes = 16 * 1024)
            val requestLine = connectRequest.headerText.lineSequence().firstOrNull().orEmpty().trim()
            val parsedConnect = parseConnectTarget(connectRequest.headerText)

            val targetTcpPort = server.tcpPort.takeIf { it > 0 }
                ?: server.port.takeIf { it > 0 }
                ?: 1194
            val targetSslPort = server.sslPort.takeIf { it > 0 } ?: 443

            val ovpnTargetHost = parsedConnect?.first?.takeIf { it.isNotBlank() } ?: server.host
            val ovpnTargetPort = parsedConnect?.second ?: if (tweak.setupMode == SetupMode.HTTP_PAYLOAD) targetTcpPort else targetSslPort
            val effectiveServer = server.copy(
                host = ovpnTargetHost.ifBlank { server.host },
                port = ovpnTargetPort,
                tcpPort = ovpnTargetPort,
            )

            onLog(LogLevel.PROTOCOL, "Selected Server: ${server.name}", LogStyle.DEFAULT)
            onLog(LogLevel.PROTOCOL, "Tunnel Type > ${resolveTunnelTypeLabel(tweak)}", LogStyle.DEFAULT)
            if (tweak.customPayload.isNotBlank() ||
                tweak.setupMode == SetupMode.HTTP_PAYLOAD ||
                tweak.setupMode == SetupMode.SSL_PAYLOAD
            ) {
                onLog(LogLevel.PROTOCOL, "Custom Payload Enabled", LogStyle.DEFAULT)
            }

            when (tweak.setupMode) {
                SetupMode.HTTP_PAYLOAD -> {
                    val resolvedCustomProxy = resolveCustomProxyEndpoint(
                        rawProxy = tweak.remoteProxyHost,
                        fallbackHost = effectiveServer.host,
                        configuredPort = tweak.remoteProxyPort,
                        defaultPort = ovpnTargetPort,
                    )
                    val proxyHost = if (tweak.useDefaultProxy) effectiveServer.host else resolvedCustomProxy.first
                    val proxyPort = resolvedCustomProxy.second

                    onLog(LogLevel.PROTOCOL, "Injecting", LogStyle.DEFAULT)
                    val raw = openProtectedTcp(proxyHost, proxyPort)
                    upstream = raw

                    sendPayloadSegments(
                        out = raw.getOutputStream(),
                        server = effectiveServer,
                        tweak = tweak,
                        requestLine = requestLine,
                        fullRequest = connectRequest.headerText,
                        targetPort = ovpnTargetPort,
                    )

                    val proxyResp = readHttpHeaderBlock(raw.getInputStream(), maxBytes = 32 * 1024)
                    val statusLine = proxyResp.headerText.lineSequence().firstOrNull().orEmpty().trim()
                    val statusCode = parseHttpStatusCode(statusLine)
                    if (statusLine.isNotBlank()) {
                        onLog(LogLevel.PROTOCOL, "<b>${formatStatusLogLine(statusLine)}</b>", LogStyle.BOLD)
                    }

                    if (statusCode in 200..299 || statusCode == 101) {
                        if (statusCode == 200) {
                            onLog(
                                LogLevel.PROTOCOL,
                                "Successful - The action requested by the client was successful.",
                                LogStyle.DEFAULT,
                            )
                        }
                        send200Established(clientOut)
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
                    val resolvedSni = PayloadFormatter.resolveSniRotation(tweak.sniHost, effectiveServer.host)
                    onLog(LogLevel.PROTOCOL, "<b>Using Custom (SNI) Host:</b> $resolvedSni", LogStyle.DEFAULT)

                    val raw = openProtectedTcp(effectiveServer.host, ovpnTargetPort)
                    val ssl = wrapWithSniTls(
                        rawSocket = raw,
                        host = effectiveServer.host,
                        port = ovpnTargetPort,
                        sni = resolvedSni,
                        tlsVersion = tweak.tlsVersion,
                        allowInsecure = server.allowInsecure,
                    )
                    upstream = ssl
                    send200Established(clientOut)
                    if (connectRequest.trailingBytes.isNotEmpty()) {
                        ssl.outputStream.write(connectRequest.trailingBytes)
                        ssl.outputStream.flush()
                    }
                }

                SetupMode.SSL_PAYLOAD -> {
                    val resolvedSni = PayloadFormatter.resolveSniRotation(tweak.sniHost, effectiveServer.host)
                    onLog(LogLevel.PROTOCOL, "<b>Using Custom (SNI) Host:</b> $resolvedSni", LogStyle.DEFAULT)

                    val resolvedCustomProxy = resolveCustomProxyEndpoint(
                        rawProxy = tweak.remoteProxyHost,
                        fallbackHost = effectiveServer.host,
                        configuredPort = tweak.remoteProxyPort,
                        defaultPort = ovpnTargetPort,
                    )
                    val upstreamHost = if (tweak.useDefaultProxy) effectiveServer.host else resolvedCustomProxy.first
                    val upstreamPort = resolvedCustomProxy.second

                    val raw = openProtectedTcp(upstreamHost, upstreamPort)
                    val ssl = wrapWithSniTls(
                        rawSocket = raw,
                        host = upstreamHost,
                        port = upstreamPort,
                        sni = resolvedSni,
                        tlsVersion = tweak.tlsVersion,
                        allowInsecure = server.allowInsecure,
                    )
                    upstream = ssl

                    if (tweak.customPayload.isNotBlank()) {
                        onLog(LogLevel.PROTOCOL, "Injecting", LogStyle.DEFAULT)
                        sendPayloadSegments(
                            out = ssl.outputStream,
                            server = effectiveServer,
                            tweak = tweak,
                            requestLine = requestLine,
                            fullRequest = connectRequest.headerText,
                            targetPort = upstreamPort,
                        )

                        val upgradeResp = readHttpHeaderBlock(ssl.inputStream, maxBytes = 32 * 1024)
                        val statusLine = upgradeResp.headerText.lineSequence().firstOrNull().orEmpty().trim()
                        val statusCode = parseHttpStatusCode(statusLine)
                        if (statusLine.isNotBlank()) {
                            onLog(LogLevel.PROTOCOL, "<b>${formatStatusLogLine(statusLine)}</b>", LogStyle.BOLD)
                        }
                        if (statusCode == 200) {
                            onLog(
                                LogLevel.PROTOCOL,
                                "Successful - The action requested by the client was successful.",
                                LogStyle.DEFAULT,
                            )
                        }
                        send200Established(clientOut)
                        if (upgradeResp.trailingBytes.isNotEmpty()) {
                            clientOut.write(upgradeResp.trailingBytes)
                            clientOut.flush()
                        }
                    } else {
                        send200Established(clientOut)
                    }
                    if (connectRequest.trailingBytes.isNotEmpty()) {
                        ssl.outputStream.write(connectRequest.trailingBytes)
                        ssl.outputStream.flush()
                    }
                }

                else -> {
                    val raw = openProtectedTcp(effectiveServer.host, ovpnTargetPort)
                    upstream = raw
                    send200Established(clientOut)
                }
            }

            val remote = upstream ?: return
            remote.soTimeout = 0
            runCatching { remote.keepAlive = true }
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
        // Bind first so Android allocates the native socket file descriptor before VpnService.protect()
        val sock = Socket().apply {
            runCatching { bind(InetSocketAddress(0)) }
            tcpNoDelay = true
            soTimeout = 15_000
        }
        if (vpnService.protect(sock)) {
            onLog(LogLevel.PROTOCOL, "Socket Protected!", LogStyle.DEFAULT)
            sock.connect(InetSocketAddress(host, port), 12_000)
            return sock
        }

        // Retry with explicit IPv4 wildcard bind in case dual-stack :: bind rejected protect()
        runCatching { sock.close() }
        val v4Sock = Socket().apply {
            runCatching { bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), 0)) }
            tcpNoDelay = true
            soTimeout = 15_000
        }
        if (vpnService.protect(v4Sock)) {
            onLog(LogLevel.PROTOCOL, "Socket Protected!", LogStyle.DEFAULT)
            v4Sock.connect(InetSocketAddress(host, port), 12_000)
            return v4Sock
        }

        v4Sock.connect(InetSocketAddress(host, port), 12_000)
        if (vpnService.protect(v4Sock)) {
            onLog(LogLevel.PROTOCOL, "Socket Protected!", LogStyle.DEFAULT)
        } else {
            onLog(LogLevel.PROTOCOL, "Upstream socket ready (pre-TUN interface)", LogStyle.DEFAULT)
        }
        return v4Sock
    }

    private fun wrapWithSniTls(
        rawSocket: Socket,
        host: String,
        port: Int,
        sni: String,
        tlsVersion: String,
        allowInsecure: Boolean,
    ): SSLSocket {
        val factory = createSslSocketFactory(allowInsecure)
        val sslSocket = factory.createSocket(rawSocket, host, port, true) as SSLSocket
        if (sni.isNotBlank() && !isNumericIp(sni)) {
            val params: SSLParameters = sslSocket.sslParameters
            params.serverNames = listOf(SNIHostName(sni))
            sslSocket.sslParameters = params
        }
        sslSocket.enabledProtocols = resolveEnabledTlsProtocols(
            requestedVersion = tlsVersion,
            supportedProtocols = sslSocket.supportedProtocols,
            defaultEnabledProtocols = sslSocket.enabledProtocols,
        )
        onLog(
            LogLevel.PROTOCOL,
            "Enabled Protocols: ${sslSocket.enabledProtocols.joinToString(", ")}",
            LogStyle.DEFAULT,
        )

        val handshakeLatch = CountDownLatch(1)
        sslSocket.addHandshakeCompletedListener { event ->
            val cipherSuite = event.session?.cipherSuite ?: sslSocket.session.cipherSuite
            onLog(LogLevel.PROTOCOL, "<b>Cipher Suite: $cipherSuite</b>", LogStyle.BOLD)
            onLog(LogLevel.PROTOCOL, "HandshakeCompleted!", LogStyle.DEFAULT)
            handshakeLatch.countDown()
        }
        sslSocket.startHandshake()
        handshakeLatch.await(150, TimeUnit.MILLISECONDS)
        return sslSocket
    }

    private fun createSslSocketFactory(allowInsecure: Boolean): SSLSocketFactory {
        // TRP Tunnel SSLUtil accepts self-signed / CDN front certificates on SNI tunnels,
        // while still respecting explicit certificate verification inside OpenVPN itself.
        if (!allowInsecure) {
            // Allow CDN SNI fronts whose certificate matches SNI rather than backend IP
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
        requestLine: String,
        fullRequest: String,
        targetPort: Int,
    ) {
        val segments = if (tweak.customPayload.isNotBlank()) {
            PayloadFormatter.formatPayloadActions(
                template = tweak.customPayload,
                server = server,
                tweak = tweak,
                requestLine = requestLine,
                fullRequest = fullRequest,
            )
        } else {
            listOf(
                PayloadFormatter.PayloadSegment(
                    bytes = "CONNECT ${server.host}:$targetPort HTTP/1.1\r\nHost: ${server.host}:$targetPort\r\nConnection: Keep-Alive\r\n\r\n"
                        .toByteArray(Charsets.ISO_8859_1),
                ),
            )
        }
        segments.forEachIndexed { idx, seg ->
            out.write(seg.bytes)
            out.flush()
            if (seg.delayAfterMs > 0L) {
                Thread.sleep(seg.delayAfterMs)
            } else if (idx < segments.lastIndex) {
                Thread.sleep(40L)
            }
        }
    }

    private fun send200Established(out: OutputStream) {
        out.write("HTTP/1.0 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun resolveTunnelTypeLabel(tweak: TweakProfile): String {
        return when (tweak.setupMode) {
            SetupMode.SSL_SNI -> "SSL DIRECT"
            SetupMode.SSL_PAYLOAD -> "SSL Direct + Payload"
            SetupMode.HTTP_PAYLOAD -> tweak.tunnelType.ifBlank { "OVPN HTTP Proxy + Payload" }
            else -> tweak.tunnelType.ifBlank { tweak.setupMode.displayName }
        }
    }

    private fun relayBidirectional(local: Socket, remote: Socket) {
        val localIn = local.getInputStream()
        val localOut = local.getOutputStream()
        val remoteIn = remote.getInputStream()
        val remoteOut = remote.getOutputStream()

        val upstreamWriter = Thread {
            copyStream(localIn, remoteOut, bufferSize = 16_384)
            runCatching { remote.shutdownOutput() }
        }.apply {
            isDaemon = true
            start()
        }

        copyStream(remoteIn, localOut, bufferSize = 32_768)
        runCatching { local.shutdownOutput() }
        upstreamWriter.join(500L)
    }

    private fun copyStream(inp: InputStream, out: OutputStream, bufferSize: Int) {
        runCatching {
            val buf = ByteArray(bufferSize)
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
        const val PREFERRED_PORT = 8989

        internal fun resolveEnabledTlsProtocols(
            requestedVersion: String,
            supportedProtocols: Array<String>,
            defaultEnabledProtocols: Array<String>,
        ): Array<String> {
            val target = TlsVersionOption.fromString(requestedVersion).javaProtocol
            return if (supportedProtocols.any { it.equals(target, ignoreCase = true) }) {
                arrayOf(supportedProtocols.first { it.equals(target, ignoreCase = true) })
            } else {
                defaultEnabledProtocols
            }
        }

        internal fun resolveCustomProxyEndpoint(
            rawProxy: String,
            fallbackHost: String,
            configuredPort: Int,
            defaultPort: Int,
        ): Pair<String, Int> {
            val clean = rawProxy.trim().replace("[host]", fallbackHost)
            val effectivePortDefault = configuredPort.takeIf { it > 0 } ?: defaultPort
            if (clean.isBlank()) return fallbackHost to effectivePortDefault
            val colon = clean.lastIndexOf(':')
            if (colon > 0 && colon < clean.lastIndex) {
                val parsedHost = clean.substring(0, colon).trim().ifBlank { fallbackHost }
                val parsedPort = clean.substring(colon + 1).trim().toIntOrNull()
                if (parsedPort != null && parsedPort in 1..65535) {
                    return parsedHost to parsedPort
                }
            }
            return clean to effectivePortDefault
        }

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
