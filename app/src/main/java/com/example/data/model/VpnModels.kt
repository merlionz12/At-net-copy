package com.example.data.model

enum class ProtocolType(
    val displayName: String,
    val badgeLabel: String,
    val defaultPort: Int,
) {
    OPENVPN("OpenVPN", "OpenVPN", 1194),
    SSH("SSH Tunnel", "SSH / SSL", 22),
    DNSTT("DNSTT SlowDNS", "DNSTT", 53),
    HYSTERIA2("UDP Hysteria 2", "UDP Hysteria", 443),
    V2RAY("V2Ray / Xray", "V2Ray / Xray", 443),
}

enum class SetupMode(val displayName: String) {
    DIRECT("Direct"),
    HTTP_PAYLOAD("HTTP Payload"),
    SSL_SNI("SSL / TLS SNI"),
    SSL_PAYLOAD("SSL + Payload"),
    DNSTT_UDP("DNSTT UDP"),
    DNSTT_DOH("DNSTT DoH"),
    HYSTERIA_OBFS("Hysteria 2 Obfs"),
    V2RAY_SNI_OVERRIDE("V2Ray SNI Override"),
}

data class ServerProfile(
    val id: String,
    val name: String,
    val countryCode: String,
    val isAutoSelect: Boolean = false,
    val isCustom: Boolean = false,
    val protocol: ProtocolType,
    // Common fields
    val host: String,
    val port: Int,
    val username: String = "",
    val password: String = "",
    // OpenVPN
    val ovpnRawContent: String = "",
    // DNSTT
    val dnsResolver: String = "8.8.8.8",
    val dohUrl: String = "",
    val nameserverDomain: String = "",
    val publicKey: String = "",
    // Hysteria 2
    val portHoppingRange: String = "",
    val obfsPassword: String = "",
    val upMbps: Int = 50,
    val downMbps: Int = 100,
    val allowInsecure: Boolean = true,
    // V2Ray / Xray
    val v2rayRawUri: String = "",
    val v2rayFullJson: String = "",
)

data class TweakProfile(
    val id: String,
    val name: String,
    val networkTag: String,
    val supportedProtocols: List<ProtocolType>,
    val isCustom: Boolean = false,
    val setupMode: SetupMode = SetupMode.DIRECT,
    val customPayload: String = "",
    val remoteProxyHost: String = "",
    val remoteProxyPort: Int = 8080,
    val sniHost: String = "",
    val wsPath: String = "/",
    val wsHost: String = "",
)
