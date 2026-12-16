package com.example.vpn

import android.net.VpnService
import com.example.data.converter.PayloadFormatter
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile
import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Properties
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Pure-Kotlin SSH2 + HTTP/SSL Payload Injector engine powered by mwiede/jsch.
 * Exposes a local SOCKS5 proxy on 127.0.0.1:10808 backed by SSH direct-tcpip channels.
 */
class SshTunnelEngine(
    private val vpnService: VpnService,
    private val scope: CoroutineScope,
    private val onLog: (LogLevel, String) -> Unit,
) {
    private var session: Session? = null
    private var localSocksServer: ServerSocket? = null
    private var acceptJob: Job? = null

    fun start(
        server: ServerProfile,
        tweak: TweakProfile,
        localSocksPort: Int = 10808,
        overrideConnectTarget: Pair<String, Int>? = null,
    ) {
        stop()

        val jsch = JSch()
        val isSslMode = tweak.setupMode == SetupMode.SSL_SNI || tweak.setupMode == SetupMode.SSL_PAYLOAD
        val serverEffectivePort = when {
            isSslMode && server.sslPort > 0 -> server.sslPort
            server.tcpPort > 0 -> server.tcpPort
            else -> server.port
        }
        val isWsProxyTweak = tweak.setupMode == SetupMode.HTTP_PAYLOAD ||
            (tweak.tunnelType.contains("WS", ignoreCase = true) &&
                (tweak.useDefaultProxy || tweak.remoteProxyHost.isNotBlank()))

        val connectHost: String
        val connectPort: Int
        if (overrideConnectTarget != null) {
            connectHost = overrideConnectTarget.first
            connectPort = overrideConnectTarget.second
        } else {
            val usesProxy = isWsProxyTweak && (tweak.useDefaultProxy || tweak.remoteProxyHost.isNotBlank())
            connectHost = if (usesProxy && !tweak.useDefaultProxy && tweak.remoteProxyHost.isNotBlank()) {
                tweak.remoteProxyHost
            } else {
                server.host
            }
            connectPort = if (usesProxy && tweak.remoteProxyPort > 0) {
                tweak.remoteProxyPort
            } else {
                serverEffectivePort
            }
        }

        onLog(LogLevel.PROTOCOL, "SSH2 connecting to $connectHost:$connectPort (${tweak.tunnelType})")

        val sshSession = jsch.getSession(
            server.username.ifBlank { "root" },
            server.host.ifBlank { connectHost },
            serverEffectivePort,
        )
        sshSession.setPassword(server.password)
        sshSession.setConfig(
            Properties().apply {
                put("StrictHostKeyChecking", "no")
                put("PreferredAuthentications", "password,keyboard-interactive,publickey")
                put("ConnectTimeout", "12000")
            },
        )
        sshSession.setSocketFactory(object : SocketFactory {
            override fun createSocket(host: String, port: Int): Socket {
                return openProtectedTransportSocket(
                    targetHost = connectHost,
                    targetPort = connectPort,
                    server = server,
                    tweak = tweak,
                )
            }

            override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
            override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
        })

        sshSession.connect(15_000)
        session = sshSession
        onLog(LogLevel.INFO, "SSH2 authenticated as ${sshSession.userName}@${server.host.ifBlank { connectHost }}")

        startLocalSocksProxy(sshSession, localSocksPort)
    }

    private fun openProtectedTransportSocket(
        targetHost: String,
        targetPort: Int,
        server: ServerProfile,
        tweak: TweakProfile,
    ): Socket {
        val rawSocket = Socket()
        vpnService.protect(rawSocket)
        rawSocket.tcpNoDelay = true
        rawSocket.soTimeout = 15_000
        rawSocket.connect(InetSocketAddress(targetHost, targetPort), 12_000)

        val resolvedSni = tweak.sniHost
            .trim()
            .replace("[host]", server.host)
            .ifBlank { server.host }

        return when (tweak.setupMode) {
            SetupMode.DIRECT -> rawSocket

            SetupMode.HTTP_PAYLOAD -> {
                injectPayload(rawSocket, server, tweak)
                rawSocket
            }

            SetupMode.SSL_SNI -> {
                wrapWithSniTls(rawSocket, targetHost, targetPort, resolvedSni)
            }

            SetupMode.SSL_PAYLOAD -> {
                val sslSocket = wrapWithSniTls(
                    rawSocket,
                    targetHost,
                    targetPort,
                    resolvedSni,
                )
                injectPayload(sslSocket, server, tweak)
                sslSocket
            }

            else -> rawSocket
        }
    }

    private fun wrapWithSniTls(
        rawSocket: Socket,
        host: String,
        port: Int,
        sni: String,
    ): SSLSocket {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val sslSocket = factory.createSocket(rawSocket, host, port, true) as SSLSocket
        if (sni.isNotBlank()) {
            val params: SSLParameters = sslSocket.sslParameters
            params.serverNames = listOf(SNIHostName(sni))
            sslSocket.sslParameters = params
            onLog(LogLevel.PROTOCOL, "TLS SNI handshake using serverName=$sni")
        }
        sslSocket.startHandshake()
        return sslSocket
    }

    private fun injectPayload(socket: Socket, server: ServerProfile, tweak: TweakProfile) {
        val segments = PayloadFormatter.formatPayloadSegments(tweak.customPayload, server, tweak)
        val out = socket.getOutputStream()
        segments.forEachIndexed { index, bytes ->
            out.write(bytes)
            out.flush()
            if (index < segments.lastIndex) {
                Thread.sleep(60)
            }
        }
        val buf = ByteArray(2048)
        val read = socket.getInputStream().read(buf)
        if (read > 0) {
            val responseLine = String(buf, 0, read).lineSequence().firstOrNull().orEmpty()
            onLog(LogLevel.PROTOCOL, "Payload response: $responseLine")
        }
    }

    private fun startLocalSocksProxy(sshSession: Session, port: Int) {
        val serverSocket = ServerSocket(port, 64, InetAddress.getByName("127.0.0.1"))
        localSocksServer = serverSocket
        onLog(LogLevel.INFO, "Local SOCKS5 listener bound on 127.0.0.1:$port")

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !serverSocket.isClosed) {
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

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { localSocksServer?.close() }
        localSocksServer = null
        runCatching { session?.disconnect() }
        session = null
    }
}
