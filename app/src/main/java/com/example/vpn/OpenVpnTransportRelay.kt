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
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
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
 *    handles HTTP 100/101/200 upgrade headers or raw TLS+payload streams, replies
 *    `HTTP/1.0 200 Connection Established`, and relays.
 */
class OpenVpnTransportRelay(
    private val vpnService: VpnService,
    private val scope: CoroutineScope,
    private val onLog: (LogLevel, String, LogStyle) -> Unit,
    private val onFatalMismatch: (String) -> Unit = {},
) {
    private val stopped = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val resolvedAddressCache = ConcurrentHashMap<String, InetAddress>()

    val localPort: Int
        get() = serverSocket?.localPort ?: 0

    fun start(server: ServerProfile, tweak: TweakProfile): Int {
        stop()
        stopped.set(false)
        resolvedAddressCache.clear()

        // Pre-resolve target hosts before TUN opens so reconnects never hit a DNS-over-TUN loop
        scope.launch(Dispatchers.IO) {
            listOf(server.host.trim(), tweak.remoteProxyHost.trim().substringBefore(':'))
                .filter { it.isNotBlank() && !it.startsWith("[") }
                .distinct()
                .forEach { host ->
                    runCatching { InetAddress.getByName(host) }.getOrNull()?.let { addr ->
                        resolvedAddressCache[host] = addr
                        addr.hostAddress?.takeIf { it.isNotBlank() }?.let { resolvedIp ->
                            VpnRuntimeState.addSensitiveTerms(listOf(resolvedIp))
                        }
                    }
                }
        }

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
        var inspectedRemotePort = server.port
        try {
            client.tcpNoDelay = true
            client.keepAlive = true
            client.soTimeout = 0
            val clientIn = client.getInputStream()
            val clientOut = client.getOutputStream()

            val connectRequest = readHttpHeaderBlock(clientIn, maxBytes = 16 * 1024, requireHttpPrefix = true)
            val requestLine = connectRequest.headerText.lineSequence().firstOrNull().orEmpty().trim()
            val parsedConnect = parseConnectTarget(connectRequest.headerText)

            val targetTcpPort = server.tcpPort.takeIf { it > 0 }
                ?: server.port.takeIf { it > 0 }
                ?: 1194
            val targetSslPort = server.sslPort.takeIf { it > 0 } ?: 443

            val ovpnTargetHost = parsedConnect?.first?.takeIf { it.isNotBlank() } ?: server.host
            val ovpnTargetPort = when (tweak.setupMode) {
                SetupMode.SSL_SNI -> parsedConnect?.second ?: targetSslPort
                else -> parsedConnect?.second ?: targetTcpPort
            }
            val effectiveServer = server.copy(
                host = ovpnTargetHost.ifBlank { server.host },
                port = ovpnTargetPort,
                tcpPort = ovpnTargetPort,
            )

            onLog(LogLevel.PROTOCOL, "Connecting to: : ${server.name}", LogStyle.DEFAULT)
            onLog(LogLevel.PROTOCOL, "Selected Network: ${tweak.name}", LogStyle.DEFAULT)
            val hasPayload = tweak.customPayload.isNotBlank() ||
                tweak.setupMode == SetupMode.HTTP_PAYLOAD ||
                tweak.setupMode == SetupMode.SSL_PAYLOAD
            if (hasPayload) {
                val payloadLen = tweak.customPayload.length.takeIf { it > 0 } ?: 96
                onLog(LogLevel.PROTOCOL, "Payload: ${"*".repeat(payloadLen.coerceIn(32, 160))}", LogStyle.DEFAULT)
            }

            var awaitingPostContinueHttp = false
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
                    inspectedRemotePort = proxyPort

                    if (!tweak.useDefaultProxy && tweak.remoteProxyHost.isNotBlank()) {
                        onLog(
                            LogLevel.PROTOCOL,
                            "[Proxy Server]: Connecting to ${maskHost(proxyHost)}:${maskPort(proxyPort)}",
                            LogStyle.DEFAULT,
                        )
                    }
                    if (tweak.autoReplaceHeader) {
                        onLog(LogLevel.PROTOCOL, "Auto Replace Enabled", LogStyle.DEFAULT)
                    }
                    onLog(LogLevel.PROTOCOL, "Injecting", LogStyle.DEFAULT)
                    val raw = openProtectedTcp(proxyHost, proxyPort)
                    upstream = raw

                    val segmentCount = sendPayloadSegments(
                        out = raw.getOutputStream(),
                        server = effectiveServer,
                        tweak = tweak,
                        requestLine = requestLine,
                        fullRequest = connectRequest.headerText,
                        targetPort = ovpnTargetPort,
                    )

                    val handshake = processUpstreamHttpHandshake(
                        socket = raw,
                        input = raw.getInputStream(),
                        splitSegmentsSent = segmentCount,
                        autoReplaceHeader = tweak.autoReplaceHeader,
                        stopOnSshBanner = false,
                    )
                    handshake.statusLines.forEach { line ->
                        onLog(LogLevel.PROTOCOL, "<b>${formatStatusLogLine(line)}</b>", LogStyle.BOLD)
                    }

                    if (handshake.accepted) {
                        if (handshake.autoReplaced) {
                            onLog(LogLevel.PROTOCOL, "Proxy: Auto Replace Header", LogStyle.DEFAULT)
                        }
                        awaitingPostContinueHttp = handshake.lastStatusCode == 100 ||
                            (tweak.autoReplaceHeader && segmentCount > 1)
                        send200Established(clientOut)
                        if (handshake.trailingBytes.isNotEmpty() && !looksLikeUnexpectedPlainTextStream(handshake.trailingBytes)) {
                            clientOut.write(handshake.trailingBytes)
                            clientOut.flush()
                        } else if (handshake.trailingBytes.isNotEmpty()) {
                            handleUnexpectedPlainTextStream(handshake.trailingBytes, proxyPort)
                            clientOut.close()
                            return
                        }
                        if (connectRequest.trailingBytes.isNotEmpty()) {
                            raw.getOutputStream().write(connectRequest.trailingBytes)
                            raw.getOutputStream().flush()
                        }
                    } else if (!handshake.sawHttpResponse && handshake.trailingBytes.isNotEmpty()) {
                        if (looksLikeUnexpectedPlainTextStream(handshake.trailingBytes)) {
                            handleUnexpectedPlainTextStream(handshake.trailingBytes, proxyPort)
                            clientOut.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                            clientOut.flush()
                            return
                        }
                        // Non-HTTP binary stream arrived immediately after payload (e.g. direct OpenVPN)
                        send200Established(clientOut)
                        clientOut.write(handshake.trailingBytes)
                        clientOut.flush()
                        if (connectRequest.trailingBytes.isNotEmpty()) {
                            raw.getOutputStream().write(connectRequest.trailingBytes)
                            raw.getOutputStream().flush()
                        }
                    } else {
                        val errReply = "HTTP/1.1 502 Bad Gateway\r\n\r\n"
                        onLog(LogLevel.ERROR, "OpenVPN proxy handshake rejected (${handshake.statusLines.lastOrNull().orEmpty()})", LogStyle.ERROR)
                        clientOut.write(errReply.toByteArray(Charsets.ISO_8859_1))
                        clientOut.flush()
                        return
                    }
                }

                SetupMode.SSL_SNI -> {
                    val resolvedSni = PayloadFormatter.resolveSniRotation(tweak.sniHost, effectiveServer.host)
                    onLog(LogLevel.PROTOCOL, "<b>Using Custom (SNI) Host:</b> ${maskHost(resolvedSni)}", LogStyle.DEFAULT)
                    inspectedRemotePort = ovpnTargetPort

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
                    onLog(LogLevel.PROTOCOL, "<b>Using Custom (SNI) Host:</b> ${maskHost(resolvedSni)}", LogStyle.DEFAULT)

                    val resolvedCustomProxy = resolveCustomProxyEndpoint(
                        rawProxy = tweak.remoteProxyHost,
                        fallbackHost = effectiveServer.host,
                        configuredPort = tweak.remoteProxyPort,
                        defaultPort = targetSslPort,
                    )
                    val upstreamHost = if (tweak.useDefaultProxy) effectiveServer.host else resolvedCustomProxy.first
                    val upstreamPort = if (tweak.useDefaultProxy) {
                        tweak.remoteProxyPort.takeIf { it > 0 } ?: targetSslPort
                    } else {
                        resolvedCustomProxy.second
                    }
                    inspectedRemotePort = upstreamPort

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
                        if (tweak.autoReplaceHeader) {
                            onLog(LogLevel.PROTOCOL, "Auto Replace Enabled", LogStyle.DEFAULT)
                        }
                        onLog(LogLevel.PROTOCOL, "Injecting", LogStyle.DEFAULT)
                        val segmentCount = sendPayloadSegments(
                            out = ssl.outputStream,
                            server = effectiveServer,
                            tweak = tweak,
                            requestLine = requestLine,
                            fullRequest = connectRequest.headerText,
                            targetPort = ovpnTargetPort,
                        )

                        val expectsHttpHandshake = tweak.tunnelType.contains("WS", ignoreCase = true) ||
                            tweak.tunnelType.contains("Proxy", ignoreCase = true) ||
                            tweak.remoteProxyHost.isNotBlank() ||
                            payloadStartsLikeHttpRequest(tweak.customPayload)

                        if (expectsHttpHandshake) {
                            val handshake = processUpstreamHttpHandshake(
                                socket = ssl,
                                input = ssl.inputStream,
                                splitSegmentsSent = segmentCount,
                                autoReplaceHeader = tweak.autoReplaceHeader,
                                stopOnSshBanner = false,
                            )
                            handshake.statusLines.forEach { line ->
                                onLog(LogLevel.PROTOCOL, "<b>${formatStatusLogLine(line)}</b>", LogStyle.BOLD)
                            }
                            if (handshake.accepted) {
                                if (handshake.autoReplaced) {
                                    onLog(LogLevel.PROTOCOL, "Proxy: Auto Replace Header", LogStyle.DEFAULT)
                                }
                                awaitingPostContinueHttp = handshake.lastStatusCode == 100 ||
                                    (tweak.autoReplaceHeader && segmentCount > 1)
                                send200Established(clientOut)
                                if (handshake.trailingBytes.isNotEmpty() && !looksLikeUnexpectedPlainTextStream(handshake.trailingBytes)) {
                                    clientOut.write(handshake.trailingBytes)
                                    clientOut.flush()
                                } else if (handshake.trailingBytes.isNotEmpty()) {
                                    handleUnexpectedPlainTextStream(handshake.trailingBytes, upstreamPort)
                                    clientOut.close()
                                    return
                                }
                            } else if (!handshake.sawHttpResponse && handshake.trailingBytes.isNotEmpty()) {
                                if (looksLikeUnexpectedPlainTextStream(handshake.trailingBytes)) {
                                    handleUnexpectedPlainTextStream(handshake.trailingBytes, upstreamPort)
                                    clientOut.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                                    clientOut.flush()
                                    return
                                }
                                send200Established(clientOut)
                                clientOut.write(handshake.trailingBytes)
                                clientOut.flush()
                            } else {
                                onLog(LogLevel.ERROR, "OpenVPN SSL payload handshake rejected (${handshake.statusLines.lastOrNull().orEmpty()})", LogStyle.ERROR)
                                clientOut.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                                clientOut.flush()
                                return
                            }
                        } else {
                            // Direct SSL + Payload (like TRP InjectorService MODE_SSL_DIRECT_WITH_PAYLOAD)
                            awaitingPostContinueHttp = true
                            send200Established(clientOut)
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
                    inspectedRemotePort = ovpnTargetPort
                    val raw = openProtectedTcp(effectiveServer.host, ovpnTargetPort)
                    upstream = raw
                    send200Established(clientOut)
                }
            }

            val remote = upstream
            remote.soTimeout = 0
            runCatching { remote.keepAlive = true }
            relayBidirectional(
                local = client,
                remote = remote,
                expectPossiblePostContinueHttp = awaitingPostContinueHttp,
                autoReplaceHeader = tweak.autoReplaceHeader,
                remotePortForDiagnostics = inspectedRemotePort,
            )
        } catch (t: Throwable) {
            if (!stopped.get()) {
                onLog(LogLevel.WARN, "OpenVPN relay notice: ${t.message ?: t.javaClass.simpleName}", LogStyle.WARNING)
            }
        } finally {
            runCatching { upstream?.close() }
            runCatching { client.close() }
        }
    }

    private fun resolveRemoteEndpointAddress(host: String, port: Int): InetSocketAddress {
        val clean = host.trim()
        val cached = resolvedAddressCache[clean]
        if (cached != null) return InetSocketAddress(cached, port)
        val resolved = runCatching { InetAddress.getByName(clean) }.getOrNull()
        if (resolved != null) {
            resolvedAddressCache[clean] = resolved
            resolved.hostAddress?.takeIf { it.isNotBlank() }?.let { resolvedIp ->
                VpnRuntimeState.addSensitiveTerms(listOf(resolvedIp))
            }
            return InetSocketAddress(resolved, port)
        }
        return InetSocketAddress(clean, port)
    }

    private fun openProtectedTcp(host: String, port: Int): Socket {
        val targetEndpoint = resolveRemoteEndpointAddress(host, port)
        // Bind first so Android allocates the native socket file descriptor before VpnService.protect()
        val sock = Socket().apply {
            runCatching { bind(InetSocketAddress(0)) }
            tcpNoDelay = true
            soTimeout = 15_000
        }
        if (vpnService.protect(sock)) {
            onLog(LogLevel.PROTOCOL, "Socket Protected!", LogStyle.DEFAULT)
            sock.connect(targetEndpoint, 12_000)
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
            v4Sock.connect(targetEndpoint, 12_000)
            return v4Sock
        }

        v4Sock.connect(targetEndpoint, 12_000)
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

        val loggedHandshake = AtomicBoolean(false)
        sslSocket.addHandshakeCompletedListener { event ->
            if (loggedHandshake.compareAndSet(false, true)) {
                val cipherSuite = event.session?.cipherSuite ?: sslSocket.session.cipherSuite
                onLog(LogLevel.PROTOCOL, "<b>Cipher Suite: $cipherSuite</b>", LogStyle.BOLD)
                onLog(LogLevel.PROTOCOL, "HandshakeCompleted!", LogStyle.DEFAULT)
            }
        }
        try {
            sslSocket.startHandshake()
        } catch (t: Throwable) {
            val reason = "TLS handshake failed (${tlsVersion.ifBlank { "TLS" }} on port ${maskPort(port)}): ${t.message ?: t.javaClass.simpleName}"
            onLog(LogLevel.ERROR, reason, LogStyle.ERROR)
            if (t is javax.net.ssl.SSLHandshakeException) {
                onFatalMismatch(reason)
            }
            throw t
        }
        if (loggedHandshake.compareAndSet(false, true)) {
            val cipherSuite = runCatching { sslSocket.session?.cipherSuite }.getOrNull().orEmpty()
            if (cipherSuite.isNotBlank()) {
                onLog(LogLevel.PROTOCOL, "<b>Cipher Suite: $cipherSuite</b>", LogStyle.BOLD)
            }
            onLog(LogLevel.PROTOCOL, "HandshakeCompleted!", LogStyle.DEFAULT)
        }
        return sslSocket
    }

    private fun createSslSocketFactory(allowInsecure: Boolean): SSLSocketFactory {
        val defaultFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(null as KeyStore?)
        }
        if (!allowInsecure) {
            return SSLContext.getInstance("TLS").apply {
                init(null, defaultFactory.trustManagers, SecureRandom())
            }.socketFactory
        }
        val platformTrustManager = defaultFactory.trustManagers
            .filterIsInstance<X509TrustManager>()
            .firstOrNull()
        val sniFrontTrustManager = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    if (chain.isNullOrEmpty()) throw CertificateException("Empty client certificate chain")
                    platformTrustManager?.checkClientTrusted(chain, authType)
                }

                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    if (chain.isNullOrEmpty()) throw CertificateException("Empty server certificate chain")
                    val verifiedBySystem = runCatching {
                        platformTrustManager?.checkServerTrusted(chain, authType)
                    }.isSuccess
                    if (!verifiedBySystem) {
                        // Allow CDN SNI front / self-signed tunnel endpoints only when user enabled allowInsecure
                        chain[0].checkValidity()
                    }
                }

                override fun getAcceptedIssuers(): Array<X509Certificate> =
                    platformTrustManager?.acceptedIssuers ?: emptyArray()
            },
        )
        return SSLContext.getInstance("TLS").apply {
            init(null, sniFrontTrustManager, SecureRandom())
        }.socketFactory
    }

    private fun sendPayloadSegments(
        out: OutputStream,
        server: ServerProfile,
        tweak: TweakProfile,
        requestLine: String,
        fullRequest: String,
        targetPort: Int,
    ): Int {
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
        return segments.size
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

    private fun handleUnexpectedPlainTextStream(bytes: ByteArray, port: Int) {
        val preview = String(bytes, 0, minOf(bytes.size, 64), Charsets.ISO_8859_1)
            .lineSequence()
            .firstOrNull()
            .orEmpty()
            .trim()
        if (preview.startsWith("SSH-")) {
            val msg = "Port ${maskPort(port)} returned SSH ($preview) instead of OpenVPN — set Server SSL/TCP Port to your OpenVPN port or switch to an SSH tweak"
            onLog(LogLevel.ERROR, msg, LogStyle.ERROR)
            onFatalMismatch(msg)
        } else {
            onLog(
                LogLevel.WARN,
                "Proxy/server sent non-OpenVPN response ($preview) — check payload/port pairing",
                LogStyle.WARNING,
            )
        }
    }

    private fun relayBidirectional(
        local: Socket,
        remote: Socket,
        expectPossiblePostContinueHttp: Boolean = false,
        autoReplaceHeader: Boolean = true,
        remotePortForDiagnostics: Int = 443,
    ) {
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

        copyUpstreamToOpenVpnClient(
            remoteIn = remoteIn,
            localOut = localOut,
            expectPossiblePostContinueHttp = expectPossiblePostContinueHttp,
            autoReplaceHeader = autoReplaceHeader,
            remotePortForDiagnostics = remotePortForDiagnostics,
        )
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

    private fun copyUpstreamToOpenVpnClient(
        remoteIn: InputStream,
        localOut: OutputStream,
        expectPossiblePostContinueHttp: Boolean,
        autoReplaceHeader: Boolean,
        remotePortForDiagnostics: Int,
    ) {
        runCatching {
            val buf = ByteArray(32_768)
            val firstRead = remoteIn.read(buf)
            if (firstRead <= 0) return@runCatching

            var initialBytes = buf.copyOf(firstRead)
            var hops = 0
            while (expectPossiblePostContinueHttp && startsWithHttpResponse(initialBytes) && hops < 4) {
                hops++
                val chained = consumeHttpHeaderFromBufferAndStream(initialBytes, remoteIn)
                val statusLine = chained.headerText.lineSequence().firstOrNull().orEmpty().trim()
                if (statusLine.isNotBlank()) {
                    onLog(LogLevel.PROTOCOL, "<b>${formatStatusLogLine(statusLine)}</b>", LogStyle.BOLD)
                }
                val statusCode = parseHttpStatusCode(statusLine)
                val accepted = statusCode in 100..299 || (autoReplaceHeader && statusCode in 100..599)
                if (!accepted) {
                    onLog(LogLevel.ERROR, "OpenVPN proxy rejected upgrade (${formatStatusLogLine(statusLine)})", LogStyle.ERROR)
                    return@runCatching
                }
                if (autoReplaceHeader && statusCode != 200) {
                    onLog(LogLevel.PROTOCOL, "Proxy: Auto Replace Header", LogStyle.DEFAULT)
                }
                val contentLength = parseContentLength(chained.headerText)
                initialBytes = if (contentLength > 0 && statusCode != 101 && statusCode != 200) {
                    drainExactBodyBytes(chained.trailingBytes, remoteIn, contentLength, socket = null)
                } else {
                    stripInlineHtmlIfNoContentLength(chained.trailingBytes, statusCode)
                }
                if (initialBytes.isEmpty()) break
            }

            if (initialBytes.isNotEmpty()) {
                if (looksLikeUnexpectedPlainTextStream(initialBytes)) {
                    handleUnexpectedPlainTextStream(initialBytes, remotePortForDiagnostics)
                    return@runCatching
                }
                localOut.write(initialBytes)
                localOut.flush()
            }

            while (!stopped.get()) {
                val read = remoteIn.read(buf)
                if (read <= 0) break
                localOut.write(buf, 0, read)
                localOut.flush()
            }
        }
    }

    fun stop() {
        stopped.set(true)
        resolvedAddressCache.clear()
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    companion object {
        const val PREFERRED_PORT = 8989

        internal data class HttpHeaderRead(
            val headerText: String,
            val trailingBytes: ByteArray,
        )

        internal data class UpstreamHandshakeResult(
            val accepted: Boolean,
            val lastStatusCode: Int,
            val statusLines: List<String>,
            val trailingBytes: ByteArray,
            val sawHttpResponse: Boolean,
            val autoReplaced: Boolean,
        )

        internal fun processUpstreamHttpHandshake(
            socket: Socket?,
            input: InputStream,
            splitSegmentsSent: Int,
            autoReplaceHeader: Boolean,
            stopOnSshBanner: Boolean = false,
        ): UpstreamHandshakeResult {
            val originalTimeout = runCatching { socket?.soTimeout ?: 15_000 }.getOrDefault(15_000)
            val statusLines = mutableListOf<String>()
            try {
                var current = readHttpHeaderBlock(
                    input = input,
                    maxBytes = 32 * 1024,
                    requireHttpPrefix = false,
                    stopOnSshBanner = stopOnSshBanner,
                )
                if (!startsWithHttpResponse(current.headerText.toByteArray(Charsets.ISO_8859_1))) {
                    val raw = current.headerText.toByteArray(Charsets.ISO_8859_1) + current.trailingBytes
                    return UpstreamHandshakeResult(
                        accepted = false,
                        lastStatusCode = 0,
                        statusLines = emptyList(),
                        trailingBytes = raw,
                        sawHttpResponse = false,
                        autoReplaced = false,
                    )
                }

                var statusCode = 0
                var hops = 0
                while (hops < 5) {
                    hops++
                    val statusLine = current.headerText.lineSequence().firstOrNull().orEmpty().trim()
                    statusCode = parseHttpStatusCode(statusLine)
                    if (statusLine.isNotBlank()) statusLines += statusLine

                    val contentLength = parseContentLength(current.headerText)
                    val shouldDrainBody = contentLength > 0 &&
                        statusCode != 101 &&
                        (statusCode != 200 || splitSegmentsSent > 1)
                    var cleanTrailing = if (shouldDrainBody) {
                        drainExactBodyBytes(current.trailingBytes, input, contentLength, socket)
                    } else {
                        stripInlineHtmlIfNoContentLength(current.trailingBytes, statusCode)
                    }

                    if (statusCode == 100) {
                        if (startsWithHttpResponse(cleanTrailing)) {
                            current = consumeHttpHeaderFromBufferAndStream(cleanTrailing, input)
                            continue
                        }
                        if (cleanTrailing.isEmpty()) {
                            val nextChunk = readNextAvailableChunk(socket, input, timeoutMs = 2_000)
                            if (nextChunk != null && startsWithHttpResponse(nextChunk)) {
                                current = consumeHttpHeaderFromBufferAndStream(nextChunk, input)
                                continue
                            } else if (nextChunk != null) {
                                cleanTrailing = nextChunk
                            }
                        }
                        current = HttpHeaderRead(current.headerText, cleanTrailing)
                        break
                    }

                    val mayHaveSplitFollowUp = splitSegmentsSent > 1 && statusCode != 101
                    if (mayHaveSplitFollowUp) {
                        if (startsWithHttpResponse(cleanTrailing)) {
                            current = consumeHttpHeaderFromBufferAndStream(cleanTrailing, input)
                            continue
                        }
                        val startsWithSsh = cleanTrailing.size >= 4 &&
                            String(cleanTrailing, 0, 4, Charsets.ISO_8859_1) == "SSH-"
                        if (cleanTrailing.isEmpty() && !startsWithSsh) {
                            val peeked = readNextAvailableChunk(socket, input, timeoutMs = 1_400)
                            if (peeked != null && startsWithHttpResponse(peeked)) {
                                current = consumeHttpHeaderFromBufferAndStream(peeked, input)
                                continue
                            } else if (peeked != null) {
                                cleanTrailing = peeked
                            }
                        }
                    }

                    current = HttpHeaderRead(current.headerText, cleanTrailing)
                    break
                }

                val accepted = (statusCode in 100..299) || (autoReplaceHeader && statusCode in 100..599)
                val autoReplaced = accepted && autoReplaceHeader && statusCode != 200
                return UpstreamHandshakeResult(
                    accepted = accepted,
                    lastStatusCode = statusCode,
                    statusLines = statusLines,
                    trailingBytes = current.trailingBytes,
                    sawHttpResponse = true,
                    autoReplaced = autoReplaced,
                )
            } finally {
                if (socket != null) {
                    runCatching { socket.soTimeout = originalTimeout }
                }
            }
        }

        private fun readNextAvailableChunk(socket: Socket?, input: InputStream, timeoutMs: Int): ByteArray? {
            if (socket == null && input.available() <= 0) return null
            val prev = runCatching { socket?.soTimeout ?: 0 }.getOrDefault(0)
            return try {
                if (socket != null) socket.soTimeout = timeoutMs
                val buf = ByteArray(4096)
                val n = input.read(buf)
                if (n > 0) buf.copyOf(n) else null
            } catch (_: Throwable) {
                null
            } finally {
                if (socket != null) {
                    runCatching { socket.soTimeout = prev }
                }
            }
        }

        private fun drainExactBodyBytes(
            initialTrailing: ByteArray,
            input: InputStream,
            contentLength: Int,
            socket: Socket?,
        ): ByteArray {
            val capped = contentLength.coerceIn(0, 262_144)
            if (capped == 0) return initialTrailing
            if (initialTrailing.size >= capped) {
                return initialTrailing.copyOfRange(capped, initialTrailing.size)
            }
            var remaining = capped - initialTrailing.size
            val prevTimeout = runCatching { socket?.soTimeout ?: 0 }.getOrDefault(0)
            return try {
                if (socket != null) socket.soTimeout = 1_200
                val scratch = ByteArray(4096)
                while (remaining > 0) {
                    val toRead = minOf(remaining, scratch.size)
                    val n = input.read(scratch, 0, toRead)
                    if (n <= 0) break
                    remaining -= n
                }
                ByteArray(0)
            } catch (_: Throwable) {
                ByteArray(0)
            } finally {
                if (socket != null) {
                    runCatching { socket.soTimeout = prevTimeout }
                }
            }
        }

        private fun stripInlineHtmlIfNoContentLength(trailing: ByteArray, statusCode: Int): ByteArray {
            if (trailing.isEmpty() || statusCode == 101 || statusCode == 200) return trailing
            val text = String(trailing, Charsets.ISO_8859_1)
            val lower = text.lowercase()
            if (lower.startsWith("<!doctype") || lower.startsWith("<html")) {
                val nextHttp = text.indexOf("HTTP/")
                val nextSsh = text.indexOf("SSH-")
                val endHtml = lower.indexOf("</html>")
                val cutIdx = listOfNotNull(
                    nextHttp.takeIf { it > 0 },
                    nextSsh.takeIf { it > 0 },
                    endHtml.takeIf { it >= 0 }?.plus(7),
                ).minOrNull()
                if (cutIdx != null && cutIdx <= trailing.size) {
                    return trailing.copyOfRange(cutIdx, trailing.size)
                }
            }
            return trailing
        }

        internal fun parseContentLength(headerText: String): Int {
            headerText.lineSequence().forEach { line ->
                val idx = line.indexOf(':')
                if (idx > 0 && line.substring(0, idx).trim().equals("Content-Length", ignoreCase = true)) {
                    return line.substring(idx + 1).trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
                }
            }
            return 0
        }

        internal fun consumeHttpHeaderFromBufferAndStream(initialBuf: ByteArray, input: InputStream): HttpHeaderRead {
            val collected = ByteArrayOutputStream()
            collected.write(initialBuf)
            val existing = collected.toByteArray()
            val existingEnd = findHeaderEnd(existing)
            if (existingEnd > 0) {
                return HttpHeaderRead(
                    headerText = String(existing, 0, existingEnd, Charsets.ISO_8859_1),
                    trailingBytes = existing.copyOfRange(existingEnd, existing.size),
                )
            }
            while (collected.size() < 32 * 1024) {
                val b = input.read()
                if (b < 0) break
                collected.write(b)
                val arr = collected.toByteArray()
                val end = findHeaderEnd(arr)
                if (end > 0) {
                    return HttpHeaderRead(
                        headerText = String(arr, 0, end, Charsets.ISO_8859_1),
                        trailingBytes = arr.copyOfRange(end, arr.size),
                    )
                }
            }
            val all = collected.toByteArray()
            return HttpHeaderRead(
                headerText = String(all, Charsets.ISO_8859_1),
                trailingBytes = ByteArray(0),
            )
        }

        internal fun findHeaderEnd(arr: ByteArray): Int {
            for (i in 1 until arr.size) {
                if (i >= 3 &&
                    arr[i - 3] == '\r'.code.toByte() &&
                    arr[i - 2] == '\n'.code.toByte() &&
                    arr[i - 1] == '\r'.code.toByte() &&
                    arr[i] == '\n'.code.toByte()
                ) {
                    return i + 1
                }
                if (arr[i - 1] == '\n'.code.toByte() && arr[i] == '\n'.code.toByte()) {
                    return i + 1
                }
            }
            return -1
        }

        internal fun readHttpHeaderBlock(
            input: InputStream,
            maxBytes: Int,
            requireHttpPrefix: Boolean = true,
            stopOnSshBanner: Boolean = false,
        ): HttpHeaderRead {
            val collected = ByteArrayOutputStream()
            var headerEndIndex = -1
            while (collected.size() < maxBytes) {
                val b = input.read()
                if (b < 0) break
                collected.write(b)
                val arr = collected.toByteArray()
                val len = arr.size
                if (stopOnSshBanner && len == 4 && String(arr, Charsets.ISO_8859_1) == "SSH-") {
                    break
                }
                // Fast-exit when reading an upstream response that isn't HTTP (e.g., SSH-2.0 banner or raw OpenVPN binary)
                if (!requireHttpPrefix && len >= 5) {
                    val head = String(arr, 0, minOf(len, 5), Charsets.ISO_8859_1)
                    if (!head.startsWith("HTTP/")) {
                        if (b == '\n'.code || len >= 64) {
                            break
                        }
                        // Drain whatever non-HTTP bytes are immediately buffered without blocking for 15s
                        if (input.available() == 0 && len >= 16) {
                            break
                        }
                    }
                }
                val end = findHeaderEnd(arr)
                if (end > 0) {
                    headerEndIndex = end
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

        internal fun maskHost(host: String): String {
            val len = host.trim().length.coerceIn(8, 18)
            return "*".repeat(len)
        }

        internal fun maskPort(port: Int): String = "****"

        internal fun startsWithHttpResponse(bytes: ByteArray): Boolean {
            if (bytes.size < 5) return false
            val prefix = String(bytes, 0, minOf(bytes.size, 8), Charsets.ISO_8859_1)
            return prefix.startsWith("HTTP/")
        }

        internal fun looksLikeUnexpectedPlainTextStream(bytes: ByteArray): Boolean {
            if (bytes.size < 2) return false
            val sampleLen = minOf(bytes.size, 32)
            val text = String(bytes, 0, sampleLen, Charsets.ISO_8859_1)
            return text.startsWith("HTTP/") ||
                text.startsWith("Invalid", ignoreCase = true) ||
                text.startsWith("Internal", ignoreCase = true) ||
                text.startsWith("<!DOCTYPE", ignoreCase = true) ||
                text.startsWith("<html", ignoreCase = true) ||
                text.startsWith("SSH-")
        }

        internal fun payloadStartsLikeHttpRequest(payload: String): Boolean {
            val clean = payload.trimStart()
            return clean.startsWith("GET ", ignoreCase = true) ||
                clean.startsWith("POST ", ignoreCase = true) ||
                clean.startsWith("CONNECT ", ignoreCase = true) ||
                clean.startsWith("HEAD ", ignoreCase = true) ||
                clean.startsWith("PUT ", ignoreCase = true) ||
                clean.startsWith("PATCH ", ignoreCase = true) ||
                clean.startsWith("OPTIONS ", ignoreCase = true) ||
                clean.startsWith("DELETE ", ignoreCase = true) ||
                clean.startsWith("ACL ", ignoreCase = true) ||
                clean.contains("HTTP/1.", ignoreCase = true) ||
                clean.contains("[method]", ignoreCase = true) ||
                clean.contains("[raw]", ignoreCase = true) ||
                clean.contains("[real_raw]", ignoreCase = true)
        }

        private fun isNumericIp(host: String): Boolean {
            val h = host.trim('[', ']')
            if (h.contains(':')) return true
            val parts = h.split('.')
            return parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
        }
    }
}
