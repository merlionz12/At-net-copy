package com.example.vpn

import com.example.R
import com.example.data.model.ProtocolType

/**
 * Dedicated Android VpnService for SSH tunnels.
 */
class SshVpnService : AtNetVpnService() {
    override val enforcedProtocol: ProtocolType = ProtocolType.SSH
    override val notificationTitleResId: Int = R.string.vpn_service_ssh_label
    override val notificationChannelId: String = "atnet_vpn_ssh"
    override val notificationId: Int = 1002
}
