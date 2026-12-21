package com.example.vpn

import com.example.R
import com.example.data.model.ProtocolType

/**
 * Dedicated Android VpnService for DNSTT (SlowDNS) tunnels.
 */
class DnsttVpnService : AtNetVpnService() {
    override val enforcedProtocol: ProtocolType = ProtocolType.DNSTT
    override val notificationTitleResId: Int = R.string.vpn_service_dnstt_label
    override val notificationChannelId: String = "atnet_vpn_dnstt"
    override val notificationId: Int = 1003
}
