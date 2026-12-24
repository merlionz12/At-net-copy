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
    ;

    companion object {
        val SELECTABLE_TYPES: List<ServerNeedType> = listOf(
            NORMAL,
            CLOUDFRONT,
            ALIBABA,
            CF_WORKER,
            GCP,
            FASTLY,
            XHTTP,
        )

        private fun normalizeKey(raw: String?): String =
            raw.orEmpty().lowercase().filter { it.isLetterOrDigit() }

        fun fromString(value: String?): ServerNeedType {
            val key = normalizeKey(value)
            if (key.isEmpty() || key == "normal" || key == "normalserver" || key == "wsserver") {
                return NORMAL
            }
            return SELECTABLE_TYPES.firstOrNull {
                normalizeKey(it.displayName) == key || normalizeKey(it.name) == key
            } ?: NORMAL
        }

        fun matches(a: String?, b: String?): Boolean =
            fromString(a) == fromString(b)
    }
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

enum class V2rayTypeOption(val displayName: String) {
    V2RAY_URL("V2ray URL"),
    V2RAY_PROXY_PAYLOAD("V2ray + Proxy Payload"),
    ;

    companion object {
        fun fromString(value: String?): V2rayTypeOption {
            val clean = value?.trim().orEmpty()
            return entries.firstOrNull {
                it.name.equals(clean, ignoreCase = true) ||
                    it.displayName.equals(clean, ignoreCase = true)
            } ?: V2RAY_URL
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
        return parseHostCandidatesDetailed().map { it.host to it.port }
    }

    data class HostCandidate(
        val host: String,
        val port: Int? = null,
        val portRange: String? = null,
    )

    fun parseHostCandidatesDetailed(): List<HostCandidate> {
        val raw = host.trim()
        if (raw.isBlank()) return emptyList()
        return raw.split('~')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { token ->
                val normalizedToken = token.replace('\u2013', '-').replace('\u2014', '-')
                when {
                    normalizedToken.startsWith("[") -> {
                        val close = normalizedToken.indexOf(']')
                        if (close > 0) {
                            val h = normalizedToken.substring(1, close).trim()
                            val rest = normalizedToken.substring(close + 1).trim()
                            val afterColon = if (rest.startsWith(":")) rest.substring(1).trim() else ""
                            parsePortOrRange(h, afterColon)
                        } else {
                            HostCandidate(normalizedToken)
                        }
                    }
                    normalizedToken.count { it == ':' } == 1 -> {
                        val h = normalizedToken.substringBefore(':').trim()
                        val afterColon = normalizedToken.substringAfter(':').trim()
                        if (h.isNotBlank()) parsePortOrRange(h, afterColon) else HostCandidate(normalizedToken)
                    }
                    else -> HostCandidate(normalizedToken)
                }
            }
            .filter { it.host.isNotBlank() }
    }

    private fun parsePortOrRange(h: String, suffix: String): HostCandidate {
        val singlePort = suffix.toIntOrNull()
        if (singlePort != null && singlePort in 1..65535) {
            return HostCandidate(host = h, port = singlePort)
        }
        if (PORT_RANGE_REGEX.matches(suffix)) {
            val startPort = suffix.substringBefore('-').toIntOrNull()?.takeIf { it in 1..65535 }
            return HostCandidate(host = h, port = startPort, portRange = suffix)
        }
        return HostCandidate(host = h)
    }

    fun hasMultipleHosts(): Boolean = parseHostCandidates().size > 1

    fun withSelectedHostCandidate(index: Int): ServerProfile {
        val candidates = parseHostCandidatesDetailed()
        if (candidates.isEmpty()) return this
        val safeIndex = ((index % candidates.size) + candidates.size) % candidates.size
        val chosen = candidates[safeIndex]
        return copy(
            host = chosen.host,
            port = chosen.port ?: port,
            tcpPort = chosen.port ?: tcpPort,
            sslPort = chosen.port ?: sslPort,
            udpPort = chosen.port ?: udpPort,
            portHoppingRange = chosen.portRange ?: portHoppingRange,
        )
    }

    companion object {
        private val PORT_RANGE_REGEX = Regex("^\\d{1,5}-\\d{1,5}$")
    }

    fun supportsServerType(): Boolean =
        protocol == ProtocolType.OPENVPN || protocol == ProtocolType.SSH

    fun matchesPayloadType(payloadType: String): Boolean {
        if (isAutoSelect) return true
        if (!supportsServerType()) return true
        return ServerNeedType.matches(serverType, payloadType)
    }
}

data class TweakProfile(
    val id: String,
    val name: String,
    val networkTag: String,
    val tweakInfo: String = "",
    val tunnelType: String = "Http/Ws Proxy",
    val serverNeed: String = "Normal Server",
    val payloadType: String = serverNeed,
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
    val v2rayType: String = V2rayTypeOption.V2RAY_URL.displayName,
    val v2rayUseUri: Boolean = false,
    val v2rayUri: String = "",
    val v2rayProtocol: String = V2rayProtocolOption.VLESS.protocolKey,
    val v2rayUuid: String = "",
    val v2rayNetwork: String = "Websocket",
    val v2rayTlsEnabled: Boolean = true,
    val v2rayAddress: String = "[host]",
    val v2rayPort: Int = 443,
    val bugDns: String = "",
    // UDP Hysteria tuning overrides
    val udpUpMbps: Int? = null,
    val udpDownMbps: Int? = null,
    val udpRecvWindowConn: Long? = null,
) {
    fun effectivePayloadType(): String =
        ServerNeedType.fromString(payloadType.ifBlank { serverNeed }).displayName

    fun requiresServerTypeMatch(): Boolean {
        if (isV2rayTweak()) return false
        val protos = compatibleProtocols()
        return ProtocolType.OPENVPN in protos || ProtocolType.SSH in protos
    }

    fun isV2rayTweak(): Boolean =
        setupMode == SetupMode.V2RAY_SNI_OVERRIDE ||
            targetProtocol == ProtocolType.V2RAY ||
            tunnelType.equals(TunnelType.V2RAY.displayName, ignoreCase = true) ||
            (supportedProtocols.size == 1 && supportedProtocols.first() == ProtocolType.V2RAY)

    fun isV2rayProxyPayloadMode(): Boolean =
        isV2rayTweak() && V2rayTypeOption.fromString(v2rayType) == V2rayTypeOption.V2RAY_PROXY_PAYLOAD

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
