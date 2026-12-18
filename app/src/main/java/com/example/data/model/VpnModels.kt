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

enum class TlsVersionOption(
    val displayName: String,
    val javaProtocol: String,
    val xrayVersion: String,
) {
    TLS_V1("TLSv1", "TLSv1", "1.0"),
    TLS_V1_1("TLSv1.1", "TLSv1.1", "1.1"),
    TLS_V1_2("TLSv1.2", "TLSv1.2", "1.2"),
    TLS_V1_3("TLSv1.3", "TLSv1.3", "1.3"),
    ;

    companion object {
        fun fromString(value: String?): TlsVersionOption {
            val clean = value?.trim().orEmpty()
            return entries.firstOrNull {
                it.displayName.equals(clean, ignoreCase = true) ||
                    it.javaProtocol.equals(clean, ignoreCase = true) ||
                    it.xrayVersion.equals(clean, ignoreCase = true)
            } ?: TLS_V1_2
        }
    }
}

enum class V2rayProtocolOption(val displayName: String, val protocolKey: String) {
    VLESS("VLESS", "vless"),
    VMESS("VMess", "vmess"),
    TROJAN("Trojan", "trojan"),
    ;

    companion object {
        fun fromString(value: String?): V2rayProtocolOption {
            val clean = value?.trim().orEmpty()
            return entries.firstOrNull {
                it.displayName.equals(clean, ignoreCase = true) ||
                    it.protocolKey.equals(clean, ignoreCase = true)
            } ?: VLESS
        }
    }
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
    // Hysteria 2 / UDP Hysteria
    val portHoppingRange: String = "",
    val hopIntervalSeconds: Int = 30,
    val obfsPassword: String = "",
    val upMbps: Int = 50,
    val downMbps: Int = 100,
    val allowInsecure: Boolean = true,
    val fastOpen: Boolean = false,
    val disableMtuDiscovery: Boolean = false,
    val udpConfigJson: String = "",
    // V2Ray / Xray
    val v2rayRawUri: String = "",
    val v2rayFullJson: String = "",
) {
    fun parseHostCandidates(): List<Pair<String, Int?>> {
        val raw = host.trim()
        if (raw.isBlank()) return emptyList()
        return raw.split('~')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { token ->
                when {
                    token.startsWith("[") -> {
                        val close = token.indexOf(']')
                        if (close > 0) {
                            val h = token.substring(1, close).trim()
                            val rest = token.substring(close + 1).trim()
                            val p = if (rest.startsWith(":")) rest.substring(1).toIntOrNull() else null
                            h to p
                        } else {
                            token to null
                        }
                    }
                    token.count { it == ':' } == 1 -> {
                        val h = token.substringBefore(':').trim()
                        val p = token.substringAfter(':').trim().toIntOrNull()
                        if (p != null && p in 1..65535 && h.isNotBlank()) h to p else token to null
                    }
                    else -> token to null
                }
            }
            .filter { it.first.isNotBlank() }
    }

    fun hasMultipleHosts(): Boolean = parseHostCandidates().size > 1

    fun withSelectedHostCandidate(index: Int): ServerProfile {
        val candidates = parseHostCandidates()
        if (candidates.isEmpty()) return this
        val safeIndex = ((index % candidates.size) + candidates.size) % candidates.size
        val (chosenHost, chosenPort) = candidates[safeIndex]
        return copy(
            host = chosenHost,
            port = chosenPort ?: port,
            tcpPort = chosenPort ?: tcpPort,
            sslPort = chosenPort ?: sslPort,
        )
    }
}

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
    val autoReplaceHeader: Boolean = true,
    val customPayload: String = "",
    val remoteProxyHost: String = "",
    val remoteProxyPort: Int = 80,
    val sniHost: String = "",
    val tlsVersion: String = TlsVersionOption.TLS_V1_2.displayName,
    val wsPath: String = "/",
    val wsHost: String = "",
    // V2ray & Slow DNS tweak parameters
    val v2rayUseUri: Boolean = false,
    val v2rayUri: String = "",
    val v2rayProtocol: String = V2rayProtocolOption.VLESS.protocolKey,
    val v2rayUuid: String = "",
    val v2rayNetwork: String = "Websocket",
    val v2rayTlsEnabled: Boolean = true,
    val v2rayAddress: String = "[host]",
    val v2rayPort: Int = 443,
    val bugDns: String = "",
) {
    fun isV2rayTweak(): Boolean =
        setupMode == SetupMode.V2RAY_SNI_OVERRIDE ||
            targetProtocol == ProtocolType.V2RAY ||
            tunnelType.equals(TunnelType.V2RAY.displayName, ignoreCase = true) ||
            (supportedProtocols.size == 1 && supportedProtocols.first() == ProtocolType.V2RAY)

    fun isSslMode(): Boolean =
        setupMode == SetupMode.SSL_SNI ||
            setupMode == SetupMode.SSL_PAYLOAD ||
            tunnelType.contains("SSL", ignoreCase = true) ||
            (isV2rayTweak() && v2rayTlsEnabled)

    fun compatibleProtocols(): Set<ProtocolType> {
        if (isV2rayTweak()) return setOf(ProtocolType.V2RAY)
        targetProtocol?.let { return setOf(it) }
        if (supportedProtocols.isNotEmpty()) return supportedProtocols.toSet()
        return ProtocolType.entries.toSet()
    }
}
