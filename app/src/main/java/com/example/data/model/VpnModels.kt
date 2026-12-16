package com.example.data.model

enum class ProtocolType(
    val displayName: String,
    val badgeLabel: String,
    val defaultPort: Int,
) {
    OPENVPN("OpenVPN", "OVPN", 110),
    SSH("SSH Tunnel", "SSH", 22),
    DNSTT("DNSTT SlowDNS", "DNSTT", 53),
    HYSTERIA2("UDP Hysteria 2", "UDP Hysteria", 443),
    V2RAY("V2Ray / Xray", "V2ray", 443),
}

enum class SetupMode(val displayName: String) {
    DIRECT("Direct"),
    HTTP_PAYLOAD("Http/Ws Proxy"),
    SSL_SNI("SSL Direct"),
    SSL_PAYLOAD("SSL + Payload"),
    DNSTT_UDP("DNSTT UDP"),
    DNSTT_DOH("DNSTT DoH"),
    HYSTERIA_OBFS("UDP Hysteria"),
    V2RAY_SNI_OVERRIDE("V2ray"),
}

enum class ServerNeedType(val displayName: String) {
    NORMAL("Normal Server"),
    WS_SERVER("WS Server"),
    CLOUDFRONT("Cloudfront"),
    ALIBABA("Alibaba"),
    CF_WORKER("CF Worker"),
    GCP("GCP"),
    FASTLY("Fastly"),
    XHTTP("XHTTP"),
}

enum class TunnelType(val displayName: String, val setupMode: SetupMode) {
    HTTP_WS_PROXY("Http/Ws Proxy", SetupMode.HTTP_PAYLOAD),
    SSL_DIRECT("SSL Direct", SetupMode.SSL_SNI),
    SSL_PAYLOAD("SSL + Payload", SetupMode.SSL_PAYLOAD),
    SSL_PAYLOAD_WS("SSL + Payload + WS", SetupMode.SSL_PAYLOAD),
    UDP_HYSTERIA("UDP Hysteria", SetupMode.HYSTERIA_OBFS),
    V2RAY("V2ray", SetupMode.V2RAY_SNI_OVERRIDE),
    SLOW_DNS("Slow DNS", SetupMode.DNSTT_UDP),
}

enum class V2rayNetworkType(val displayName: String, val xrayNetwork: String) {
    WEBSOCKET("Websocket", "ws"),
    TCP("TCP", "tcp"),
    GRPC("gRPC", "grpc"),
    XHTTP("XHTTP", "xhttp"),
    KCP("KCP", "kcp"),
    HTTP_UPGRADE("HTTPUpgrade", "httpupgrade"),
}

data class ServerProfile(
    val id: String,
    val name: String,
    val countryCode: String,
    val isAutoSelect: Boolean = false,
    val isCustom: Boolean = false,
    val protocol: ProtocolType,
    val serverType: String = "WS Server",
    // Common fields
    val host: String,
    val port: Int,
    val tcpPort: Int = port,
    val udpPort: Int = 53,
    val sslPort: Int = 443,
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
    val tweakInfo: String = "",
    val tunnelType: String = "Http/Ws Proxy",
    val serverNeed: String = "Normal Server",
    val useDefaultProxy: Boolean = false,
    val targetProtocol: ProtocolType? = null,
    val supportedProtocols: List<ProtocolType>,
    val isCustom: Boolean = false,
    val setupMode: SetupMode = SetupMode.DIRECT,
    val customPayload: String = "",
    val remoteProxyHost: String = "",
    val remoteProxyPort: Int = 80,
    val sniHost: String = "",
    val wsPath: String = "/",
    val wsHost: String = "",
    // V2ray & Slow DNS tweak parameters
    val v2rayUseUri: Boolean = false,
    val v2rayUri: String = "",
    val v2rayNetwork: String = "Websocket",
    val v2rayTlsEnabled: Boolean = true,
    val v2rayAddress: String = "[host]",
    val v2rayPort: Int = 443,
    val bugDns: String = "",
)
