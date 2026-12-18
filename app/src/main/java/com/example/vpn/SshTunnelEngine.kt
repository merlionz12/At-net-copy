package com.example.vpn

import android.net.VpnService
import com.example.data.converter.PayloadFormatter
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile
import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.ProxyHTTP
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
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
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Properties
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
 * Pure-Kotlin SSH2 + TRP Tunnel InjectorService loopback engine powered by mwiede/jsch:
 * - Binds a local HTTP injector proxy (preferred 127.0.0.1:8989, fallback ephemeral)
 * - Connects JSch through `ProxyHTTP("127.0.0.1", injectorPort)`
 * - Supports DIRECT, HTTP_PAYLOAD (with Auto Replace Header), SSL_SNI, SSL_PAYLOAD, and DNSTT-SSH
 * - Exposes a local SOCKS5 dynamic port forwarder (`127.0.0.1:localSocksPort`) over `direct-tcpip`
 */
class SshTunnelEngine(
    private val vpnService: VpnService,
    private val scope: CoroutineScope,
    private val onLog: (LogLevel, String, LogStyle) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    private var hasStarted = false
    private var session: Session? = null
    private var localSocksServer: ServerSocket? = null
    private var injectorServer: ServerSocket? = null
    private var acceptJob: Job? = null
    private var injectorJob: Job? = null

    fun isSessionConnected(): Boolean = !stopped.get() && (session?.isConnected == true)

    fun start(
        server: ServerProfile,
        tweak: TweakProfile,
        localSocksPort: Int = 10808,
        overrideConnectTarget: Pair<String, Int>? = null,
        wakeLockAcquired: Boolean = false,
    ) {
        stop(emitStopLogs = false)
        stopped.set(false)
        hasStarted = true

        val isSslMode = tweak.setupMode == SetupMode.SSL_SNI || tweak.setupMode == SetupMode.SSL_PAYLOAD
        val serverEffectivePort = when {
            isSslMode && server.sslPort > 0 -> server.sslPort
            server.tcpPort > 0 -> server.tcpPort
            else -> server.port
        }
        val usesProxyTarget = overrideConnectTarget == null && (
            tweak.setupMode == SetupMode.HTTP_PAYLOAD ||
                tweak.setupMode == SetupMode.SSL_PAYLOAD ||
                (tweak.tunnelType.contains("WS", ignoreCase = true) &&
                    (tweak.useDefaultProxy || tweak.remoteProxyHost.isNotBlank()))
            )

        val connectHost: String
        val connectPort: Int
        if (overrideConnectTarget != null) {
            connectHost = overrideConnectTarget.first
            connectPort = overrideConnectTarget.second
        } else if (usesProxyTarget && !tweak.useDefaultProxy && tweak.remoteProxyHost.isNotBlank()) {
            val resolvedProxy = OpenVpnTransportRelay.resolveCustomProxyEndpoint(
                rawProxy = tweak.remoteProxyHost,
                fallbackHost = server.host.trim(),
                configuredPort = tweak.remoteProxyPort,
                defaultPort = serverEffectivePort,
            )
            connectHost = resolvedProxy.first
            connectPort = resolvedProxy.second
        } else {
            connectHost = server.host.trim()
            connectPort = if (usesProxyTarget && tweak.remoteProxyPort > 0) {
                tweak.remoteProxyPort
            } else {
                serverEffectivePort
            }
        }

        // 1. Start TRP Tunnel Injector Service loopback proxy on 127.0.0.1:8989
        val injectorPort = startLocalInjectorListener(
            server = server,
            tweak = tweak,
            connectHost = connectHost,
            connectPort = connectPort,
            usesProxyTarget = usesProxyTarget,
            wakeLockAcquired = wakeLockAcquired,
        )

        val sshUser = server.username.ifBlank { "root" }
        val sshHost = server.host.ifBlank { connectHost }

        val resolvedIps = listOf(connectHost, sshHost)
            .filter { it.isNotBlank() && it != "127.0.0.1" }
            .distinct()
            .mapNotNull { host -> runCatching { InetAddress.getByName(host).hostAddress }.getOrNull() }
        if (resolvedIps.isNotEmpty()) {
            VpnRuntimeState.addSensitiveTerms(resolvedIps)
        }

        val jsch = JSch()
        jsch.hostKeyRepository = object : HostKeyRepository {
            override fun check(host: String, key: ByteArray): Int {
                val md5Digest = MessageDigest.getInstance("MD5").digest(key)
                val fingerprint = md5Digest.joinToString(":") { b -> "%02x".format(b) }
                onLog(LogLevel.PROTOCOL, "Hostkey fingerprint:\n$fingerprint", LogStyle.DEFAULT)
                onLog(LogLevel.PROTOCOL, "Password auth available", LogStyle.DEFAULT)
                onLog(LogLevel.INFO, "Authenticate with password", LogStyle.DEFAULT)
                onLog(LogLevel.INFO, "Username: ${maskSecret(sshUser)}", LogStyle.DEFAULT)
                onLog(LogLevel.INFO, "Password: ${maskSecret(server.password)}", LogStyle.DEFAULT)
                return HostKeyRepository.OK
            }

            override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
            override fun remove(host: String?, type: String?) = Unit
            override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
            override fun getKnownHostsRepositoryID(): String = "atnet-memory-hosts"
            override fun getHostKey(): Array<HostKey> = emptyArray()
            override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
        }

        val sshSession = jsch.getSession(sshUser, sshHost, serverEffectivePort)
        sshSession.setProxy(ProxyHTTP("127.0.0.1", injectorPort))
        sshSession.setPassword(server.password)
        sshSession.userInfo = object : UserInfo, UIKeyboardInteractive {
            override fun getPassphrase(): String? = null
            override fun getPassword(): String = server.password
            override fun promptPassword(message: String?): Boolean = true
            override fun promptPassphrase(message: String?): Boolean = false
            override fun promptYesNo(message: String?): Boolean = true
            override fun showMessage(message: String?) = Unit
            override fun promptKeyboardInteractive(
                destination: String?,
                name: String?,
                instruction: String?,
                prompt: Array<out String>?,
                echo: BooleanArray?,
            ): Array<String> = Array(prompt?.size ?: 0) { server.password }
        }
        sshSession.setSocketFactory(object : SocketFactory {
            override fun createSocket(host: String, port: Int): Socket {
                return Socket().apply {
                    tcpNoDelay = true
                    keepAlive = true
                    connect(InetSocketAddress(host, port), 12_000)
                }
            }

            override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
            override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
        })
        sshSession.setServerAliveInterval(15_000)
        sshSession.setServerAliveCountMax(3)
        sshSession.setConfig(
            Properties().apply {
                put("StrictHostKeyChecking", "no")
                put("PreferredAuthentications", "password,keyboard-interactive,publickey")
                put("compression.s2c", "zlib@openssh.com,zlib,none")
                put("compression.c2s", "zlib@openssh.com,zlib,none")
                put("compression_level", "6")
                put("ConnectTimeout", "12000")
            },
        )

        sshSession.connect(15_000)
        session = sshSession

        startLocalSocksProxy(sshSession, localSocksPort)
        onLog(LogLevel.INFO, "Forward Successful", LogStyle.DEFAULT)
        onLog(LogLevel.INFO, "Connected", LogStyle.DEFAULT)
    }

    private fun startLocalInjectorListener(
        server: ServerProfile,
        tweak: TweakProfile,
        connectHost: String,
        connectPort: Int,
        usesProxyTarget: Boolean,
        wakeLockAcquired: Boolean,
    ): Int {
        val localhost = InetAddress.getByName("127.0.0.1")
        val bound = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(localhost, PREFERRED_INJECTOR_PORT), 16)
            }
        }.getOrElse {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(localhost, 0), 16)
            }
        }
        injectorServer = bound
        val boundPort = bound.localPort

        onLog(LogLevel.PROTOCOL, "<b>Injector Service Start</b>", LogStyle.DEFAULT)
        onLog(LogLevel.PROTOCOL, "Listening to localport $boundPort", LogStyle.DEFAULT)
        onLog(LogLevel.PROTOCOL, "Listening for incoming connection", LogStyle.DEFAULT)
        if (wakeLockAcquired) {
            onLog(LogLevel.INFO, "Wakelock aquired", LogStyle.DEFAULT)
        }
        onLog(LogLevel.PROTOCOL, "Start SSH Tunnel", LogStyle.DEFAULT)
        onLog(LogLevel.PROTOCOL, "SSH Compression Enabled", LogStyle.DEFAULT)

        injectorJob = scope.launch(Dispatchers.IO) {
            while (isActive && !stopped.get() && !bound.isClosed) {
                val client = runCatching { bound.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) {
                    handleInjectorClient(
                        client = client,
                        server = server,
                        tweak = tweak,
                        connectHost = connectHost,
                        connectPort = connectPort,
                        usesProxyTarget = usesProxyTarget,
                    )
                }
            }
        }
        return boundPort
    }

    private fun handleInjectorClient(
        client: Socket,
        server: ServerProfile,
        tweak: TweakProfile,
        connectHost: String,
        connectPort: Int,
        usesProxyTarget: Boolean,
    ) {
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            client.keepAlive = true
            client.soTimeout = 0

            val clientIn = client.getInputStream()
            val clientOut = client.getOutputStream()

            val connectReq = readHttpHeaderBlock(clientIn, maxBytes = 16 * 1024)
            val requestLine = connectReq.headerText.lineSequence().firstOrNull().orEmpty().trim()
            val parsedTarget = OpenVpnTransportRelay.parseConnectTarget(connectReq.headerText)
            val targetHost = parsedTarget?.first?.takeIf { it.isNotBlank() } ?: server.host
            val targetPort = parsedTarget?.second ?: server.port

            val effectiveServer = server.copy(
                host = targetHost.ifBlank { server.host },
                port = targetPort,
                tcpPort = targetPort,
            )

            onLog(LogLevel.PROTOCOL, "Selected Server: ${server.name}", LogStyle.DEFAULT)
            onLog(LogLevel.PROTOCOL, "Tunnel Type > ${resolveSshTunnelType(tweak, usesProxyTarget)}", LogStyle.DEFAULT)
            val customLabel = if (tweak.isCustom && tweak.customPayload.isNotBlank()) {
                "Custom Payload Enabled"
            } else {
                "Custom Payload Disabled"
            }
            onLog(LogLevel.PROTOCOL, customLabel, LogStyle.DEFAULT)

            if (usesProxyTarget || tweak.setupMode == SetupMode.HTTP_PAYLOAD || tweak.setupMode == SetupMode.SSL_PAYLOAD) {
                onLog(
                    LogLevel.PROTOCOL,
                    "[Proxy Server]: Connecting to ${maskHost(connectHost)}:${maskPort(connectPort)}",
                    LogStyle.DEFAULT,
                )
            }

            val rawSocket = Socket().apply {
                runCatching { bind(InetSocketAddress(0)) }
                tcpNoDelay = true
                soTimeout = 15_000
            }
            var isProtected = vpnService.protect(rawSocket)
            if (!isProtected) {
                runCatching { rawSocket.close() }
                val fallbackSocket = Socket().apply {
                    runCatching { bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), 0)) }
                    tcpNoDelay = true
                    soTimeout = 15_000
                }
                isProtected = vpnService.protect(fallbackSocket)
                fallbackSocket.connect(InetSocketAddress(connectHost, connectPort), 12_000)
                if (!isProtected) {
                    isProtected = vpnService.protect(fallbackSocket)
                }
                val resolvedSni = PayloadFormatter.resolveSniRotation(tweak.sniHost, effectiveServer.host)
                val activeUpstream: Socket = when (tweak.setupMode) {
                    SetupMode.SSL_SNI,
                    SetupMode.SSL_PAYLOAD,
                    -> wrapWithSniTls(fallbackSocket, connectHost, connectPort, resolvedSni, tweak.tlsVersion, server.allowInsecure)
                    else -> fallbackSocket
                }
                upstream = activeUpstream
            } else {
                rawSocket.connect(InetSocketAddress(connectHost, connectPort), 12_000)
                val resolvedSni = PayloadFormatter.resolveSniRotation(tweak.sniHost, effectiveServer.host)
                val activeUpstream: Socket = when (tweak.setupMode) {
                    SetupMode.SSL_SNI,
                    SetupMode.SSL_PAYLOAD,
                    -> wrapWithSniTls(rawSocket, connectHost, connectPort, resolvedSni, tweak.tlsVersion, server.allowInsecure)
                    else -> rawSocket
                }
                upstream = activeUpstream
            }
            val activeUpstream = upstream

            val hasPayloadToInject = tweak.setupMode == SetupMode.HTTP_PAYLOAD ||
                tweak.setupMode == SetupMode.SSL_PAYLOAD ||
                (tweak.setupMode != SetupMode.DIRECT && tweak.setupMode != SetupMode.SSL_SNI && tweak.customPayload.isNotBlank())

            if (hasPayloadToInject) {
                if (tweak.customPayload.isNotBlank()) {
                    onLog(LogLevel.PROTOCOL, "Payload: ${maskPayload(tweak.customPayload)}", LogStyle.DEFAULT)
                }
                onLog(LogLevel.PROTOCOL, "Injecting", LogStyle.DEFAULT)
                onLog(LogLevel.PROTOCOL, "Auto Replace Enabled", LogStyle.DEFAULT)

                val segments = PayloadFormatter.formatPayloadActions(
                    template = tweak.customPayload,
                    server = effectiveServer,
                    tweak = tweak,
                    requestLine = requestLine,
                    fullRequest = connectReq.headerText,
                )
                val upOut = activeUpstream.getOutputStream()
                segments.forEachIndexed { index, seg ->
                    upOut.write(seg.bytes)
                    upOut.flush()
                    if (seg.delayAfterMs > 0L) {
                        Thread.sleep(seg.delayAfterMs)
                    } else if (index < segments.lastIndex) {
                        Thread.sleep(40L)
                    }
                }

                val response = readUpstreamHttpOrSshBanner(activeUpstream.getInputStream())
                if (response.isHttpHeader) {
                    val statusLine = response.headerText.lineSequence().firstOrNull().orEmpty().trim()
                    if (statusLine.isNotBlank()) {
                        onLog(LogLevel.PROTOCOL, "<b>${formatSshStatusLine(statusLine)}</b>", LogStyle.BOLD)
                    }
                    val statusCode = OpenVpnTransportRelay.parseHttpStatusCode(statusLine)
                    if (statusCode != 200) {
                        onLog(LogLevel.PROTOCOL, "Proxy: Auto Replace Header", LogStyle.DEFAULT)
                    } else {
                        onLog(
                            LogLevel.PROTOCOL,
                            "Successful - The action requested by the client was successful.",
                            LogStyle.DEFAULT,
                        )
                    }
                }
                if (isProtected) {
                    onLog(LogLevel.PROTOCOL, "Socket Protected!", LogStyle.DEFAULT)
                }
                send200Established(clientOut)
                if (response.trailingBytes.isNotEmpty()) {
                    clientOut.write(response.trailingBytes)
                    clientOut.flush()
                }
            } else {
                if (isProtected) {
                    onLog(LogLevel.PROTOCOL, "Socket Protected!", LogStyle.DEFAULT)
                }
                send200Established(clientOut)
            }

            if (connectReq.trailingBytes.isNotEmpty()) {
                activeUpstream.getOutputStream().write(connectReq.trailingBytes)
                activeUpstream.getOutputStream().flush()
            }

            activeUpstream.soTimeout = 0
            runCatching { activeUpstream.keepAlive = true }
            relayBidirectional(client, activeUpstream)
        } catch (t: Throwable) {
            if (!stopped.get()) {
                onLog(LogLevel.WARN, "Injector notice: ${t.message ?: t.javaClass.simpleName}", LogStyle.WARNING)
            }
        } finally {
            runCatching { upstream?.close() }
            runCatching { client.close() }
        }
    }

    private fun wrapWithSniTls(
        rawSocket: Socket,
        host: String,
        port: Int,
        sni: String,
        tlsVersion: String,
        allowInsecure: Boolean,
    ): SSLSocket {
        val defaultFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(null as KeyStore?)
        }
        val factory: SSLSocketFactory = if (!allowInsecure) {
            SSLContext.getInstance("TLS").apply {
                init(null, defaultFactory.trustManagers, SecureRandom())
            }.socketFactory
        } else {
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
                            chain[0].checkValidity()
                        }
                    }

                    override fun getAcceptedIssuers(): Array<X509Certificate> =
                        platformTrustManager?.acceptedIssuers ?: emptyArray()
                },
            )
            SSLContext.getInstance("TLS").apply {
                init(null, sniFrontTrustManager, SecureRandom())
            }.socketFactory
        }

        val sslSocket = factory.createSocket(rawSocket, host, port, true) as SSLSocket
        if (sni.isNotBlank()) {
            onLog(LogLevel.PROTOCOL, "<b>Using Custom (SNI) Host:</b> ${maskHost(sni)}", LogStyle.DEFAULT)
            if (!isNumericIp(sni)) {
                val params: SSLParameters = sslSocket.sslParameters
                params.serverNames = listOf(SNIHostName(sni))
                sslSocket.sslParameters = params
            }
        }
        sslSocket.enabledProtocols = OpenVpnTransportRelay.resolveEnabledTlsProtocols(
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

    private fun send200Established(out: OutputStream) {
        out.write("HTTP/1.0 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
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

    private fun startLocalSocksProxy(sshSession: Session, port: Int) {
        val serverSocket = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress("127.0.0.1", port), 64)
        }
        localSocksServer = serverSocket

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !stopped.get() && !serverSocket.isClosed) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) {
                    handleSocks5Client(client, sshSession)
                }
            }
        }
    }

    private fun handleSocks5Client(client: Socket, sshSession: Session) {
        try {
            client.use { sock ->
                val inp = sock.getInputStream()
                val out = sock.getOutputStream()

                val ver = inp.read()
                if (ver != 0x05) return
                val nMethods = inp.read()
                if (nMethods <= 0) return
                inp.readNBytesCompat(nMethods)
                out.write(byteArrayOf(0x05, 0x00))
                out.flush()

                val reqVer = inp.read()
                val cmd = inp.read()
                inp.read() // reserved
                val atyp = inp.read()
                if (reqVer != 0x05 || cmd != 0x01) {
                    out.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                    return
                }

                val destHost = when (atyp) {
                    0x01 -> {
                        val addr = inp.readNBytesCompat(4)
                        InetAddress.getByAddress(addr).hostAddress ?: return
                    }
                    0x03 -> {
                        val len = inp.read()
                        String(inp.readNBytesCompat(len))
                    }
                    0x04 -> {
                        val addr = inp.readNBytesCompat(16)
                        InetAddress.getByAddress(addr).hostAddress ?: return
                    }
                    else -> return
                }
                val portBytes = inp.readNBytesCompat(2)
                val destPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

                val channel = sshSession.openChannel("direct-tcpip") as ChannelDirectTCPIP
                channel.setHost(destHost)
                channel.setPort(destPort)
                val channelIn = channel.inputStream
                val channelOut = channel.outputStream
                channel.connect(10_000)

                out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                out.flush()

                val t1 = Thread {
                    runCatching {
                        val buf = ByteArray(8192)
                        while (true) {
                            val r = inp.read(buf)
                            if (r <= 0) break
                            channelOut.write(buf, 0, r)
                            channelOut.flush()
                        }
                    }
                    runCatching { channel.disconnect() }
                }
                t1.start()

                val buf = ByteArray(8192)
                while (true) {
                    val r = channelIn.read(buf)
                    if (r <= 0) break
                    out.write(buf, 0, r)
                    out.flush()
                }
                t1.join(500)
                channel.disconnect()
            }
        } catch (_: Exception) {
            // Connection closed cleanly
        }
    }

    private fun InputStream.readNBytesCompat(count: Int): ByteArray {
        val result = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = read(result, offset, count - offset)
            if (read < 0) break
            offset += read
        }
        return result
    }

    fun stop(emitStopLogs: Boolean = true) {
        val wasActive = hasStarted
        hasStarted = false
        stopped.set(true)
        if (wasActive && emitStopLogs) {
            onLog(LogLevel.PROTOCOL, "<b>InjectorService Stopped</b>", LogStyle.DEFAULT)
            onLog(LogLevel.INFO, "SSH Stopped", LogStyle.DEFAULT)
        }
        acceptJob?.cancel()
        acceptJob = null
        injectorJob?.cancel()
        injectorJob = null
        runCatching { localSocksServer?.close() }
        localSocksServer = null
        runCatching { injectorServer?.close() }
        injectorServer = null
        runCatching { session?.disconnect() }
        session = null
    }

    private data class HttpHeaderRead(
        val headerText: String,
        val trailingBytes: ByteArray,
        val isHttpHeader: Boolean = true,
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

    private fun readUpstreamHttpOrSshBanner(input: InputStream): HttpHeaderRead {
        val collected = ByteArrayOutputStream()
        var headerEndIndex = -1
        while (collected.size() < 16 * 1024) {
            val b = input.read()
            if (b < 0) break
            collected.write(b)
            val arr = collected.toByteArray()
            val len = arr.size
            if (len == 4 && String(arr, Charsets.ISO_8859_1) == "SSH-") {
                return HttpHeaderRead(
                    headerText = "",
                    trailingBytes = arr,
                    isHttpHeader = false,
                )
            }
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
                isHttpHeader = true,
            )
        } else {
            HttpHeaderRead(
                headerText = String(all, Charsets.ISO_8859_1),
                trailingBytes = ByteArray(0),
                isHttpHeader = true,
            )
        }
    }

    companion object {
        const val PREFERRED_INJECTOR_PORT = 8989

        internal fun maskHost(host: String): String {
            val len = host.trim().length.coerceIn(8, 18)
            return "*".repeat(len)
        }

        internal fun maskPort(port: Int): String = "****"

        internal fun maskPayload(payload: String): String {
            val len = payload.trim().length.coerceIn(24, 96)
            return "*".repeat(len)
        }

        internal fun maskSecret(secret: String): String {
            val len = secret.length.coerceIn(4, 12)
            return "*".repeat(len)
        }

        internal fun formatSshStatusLine(statusLine: String): String {
            val clean = statusLine.trim()
            return if (clean.startsWith("Status:", ignoreCase = true)) clean else "Status: $clean"
        }

        internal fun resolveSshTunnelType(tweak: TweakProfile, usesProxy: Boolean): String {
            return when (tweak.setupMode) {
                SetupMode.HTTP_PAYLOAD -> if (usesProxy) "HTTP PROXY > PAYLOAD" else "DIRECT > PAYLOAD"
                SetupMode.SSL_SNI -> "SSL DIRECT"
                SetupMode.SSL_PAYLOAD -> "SSL + PAYLOAD"
                SetupMode.DNSTT_UDP, SetupMode.DNSTT_DOH -> "SlowDNS > SSH"
                SetupMode.DIRECT -> "SSH DIRECT"
                else -> tweak.tunnelType.ifBlank { tweak.setupMode.displayName }
            }
        }

        private fun isNumericIp(host: String): Boolean {
            val h = host.trim('[', ']')
            if (h.contains(':')) return true
            val parts = h.split('.')
            return parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
        }
    }
}
