package com.example.vpn

import com.example.R
import com.example.data.model.ProtocolType

/**
 * Dedicated Android VpnService for OpenVPN tunnels.
 */
class OpenVpnService : AtNetVpnService() {
    override val enforcedProtocol: ProtocolType = ProtocolType.OPENVPN
    override val notificationTitleResId: Int = R.string.vpn_service_openvpn_label
    override val notificationChannelId: String = "atnet_vpn_openvpn"
    override val notificationId: Int = 1001
}
