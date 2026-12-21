package com.example.vpn

import android.content.Context
import android.content.SharedPreferences

/**
 * SharedPreferences helper modeled after the uploaded `ConfigUtil.java` for UDP Hysteria state:
 * persists `UDPConf`, `isUDPSet`, resolved `SSH_HOST`, and `bytesin` / `bytesout` telemetry.
 */
class UdpConfigPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getUDPConfig(): String = prefs.getString(KEY_UDP_CONFIG, "") ?: ""

    fun setUDPConfig(config: String) {
        prefs.edit().putString(KEY_UDP_CONFIG, config).apply()
    }

    fun isUDP(): Boolean = prefs.getBoolean(KEY_IS_UDP, false)

    fun setUdp(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_IS_UDP, enabled).apply()
    }

    fun getSSHHost(): String = prefs.getString(KEY_SSH_HOST, "") ?: ""

    fun setSSHHost(host: String) {
        prefs.edit().putString(KEY_SSH_HOST, host).apply()
    }

    fun getBytesIn(): Long = prefs.getLong(KEY_BYTES_IN, 0L)

    fun setBytesIn(bytes: Long) {
        prefs.edit().putLong(KEY_BYTES_IN, bytes).apply()
    }

    fun getBytesOut(): Long = prefs.getLong(KEY_BYTES_OUT, 0L)

    fun setBytesOut(bytes: Long) {
        prefs.edit().putLong(KEY_BYTES_OUT, bytes).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val PREFS_NAME = "atnetvpn_udp_prefs"
        const val KEY_UDP_CONFIG = "UDPConf"
        const val KEY_IS_UDP = "isUDPSet"
        const val KEY_SSH_HOST = "SSH_HOST"
        const val KEY_BYTES_IN = "bytesin"
        const val KEY_BYTES_OUT = "bytesout"

        fun hide(str: String): String = "*".repeat(str.length)
    }
}
