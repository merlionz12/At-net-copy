package com.v2ray.ang.service

import java.io.File

/**
 * JNI host class expected by libhev-socks5-tunnel.so (RegisterNatives on com/v2ray/ang/service/TProxyService).
 */
object TProxyService {

    @Volatile
    var isLibraryLoaded: Boolean = false
        private set

    @Volatile
    var loadError: String? = null
        private set

    init {
        try {
            System.loadLibrary("hev-socks5-tunnel")
            isLibraryLoaded = true
        } catch (t: Throwable) {
            isLibraryLoaded = false
            loadError = t.message ?: t.javaClass.simpleName
        }
    }

    @JvmStatic
    external fun TProxyStartService(configPath: String, fd: Int): Boolean

    @JvmStatic
    external fun TProxyStopService(): Boolean

    @JvmStatic
    external fun TProxyGetStats(): LongArray

    @JvmStatic
    external fun TProxyIsRunning(): Boolean

    fun writeHevConfigYaml(
        targetFile: File,
        mtu: Int,
        tunnelIpv4: String,
        socksHost: String = "127.0.0.1",
        socksPort: Int = 10808,
        udpMode: String = "udp",
        enableMapDns: Boolean = false,
        mapDnsAddress: String = "198.18.0.2",
    ): File {
        val mapDnsBlock = if (enableMapDns) {
            """

            mapdns:
              address: $mapDnsAddress
              port: 53
              network: 198.18.0.0
              netmask: 255.254.0.0
              cache-size: 10000
            """.trimIndent()
        } else {
            ""
        }

        val yaml = """
            tunnel:
              name: tun0
              mtu: $mtu
              multi-queue: false
              ipv4: $tunnelIpv4

            socks5:
              port: $socksPort
              address: $socksHost
              udp: '$udpMode'

            misc:
              task-stack-size: 81920
              connect-timeout: 5000
              read-write-timeout: 60000
              log-file: stderr
              log-level: warn
        """.trimIndent() + if (mapDnsBlock.isNotEmpty()) "\n\n$mapDnsBlock\n" else "\n"

        targetFile.writeText(yaml)
        return targetFile
    }
}
