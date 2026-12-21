package com.example.vpn

import com.example.R
import com.example.data.model.ProtocolType

/**
 * Dedicated Android VpnService for V2Ray / Xray tunnels.
 */
class V2rayVpnService : AtNetVpnService() {
    override val enforcedProtocol: ProtocolType = ProtocolType.V2RAY
    override val notificationTitleResId: Int = R.string.vpn_service_v2ray_label
    override val notificationChannelId: String = "atnet_vpn_v2ray"
    override val notificationId: Int = 1005
}
