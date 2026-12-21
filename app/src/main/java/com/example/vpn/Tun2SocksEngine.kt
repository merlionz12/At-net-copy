package com.example.vpn

import android.content.Context
import android.os.Process
import com.example.data.model.ProtocolType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.typeblog.socks.System as SocksNativeSystem
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages badvpn libtun2socks.so (+ optional libpdnsd.so) native processes for Android VpnService.
 *
 * Routing matrix:
 * - SSH:   libtun2socks.so + libpdnsd.so (TCP DNS gateway via --dnsgw 10.245.240.101:8091)
 * - DNSTT: libtun2socks.so + libpdnsd.so (TCP DNS gateway via --dnsgw 10.245.240.101:8091)
 * - V2RAY: libtun2socks.so only (no libpdnsd.so; Xray-core handles DNS/routing)
 */
class Tun2SocksEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onLog: (LogLevel, String, LogStyle) -> Unit,
) {
    private val stopping = AtomicBoolean(false)
    private var pdnsdJob: Job? = null
    private var tun2SocksJob: Job? = null
    private var pdnsdProcess: java.lang.Process? = null
    private var tun2SocksProcess: java.lang.Process? = null

    @Volatile
    var isRunning: Boolean = false
        private set

    @Volatile
    var isPdnsdRunning: Boolean = false
        private set

    private val filesDir: File get() = context.filesDir
    private val pdnsdConfFile: File get() = File(filesDir, "pdnsd.conf")
    private val pdnsdCacheFile: File get() = File(filesDir, "pdnsd.cache")
    private val pdnsdPidFile: File get() = File(filesDir, "pdnsd.pid")
    private val tun2SocksPidFile: File get() = File(filesDir, "tun2socks.pid")

    suspend fun start(
        tunFd: Int,
        socksPort: Int,
        protocol: ProtocolType,
        primaryDns: String,
        secondaryDns: String,
    ): Boolean {
        stop()
        stopping.set(false)

        val tun2SocksBin = NativeBinaryLocator.findTun2SocksBinary(context) ?: run {
            onLog(LogLevel.WARN, "libtun2socks.so missing in nativeLibraryDir; falling back", LogStyle.WARNING)
            return false
        }
        if (!NativeBinaryLocator.isSystemBridgeReady(context)) {
            onLog(
                LogLevel.WARN,
                "libsystem.so sendfd bridge unavailable (${SocksNativeSystem.loadError ?: "missing"}); falling back",
                LogStyle.WARNING,
            )
            return false
        }

        val usePdnsd = requiresPdnsdForProtocol(protocol)
        var pdnsdActive = false
        if (usePdnsd) {
            val pdnsdBin = NativeBinaryLocator.findPdnsdBinary(context)
            if (pdnsdBin != null) {
                pdnsdActive = startPdnsd(pdnsdBin, primaryDns, secondaryDns)
            } else {
                onLog(LogLevel.WARN, "libpdnsd.so missing in nativeLibraryDir; starting tun2socks without pdnsd", LogStyle.WARNING)
            }
        }

        val cmd = buildTun2SocksCommand(
            binaryPath = tun2SocksBin.absolutePath,
            tunFd = tunFd,
            socksHost = "127.0.0.1",
            socksPort = socksPort,
            pidFilePath = tun2SocksPidFile.absolutePath,
            enablePdnsdGateway = pdnsdActive,
        )

        val startedProc = runCatching {
            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
            pb.environment()["LD_LIBRARY_PATH"] = context.applicationInfo.nativeLibraryDir
            pb.start()
        }.getOrElse { err ->
            onLog(LogLevel.ERROR, "libtun2socks.so launch error: ${err.message}", LogStyle.ERROR)
            stop()
            return false
        }
        tun2SocksProcess = startedProc
        tun2SocksJob = scope.launch(Dispatchers.IO) {
            AtNetVpnService.readProcessLinesSafely(
                input = startedProc.inputStream,
                isStopping = { stopping.get() },
            ) { line ->
                if (line.isNotBlank() && !stopping.get()) {
                    onLog(LogLevel.PROTOCOL, "tun2socks: $line", LogStyle.DEFAULT)
                }
            }
            runCatching { startedProc.waitFor() }
        }

        // Send TUN ParcelFileDescriptor over libtun2socks.so's abstract UNIX domain socket
        var fdSent = false
        for (attempt in 1..10) {
            if (stopping.get()) break
            val rc = runCatching { SocksNativeSystem.sendfd(tunFd) }.getOrDefault(-1)
            if (rc != -1) {
                fdSent = true
                break
            }
            delay((attempt * 120L).coerceAtMost(500L))
        }

        if (!fdSent) {
            onLog(LogLevel.WARN, "Failed sending TUN fd to libtun2socks.so; falling back", LogStyle.WARNING)
            stop()
            return false
        }

        isRunning = true
        isPdnsdRunning = pdnsdActive
        onLog(LogLevel.INFO, "tun2socks started", LogStyle.DEFAULT)
        if (pdnsdActive) {
            onLog(LogLevel.INFO, "pdnsd started", LogStyle.DEFAULT)
        }
        return true
    }

    private fun startPdnsd(
        pdnsdBin: File,
        primaryDns: String,
        secondaryDns: String,
    ): Boolean {
        return runCatching {
            val conf = buildPdnsdConfig(
                cacheDir = filesDir.absolutePath,
                pidFilePath = pdnsdPidFile.absolutePath,
                primaryDns = primaryDns,
                secondaryDns = secondaryDns,
            )
            pdnsdConfFile.writeText(conf)
            if (!pdnsdCacheFile.exists()) {
                pdnsdCacheFile.createNewFile()
            }
            val pb = ProcessBuilder(listOf(pdnsdBin.absolutePath, "-c", pdnsdConfFile.absolutePath))
                .redirectErrorStream(true)
            pb.environment()["LD_LIBRARY_PATH"] = context.applicationInfo.nativeLibraryDir
            val proc = pb.start()
            pdnsdProcess = proc
            pdnsdJob = scope.launch(Dispatchers.IO) {
                AtNetVpnService.readProcessLinesSafely(
                    input = proc.inputStream,
                    isStopping = { stopping.get() },
                ) { line ->
                    if (line.isNotBlank() && !stopping.get()) {
                        onLog(LogLevel.PROTOCOL, "pdnsd: $line", LogStyle.DEFAULT)
                    }
                }
                runCatching { proc.waitFor() }
            }
            true
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            onLog(LogLevel.WARN, "libpdnsd.so launch failed: ${err.message}", LogStyle.WARNING)
            false
        }
    }

    fun stop() {
        stopping.set(true)
        isRunning = false
        isPdnsdRunning = false

        tun2SocksJob?.cancel()
        tun2SocksJob = null
        pdnsdJob?.cancel()
        pdnsdJob = null

        tun2SocksProcess?.let { proc ->
            runCatching { proc.destroy() }
            runCatching { proc.inputStream.close() }
            runCatching { proc.errorStream.close() }
            runCatching { proc.outputStream.close() }
        }
        tun2SocksProcess = null

        pdnsdProcess?.let { proc ->
            runCatching { proc.destroy() }
            runCatching { proc.inputStream.close() }
            runCatching { proc.errorStream.close() }
            runCatching { proc.outputStream.close() }
        }
        pdnsdProcess = null

        killPidFileSafely(tun2SocksPidFile)
        killPidFileSafely(pdnsdPidFile)
    }

    private fun killPidFileSafely(pidFile: File) {
        if (!pidFile.exists()) return
        runCatching {
            val pid = pidFile.readText().trim().toIntOrNull()
            if (pid != null && pid > 0) {
                runCatching { Process.killProcess(pid) }
                runCatching { Runtime.getRuntime().exec(arrayOf("kill", pid.toString())).waitFor() }
            }
        }
        runCatching { pidFile.delete() }
    }

    companion object {
        const val TUN_IPV4 = "10.245.240.101"
        const val TUN_PEER_IPV4 = "10.245.240.102"
        const val TUN_NETMASK = "255.255.255.0"
        const val TUN_MTU = 1500
        const val PDNSD_LISTEN_PORT = 8091

        fun usesTun2SocksForProtocol(protocol: ProtocolType): Boolean =
            protocol == ProtocolType.SSH ||
                protocol == ProtocolType.DNSTT ||
                protocol == ProtocolType.V2RAY

        fun requiresPdnsdForProtocol(protocol: ProtocolType): Boolean =
            protocol == ProtocolType.SSH ||
                protocol == ProtocolType.DNSTT

        fun buildPdnsdConfig(
            cacheDir: String,
            pidFilePath: String,
            primaryDns: String,
            secondaryDns: String = "",
            listenPort: Int = PDNSD_LISTEN_PORT,
        ): String {
            val safePrimary = primaryDns.trim().ifBlank { "1.1.1.1" }
            val safeSecondary = secondaryDns.trim()
            val fallbackBlock = if (safeSecondary.isNotBlank() && safeSecondary != safePrimary) {
                """

server {
    label = "upstream_secondary";
    ip = $safeSecondary;
    port = 53;
    uptest = none;
}"""
            } else {
                ""
            }
            return """
global {
    perm_cache = 1024;
    cache_dir = "$cacheDir";
    server_port = $listenPort;
    server_ip = 0.0.0.0;
    query_method = tcp_only;
    min_ttl = 15m;
    max_ttl = 1w;
    timeout = 10;
    daemon = on;
    pid_file = "$pidFilePath";
}

server {
    label = "upstream";
    ip = $safePrimary;
    port = 53;
    uptest = none;
}$fallbackBlock

rr {
    name = localhost;
    reverse = on;
    a = 127.0.0.1;
    owner = localhost;
    soa = localhost,root.localhost,42,86400,900,86400,86400;
}
""".trimIndent() + "\n"
        }

        fun buildTun2SocksCommand(
            binaryPath: String,
            tunFd: Int,
            socksHost: String = "127.0.0.1",
            socksPort: Int,
            pidFilePath: String,
            enablePdnsdGateway: Boolean,
            dnsGatewayHost: String = TUN_IPV4,
            dnsGatewayPort: Int = PDNSD_LISTEN_PORT,
            udpgwAddr: String? = null,
        ): List<String> = buildList {
            add(binaryPath)
            add("--netif-ipaddr"); add(TUN_PEER_IPV4)
            add("--netif-netmask"); add(TUN_NETMASK)
            add("--socks-server-addr"); add("$socksHost:$socksPort")
            add("--tunfd"); add(tunFd.toString())
            add("--tunmtu"); add(TUN_MTU.toString())
            add("--loglevel"); add("3")
            add("--pid"); add(pidFilePath)
            if (enablePdnsdGateway) {
                add("--dnsgw"); add("$dnsGatewayHost:$dnsGatewayPort")
            }
            if (!udpgwAddr.isNullOrBlank()) {
                add("--udpgw-remote-server-addr"); add(udpgwAddr)
            }
        }
    }
}
