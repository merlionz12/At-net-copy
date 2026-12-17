package com.example.vpn

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class InterfaceIpInfo(
    val interfaceName: String,
    val ipAddress: String,
)

data class ReachabilityResult(
    val webOk: Boolean,
    val webDetail: String,
    val telegramOk: Boolean,
    val telegramDetail: String,
)

object IpHunterTool {

    fun scanLocalInterfaces(): List<InterfaceIpInfo> {
        val result = mutableListOf<InterfaceIpInfo>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ip.isNotBlank()) {
                            result += InterfaceIpInfo(nif.name, ip)
                        }
                    }
                }
            }
        }
        return result.sortedBy { it.interfaceName }
    }

    fun findLanHotspotIp(interfaces: List<InterfaceIpInfo> = scanLocalInterfaces()): String? {
        return interfaces.firstOrNull {
            it.interfaceName.startsWith("wlan") ||
                it.interfaceName.startsWith("ap") ||
                it.interfaceName.startsWith("swlan") ||
                it.interfaceName.startsWith("rndis") ||
                it.ipAddress.startsWith("192.168.")
        }?.ipAddress ?: interfaces.firstOrNull { !it.interfaceName.startsWith("tun") }?.ipAddress
    }

    fun detectNetworkTransportLabel(context: Context): String {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching "NETWORK"
            val active = cm.activeNetwork ?: return@runCatching "NETWORK"
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching "NETWORK"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "MOBILE DATA"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                else -> "NETWORK"
            }
        }.getOrDefault("NETWORK")
    }

    fun findMatchingPrefix(
        interfaces: List<InterfaceIpInfo>,
        publicIp: String?,
        prefixesCsv: String,
    ): String? {
        val prefixes = prefixesCsv.split(",", ";", " ")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (prefixes.isEmpty()) return null

        for (iface in interfaces) {
            if (prefixes.any { iface.ipAddress.startsWith(it) }) {
                return "${iface.ipAddress} (${iface.interfaceName})"
            }
        }
        if (!publicIp.isNullOrBlank() && prefixes.any { publicIp.startsWith(it) }) {
            return "$publicIp (Public IP)"
        }
        return null
    }

    suspend fun checkWebAndTelegramReachability(): ReachabilityResult = withContext(Dispatchers.IO) {
        val httpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()

        val (webOk, webDetail) = runCatching {
            val start = System.currentTimeMillis()
            val req = Request.Builder().url("https://api.ipify.org?format=json").build()
            httpClient.newCall(req).execute().use { resp ->
                val ms = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    true to "HTTPS OK (${ms}ms)"
                } else {
                    false to "HTTP ${resp.code}"
                }
            }
        }.getOrElse { false to (it.message ?: "Unreachable") }

        // Telegram DC2 endpoint (149.154.167.50:443)
        val (tgOk, tgDetail) = runCatching {
            val start = System.currentTimeMillis()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("149.154.167.50", 443), 4500)
            }
            val ms = System.currentTimeMillis() - start
            true to "Telegram DC2 TCP:443 OK (${ms}ms)"
        }.getOrElse { false to (it.message ?: "DC2 Unreachable") }

        ReachabilityResult(
            webOk = webOk,
            webDetail = webDetail,
            telegramOk = tgOk,
            telegramDetail = tgDetail,
        )
    }
}

object HwidHelper {
    @SuppressLint("HardwareIds")
    fun getDeviceHwid(context: Context): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        }.getOrDefault("")
        val seed = "$androidId|${Build.MANUFACTURER}|${Build.MODEL}|${Build.BOARD}|${Build.SUPPORTED_ABIS.joinToString(",")}"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
        val hex = digest.joinToString("") { "%02X".format(it) }.take(16)
        return "ATNET-${hex.substring(0, 4)}-${hex.substring(4, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}"
    }
}
