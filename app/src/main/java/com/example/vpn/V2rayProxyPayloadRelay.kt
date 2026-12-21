package com.example.vpn

import android.net.VpnService
import com.example.data.converter.PayloadFormatter
import com.example.data.model.ServerProfile
import com.example.data.model.TweakProfile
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local loopback TCP relay for V2Ray + Proxy Payload mode.
 *
 * Xray-core connects to 127.0.0.1:<localPort> while keeping TLS SNI Bughost and
 * WS/XHTTP/HTTP Host headers set to the real targets. For each outbound connection,
 * this relay opens a VpnService-protected socket to the Remote Proxy (or Server IP
 * directly when Remote Proxy is blank), injects the formatted HTTP/WS payload,
 * processes the upstream HTTP response when applicable, and relays bytes bidirectionally.
 */
class V2rayProxyPayloadRelay(
    private val vpnService: VpnService,
    private val scope: CoroutineScope,
    private val onLog: (LogLevel, String, LogStyle) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val resolvedCache = ConcurrentHashMap<String, InetAddress>()

    val localPort: Int
        get() = serverSocket?.localPort ?: 0

    fun start(
        targetServerHost: String,
        targetServerPort: Int,
        tweak: TweakProfile,
        displayServer: ServerProfile,
    ): Int {
        stop()
        stopped.set(false)
        resolvedCache.clear()

        val (upstreamHost, upstreamPort) = if (tweak.remoteProxyHost.isNotBlank()) {
            OpenVpnTransportRelay.resolveCustomProxyEndpoint(
                rawProxy = tweak.remoteProxyHost,
                fallbackHost = targetServerHost,
                configuredPort = tweak.remoteProxyPort,
                defaultPort = targetServerPort,
            )
        } else {
            targetServerHost to targetServerPort
        }

        // Pre-resolve target/proxy before TUN opens and register resolved IPs for log masking
        scope.launch(Dispatchers.IO) {
            listOf(targetServerHost.trim(), upstreamHost.trim())
                .filter { it.isNotBlank() && !it.startsWith("[") }
                .distinct()
                .forEach { host ->
                    runCatching { InetAddress.getByName(host) }.getOrNull()?.let { addr ->
                        resolvedCache[host] = addr
                        addr.hostAddress?.takeIf { it.isNotBlank() }?.let { ip ->
                            VpnRuntimeState.addSensitiveTerms(listOf(ip))
                        }
                    }
                }
        }

        val localhost = InetAddress.getByName("127.0.0.1")
        val bound = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(localhost, 0), 32)
        }
        serverSocket = bound

        val effectivePayload = tweak.customPayload.ifBlank {
            "CONNECT [host_port] HTTP/1.1[crlf]Host: [sni][crlf]Connection: Keep-Alive[crlf][crlf]"
        }
        val usesRemoteProxy = tweak.remoteProxyHost.isNotBlank()
        val expectsHttpResponse = usesRemoteProxy ||
            OpenVpnTransportRelay.payloadStartsLikeHttpRequest(effectivePayload)

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !stopped.get() && !bound.isClosed) {
                val client = runCatching { bound.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) {
                    handleClient(
                        client = client,
                        targetHost = targetServerHost,
                        targetPort = targetServerPort,
                        upstreamHost = upstreamHost,
                        upstreamPort = upstreamPort,
                        effectivePayload = effectivePayload,
                        expectsHttpResponse = expectsHttpResponse,
                        displayServer = displayServer,
                        tweak = tweak,
                    )
                }
            }
        }

        return bound.localPort
    }

    private fun handleClient(
        client: Socket,
        targetHost: String,
        targetPort: Int,
        upstreamHost: String,
        upstreamPort: Int,
        effectivePayload: String,
        expectsHttpResponse: Boolean,
        displayServer: ServerProfile,
        tweak: TweakProfile,
    ) {
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            client.keepAlive = true
            val rawUpstream = openProtectedTcp(upstreamHost, upstreamPort)
            upstream = rawUpstream

            val effectiveServer = displayServer.copy(
                host = targetHost,
                port = targetPort,
                tcpPort = targetPort,
            )
            val segments = PayloadFormatter.formatPayloadActions(
                template = effectivePayload,
                server = effectiveServer,
                tweak = tweak,
                requestLine = "CONNECT $targetHost:$targetPort HTTP/1.1",
            )
            val upOut = rawUpstream.getOutputStream()
            segments.forEachIndexed { idx, seg ->
                upOut.write(seg.bytes)
                upOut.flush()
                if (seg.delayAfterMs > 0L) {
                    Thread.sleep(seg.delayAfterMs)
                } else if (idx < segments.lastIndex) {
                    Thread.sleep(40L)
                }
            }

            val clientOut = client.getOutputStream()
            if (expectsHttpResponse) {
                val handshake = OpenVpnTransportRelay.processUpstreamHttpHandshake(
                    socket = rawUpstream,
                    input = rawUpstream.getInputStream(),
                    splitSegmentsSent = segments.size,
                    autoReplaceHeader = tweak.autoReplaceHeader,
                    stopOnSshBanner = false,
                )
                handshake.statusLines.forEach { line ->
                    onLog(
                        LogLevel.PROTOCOL,
                        "<b>${OpenVpnTransportRelay.formatStatusLogLine(line)}</b>",
                        LogStyle.BOLD,
                    )
                }
                if (!handshake.accepted && handshake.sawHttpResponse) {
                    onLog(
                        LogLevel.ERROR,
                        "V2Ray proxy payload rejected (${handshake.statusLines.lastOrNull().orEmpty()})",
                        LogStyle.ERROR,
                    )
                    return
                }
                if (handshake.trailingBytes.isNotEmpty()) {
                    clientOut.write(handshake.trailingBytes)
                    clientOut.flush()
                }
            }

            rawUpstream.soTimeout = 0
            relayBidirectional(client, rawUpstream)
        } catch (t: Throwable) {
            if (!stopped.get()) {
                onLog(LogLevel.WARN, "V2Ray payload relay notice: ${t.message ?: t.javaClass.simpleName}", LogStyle.WARNING)
            }
        } finally {
            runCatching { upstream?.close() }
            runCatching { client.close() }
        }
    }

    private fun openProtectedTcp(host: String, port: Int): Socket {
        val clean = host.trim()
        val cached = resolvedCache[clean]
        val endpoint = if (cached != null) {
            InetSocketAddress(cached, port)
        } else {
            val resolved = runCatching { InetAddress.getByName(clean) }.getOrNull()
            if (resolved != null) {
                resolvedCache[clean] = resolved
                resolved.hostAddress?.takeIf { it.isNotBlank() }?.let { ip ->
                    VpnRuntimeState.addSensitiveTerms(listOf(ip))
                }
                InetSocketAddress(resolved, port)
            } else {
                InetSocketAddress(clean, port)
            }
        }

        val sock = Socket().apply {
            runCatching { bind(InetSocketAddress(0)) }
            tcpNoDelay = true
            soTimeout = 15_000
        }
        if (vpnService.protect(sock)) {
            sock.connect(endpoint, 12_000)
            return sock
        }

        runCatching { sock.close() }
        val v4Sock = Socket().apply {
            runCatching { bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), 0)) }
            tcpNoDelay = true
            soTimeout = 15_000
        }
        vpnService.protect(v4Sock)
        v4Sock.connect(endpoint, 12_000)
        return v4Sock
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
            val buf = ByteArray(16_384)
            while (!stopped.get()) {
                val n = inp.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                out.flush()
            }
        }
    }

    fun stop() {
        stopped.set(true)
        resolvedCache.clear()
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }
}
