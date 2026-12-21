package com.example.vpn

import com.example.R
import com.example.data.model.ProtocolType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Dedicated Android VpnService for UDP Hysteria 2 tunnels.
 * Incorporates the uploaded `SocksDNSService` status poller (1s uptime + byte persistence via `UdpConfigPrefs`).
 */
class UdpHysteriaVpnService : AtNetVpnService() {
    override val enforcedProtocol: ProtocolType = ProtocolType.HYSTERIA2
    override val notificationTitleResId: Int = R.string.vpn_service_hysteria_label
    override val notificationChannelId: String = "atnet_vpn_hysteria"
    override val notificationId: Int = 1004

    private val pollerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var statusPollerJob: Job? = null
    private lateinit var udpPrefs: UdpConfigPrefs

    override fun onCreate() {
        super.onCreate()
        udpPrefs = UdpConfigPrefs(applicationContext)
        connectTimeMs = System.currentTimeMillis()
        statusPollerJob = pollerScope.launch {
            while (isActive) {
                delay(1_000L)
                val t = VpnRuntimeState.telemetry.value
                if (t.status == ConnectionStatus.CONNECTED) {
                    if (connectTimeMs == 0L) connectTimeMs = System.currentTimeMillis()
                    udpPrefs.setBytesIn(t.bytesDown)
                    udpPrefs.setBytesOut(t.bytesUp)
                } else {
                    connectTimeMs = 0L
                }
            }
        }
    }

    override fun onDestroy() {
        connectTimeMs = 0L
        statusPollerJob?.cancel()
        statusPollerJob = null
        pollerScope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var connectTimeMs: Long = 0L

        fun getTime(): String {
            val started = connectTimeMs
            if (started == 0L) return "00:00:00"
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(0L)
            val seconds = (elapsed / 1000L) % 60L
            val minutes = (elapsed / (1000L * 60L)) % 60L
            val hours = (elapsed / (1000L * 60L * 60L)) % 24L
            return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        }
    }
}
