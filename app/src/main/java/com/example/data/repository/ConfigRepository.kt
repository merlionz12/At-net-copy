package com.example.data.repository

import android.content.Context
import com.example.data.converter.V2RayJsonConverter
import com.example.data.model.ProtocolType
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class V2rayRoutingMode(val displayName: String) {
    GLOBAL("Global Proxy (All Traffic)"),
    BYPASS_LAN("Bypass LAN & Private IPs"),
    BYPASS_LAN_AND_CN("Bypass LAN & Mainland"),
}

data class AppPreferences(
    val selectedServerId: String = ConfigRepository.AUTO_SERVER_ID,
    val selectedTweakId: String = ConfigRepository.DEFAULT_TWEAK_ID,
    val configVersion: String = "6.20",
    val remainingMillis: Long = 3_600_000L, // 01:00:00 default matching UI
    val customDnsPrimary: String = "1.1.1.1",
    val customDnsSecondary: String = "8.8.8.8",
    val udpForwardingEnabled: Boolean = true,
    val wakeLockEnabled: Boolean = true,
    val splitTunnelDisallowedPackages: Set<String> = emptySet(),
    val v2rayMuxEnabled: Boolean = false,
    val v2rayMuxConcurrency: Int = 8,
    val v2raySniffingEnabled: Boolean = true,
    val v2rayAllowInsecure: Boolean = false,
    val v2rayLocalSocksPort: Int = 10808,
    val v2rayRoutingMode: V2rayRoutingMode = V2rayRoutingMode.BYPASS_LAN,
    val v2rayDomainStrategy: String = "IPIfNonMatch",
)

class ConfigRepository(private val context: Context) {

    private val serversFile: File get() = File(context.filesDir, "servers.json")
    private val tweaksFile: File get() = File(context.filesDir, "tweaks.json")
    private val prefsFile: File get() = File(context.filesDir, "vpn_prefs.json")

    suspend fun loadServers(): List<ServerProfile> = withContext(Dispatchers.IO) {
        val loaded = if (serversFile.exists()) {
            runCatching { parseServersJson(serversFile.readText()) }.getOrNull()
        } else {
            null
        }
        val normalized = normalizeServerList(loaded ?: defaultServers())
        if (!serversFile.exists()) {
            saveServersInternal(normalized)
        }
        normalized
    }

    suspend fun saveServers(servers: List<ServerProfile>): List<ServerProfile> =
        withContext(Dispatchers.IO) {
            val normalized = normalizeServerList(servers)
            saveServersInternal(normalized)
            normalized
        }

    suspend fun upsertServer(server: ServerProfile): List<ServerProfile> =
        withContext(Dispatchers.IO) {
            val current = loadServers().toMutableList()
            val idx = current.indexOfFirst { it.id == server.id }
            if (idx >= 0) {
                current[idx] = server
            } else {
                current.add(server)
            }
            saveServers(current)
        }

    suspend fun deleteServer(serverId: String): List<ServerProfile> =
        withContext(Dispatchers.IO) {
            val current = loadServers().filterNot { it.id == serverId && !it.isAutoSelect }
            saveServers(current)
        }

    suspend fun loadTweaks(): List<TweakProfile> = withContext(Dispatchers.IO) {
        val loaded = if (tweaksFile.exists()) {
            runCatching { parseTweaksJson(tweaksFile.readText()) }.getOrNull()
        } else {
            null
        }
        val list = if (loaded.isNullOrEmpty()) defaultTweaks() else loaded
        if (!tweaksFile.exists()) {
            saveTweaksInternal(list)
        }
        list
    }

    suspend fun saveTweaks(tweaks: List<TweakProfile>): List<TweakProfile> =
        withContext(Dispatchers.IO) {
            saveTweaksInternal(tweaks)
            tweaks
        }

    suspend fun upsertTweak(tweak: TweakProfile): List<TweakProfile> =
        withContext(Dispatchers.IO) {
            val current = loadTweaks().toMutableList()
            val idx = current.indexOfFirst { it.id == tweak.id }
            if (idx >= 0) {
                current[idx] = tweak
            } else {
                current.add(tweak)
            }
            saveTweaks(current)
        }

    suspend fun deleteTweak(tweakId: String): List<TweakProfile> =
        withContext(Dispatchers.IO) {
            val current = loadTweaks().filterNot { it.id == tweakId && it.id == DEFAULT_TWEAK_ID }
            saveTweaks(current)
        }

    suspend fun resetBuiltInDefaultsPreserveCustom(): Pair<List<ServerProfile>, List<TweakProfile>> =
        withContext(Dispatchers.IO) {
            val customServers = loadServers().filter { it.isCustom && !it.isAutoSelect }
            val customTweaks = loadTweaks().filter { it.isCustom }
            val mergedServers = normalizeServerList(defaultServers() + customServers)
            val mergedTweaks = defaultTweaks() + customTweaks
            saveServersInternal(mergedServers)
            saveTweaksInternal(mergedTweaks)
            mergedServers to mergedTweaks
        }

    suspend fun loadPreferences(): AppPreferences = withContext(Dispatchers.IO) {
        if (!prefsFile.exists()) return@withContext AppPreferences()
        runCatching {
            val obj = JSONObject(prefsFile.readText())
            val pkgArray = obj.optJSONArray("splitTunnelDisallowedPackages") ?: JSONArray()
            val pkgs = buildSet {
                for (i in 0 until pkgArray.length()) {
                    val pkg = pkgArray.optString(i)
                    if (pkg.isNotBlank()) add(pkg)
                }
            }
            val routingMode = runCatching {
                V2rayRoutingMode.valueOf(obj.optString("v2rayRoutingMode", V2rayRoutingMode.BYPASS_LAN.name))
            }.getOrDefault(V2rayRoutingMode.BYPASS_LAN)
            AppPreferences(
                selectedServerId = obj.optString("selectedServerId", AUTO_SERVER_ID),
                selectedTweakId = obj.optString("selectedTweakId", DEFAULT_TWEAK_ID),
                configVersion = obj.optString("configVersion", "6.20"),
                remainingMillis = obj.optLong("remainingMillis", 3_600_000L),
                customDnsPrimary = obj.optString("customDnsPrimary", "1.1.1.1"),
                customDnsSecondary = obj.optString("customDnsSecondary", "8.8.8.8"),
                udpForwardingEnabled = obj.optBoolean("udpForwardingEnabled", true),
                wakeLockEnabled = obj.optBoolean("wakeLockEnabled", true),
                splitTunnelDisallowedPackages = pkgs,
                v2rayMuxEnabled = obj.optBoolean("v2rayMuxEnabled", false),
                v2rayMuxConcurrency = obj.optInt("v2rayMuxConcurrency", 8),
                v2raySniffingEnabled = obj.optBoolean("v2raySniffingEnabled", true),
                v2rayAllowInsecure = obj.optBoolean("v2rayAllowInsecure", false),
                v2rayLocalSocksPort = obj.optInt("v2rayLocalSocksPort", 10808),
                v2rayRoutingMode = routingMode,
                v2rayDomainStrategy = obj.optString("v2rayDomainStrategy", "IPIfNonMatch"),
            )
        }.getOrDefault(AppPreferences())
    }

    suspend fun savePreferences(prefs: AppPreferences) = withContext(Dispatchers.IO) {
        val obj = JSONObject()
            .put("selectedServerId", prefs.selectedServerId)
            .put("selectedTweakId", prefs.selectedTweakId)
            .put("configVersion", prefs.configVersion)
            .put("remainingMillis", prefs.remainingMillis)
            .put("customDnsPrimary", prefs.customDnsPrimary)
            .put("customDnsSecondary", prefs.customDnsSecondary)
            .put("udpForwardingEnabled", prefs.udpForwardingEnabled)
            .put("wakeLockEnabled", prefs.wakeLockEnabled)
            .put(
                "splitTunnelDisallowedPackages",
                JSONArray().apply { prefs.splitTunnelDisallowedPackages.forEach { put(it) } },
            )
            .put("v2rayMuxEnabled", prefs.v2rayMuxEnabled)
            .put("v2rayMuxConcurrency", prefs.v2rayMuxConcurrency)
            .put("v2raySniffingEnabled", prefs.v2raySniffingEnabled)
            .put("v2rayAllowInsecure", prefs.v2rayAllowInsecure)
            .put("v2rayLocalSocksPort", prefs.v2rayLocalSocksPort)
            .put("v2rayRoutingMode", prefs.v2rayRoutingMode.name)
            .put("v2rayDomainStrategy", prefs.v2rayDomainStrategy)
        prefsFile.writeText(obj.toString(2))
    }

    suspend fun clearAllAppData(): Triple<List<ServerProfile>, List<TweakProfile>, AppPreferences> =
        withContext(Dispatchers.IO) {
            listOf(
                serversFile,
                tweaksFile,
                prefsFile,
                File(context.filesDir, "active_xray.json"),
                File(context.filesDir, "active_hysteria2.json"),
                File(context.filesDir, "active_profile.ovpn"),
                File(context.filesDir, "hev_tproxy.yml"),
            ).forEach { runCatching { if (it.exists()) it.delete() } }

            val defaultSrv = normalizeServerList(defaultServers())
            val defaultTwk = defaultTweaks()
            val defaultPrefs = AppPreferences()
            saveServersInternal(defaultSrv)
            saveTweaksInternal(defaultTwk)
            savePreferences(defaultPrefs)
            Triple(defaultSrv, defaultTwk, defaultPrefs)
        }

    private fun normalizeServerList(input: List<ServerProfile>): List<ServerProfile> {
        val existingAuto = input.firstOrNull { it.isAutoSelect || it.id == AUTO_SERVER_ID }
        val autoItem = (existingAuto ?: defaultAutoServer()).copy(
            id = AUTO_SERVER_ID,
            name = AUTO_SERVER_NAME,
            isAutoSelect = true,
        )
        val others = input.filterNot { it.isAutoSelect || it.id == AUTO_SERVER_ID }
        return listOf(autoItem) + others
    }

    private fun saveServersInternal(servers: List<ServerProfile>) {
        val array = JSONArray()
        servers.forEach { array.put(serverToJson(it)) }
        serversFile.writeText(array.toString(2))
    }

    private fun saveTweaksInternal(tweaks: List<TweakProfile>) {
        val array = JSONArray()
        tweaks.forEach { array.put(tweakToJson(it)) }
        tweaksFile.writeText(array.toString(2))
    }

    private fun serverToJson(s: ServerProfile): JSONObject =
        JSONObject()
            .put("id", s.id)
            .put("name", s.name)
            .put("countryCode", s.countryCode)
            .put("isAutoSelect", s.isAutoSelect)
            .put("isCustom", s.isCustom)
            .put("protocol", s.protocol.name)
            .put("serverType", s.serverType)
            .put("host", s.host)
            .put("port", s.port)
            .put("tcpPort", s.tcpPort)
            .put("udpPort", s.udpPort)
            .put("sslPort", s.sslPort)
            .put("username", s.username)
            .put("password", s.password)
            .put("ovpnRawContent", s.ovpnRawContent)
            .put("dnsResolver", s.dnsResolver)
            .put("dohUrl", s.dohUrl)
            .put("nameserverDomain", s.nameserverDomain)
            .put("publicKey", s.publicKey)
            .put("portHoppingRange", s.portHoppingRange)
            .put("obfsPassword", s.obfsPassword)
            .put("upMbps", s.upMbps)
            .put("downMbps", s.downMbps)
            .put("allowInsecure", s.allowInsecure)
            .put("v2rayRawUri", s.v2rayRawUri)
            .put("v2rayFullJson", s.v2rayFullJson)

    private fun parseServersJson(raw: String): List<ServerProfile> {
        val arr = JSONArray(raw)
        val list = mutableListOf<ServerProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val proto = runCatching {
                ProtocolType.valueOf(o.optString("protocol", ProtocolType.HYSTERIA2.name))
            }.getOrDefault(ProtocolType.HYSTERIA2)
            val basePort = o.optInt("port", proto.defaultPort)
            list += ServerProfile(
                id = o.optString("id"),
                name = o.optString("name"),
                countryCode = o.optString("countryCode", "UN"),
                isAutoSelect = o.optBoolean("isAutoSelect", false),
                isCustom = o.optBoolean("isCustom", false),
                protocol = proto,
                serverType = o.optString("serverType", "WS Server"),
                host = o.optString("host"),
                port = basePort,
                tcpPort = o.optInt("tcpPort", basePort),
                udpPort = o.optInt("udpPort", 53),
                sslPort = o.optInt("sslPort", 443),
                username = o.optString("username"),
                password = o.optString("password"),
                ovpnRawContent = o.optString("ovpnRawContent"),
                dnsResolver = o.optString("dnsResolver", "8.8.8.8"),
                dohUrl = o.optString("dohUrl"),
                nameserverDomain = o.optString("nameserverDomain"),
                publicKey = o.optString("publicKey"),
                portHoppingRange = o.optString("portHoppingRange"),
                obfsPassword = o.optString("obfsPassword"),
                upMbps = o.optInt("upMbps", 50),
                downMbps = o.optInt("downMbps", 100),
                allowInsecure = o.optBoolean("allowInsecure", true),
                v2rayRawUri = o.optString("v2rayRawUri"),
                v2rayFullJson = o.optString("v2rayFullJson"),
            )
        }
        return list
    }

    private fun tweakToJson(t: TweakProfile): JSONObject =
        JSONObject()
            .put("id", t.id)
            .put("name", t.name)
            .put("networkTag", t.networkTag)
            .put("tweakInfo", t.tweakInfo)
            .put("tunnelType", t.tunnelType)
            .put("serverNeed", t.serverNeed)
            .put("useDefaultProxy", t.useDefaultProxy)
            .put("targetProtocol", t.targetProtocol?.name ?: "")
            .put(
                "supportedProtocols",
                JSONArray().apply { t.supportedProtocols.forEach { put(it.name) } },
            )
            .put("isCustom", t.isCustom)
            .put("setupMode", t.setupMode.name)
            .put("customPayload", t.customPayload)
            .put("remoteProxyHost", t.remoteProxyHost)
            .put("remoteProxyPort", t.remoteProxyPort)
            .put("sniHost", t.sniHost)
            .put("wsPath", t.wsPath)
            .put("wsHost", t.wsHost)
            .put("v2rayUseUri", t.v2rayUseUri)
            .put("v2rayUri", t.v2rayUri)
            .put("v2rayNetwork", t.v2rayNetwork)
            .put("v2rayTlsEnabled", t.v2rayTlsEnabled)
            .put("v2rayAddress", t.v2rayAddress)
            .put("v2rayPort", t.v2rayPort)
            .put("bugDns", t.bugDns)

    private fun parseTweaksJson(raw: String): List<TweakProfile> {
        val arr = JSONArray(raw)
        val list = mutableListOf<TweakProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val protosArr = o.optJSONArray("supportedProtocols") ?: JSONArray()
            val protos = buildList {
                for (j in 0 until protosArr.length()) {
                    runCatching { ProtocolType.valueOf(protosArr.getString(j)) }
                        .getOrNull()?.let { add(it) }
                }
            }.ifEmpty { ProtocolType.entries }
            val mode = runCatching {
                SetupMode.valueOf(o.optString("setupMode", SetupMode.DIRECT.name))
            }.getOrDefault(SetupMode.DIRECT)
            val targetProto = o.optString("targetProtocol", "")
                .takeIf { it.isNotBlank() }
                ?.let { runCatching { ProtocolType.valueOf(it) }.getOrNull() }
            list += TweakProfile(
                id = o.optString("id"),
                name = o.optString("name"),
                networkTag = o.optString("networkTag", "Universal"),
                tweakInfo = o.optString("tweakInfo"),
                tunnelType = o.optString("tunnelType", "Http/Ws Proxy"),
                serverNeed = o.optString("serverNeed", "Normal Server"),
                useDefaultProxy = o.optBoolean("useDefaultProxy", false),
                targetProtocol = targetProto,
                supportedProtocols = protos,
                isCustom = o.optBoolean("isCustom", false),
                setupMode = mode,
                customPayload = o.optString("customPayload"),
                remoteProxyHost = o.optString("remoteProxyHost"),
                remoteProxyPort = o.optInt("remoteProxyPort", 80),
                sniHost = o.optString("sniHost"),
                wsPath = o.optString("wsPath", "/"),
                wsHost = o.optString("wsHost"),
                v2rayUseUri = o.optBoolean("v2rayUseUri", false),
                v2rayUri = o.optString("v2rayUri"),
                v2rayNetwork = o.optString("v2rayNetwork", "Websocket"),
                v2rayTlsEnabled = o.optBoolean("v2rayTlsEnabled", true),
                v2rayAddress = o.optString("v2rayAddress", "[host]"),
                v2rayPort = o.optInt("v2rayPort", 443),
                bugDns = o.optString("bugDns"),
            )
        }
        return list
    }

    private fun defaultAutoServer(): ServerProfile = ServerProfile(
        id = AUTO_SERVER_ID,
        name = AUTO_SERVER_NAME,
        countryCode = "UN",
        isAutoSelect = true,
        isCustom = false,
        protocol = ProtocolType.HYSTERIA2,
        host = "sg1.atnet-node.net",
        port = 443,
        portHoppingRange = "20000-50000",
        upMbps = 50,
        downMbps = 100,
        allowInsecure = true,
    )

    private fun defaultServers(): List<ServerProfile> {
        val sampleVlessUri =
            "vless://11111111-2222-3333-4444-555555555555@sg-v2.atnet-node.net:443?encryption=none&security=tls&type=ws&host=cdn.atnet-node.net&path=%2Fws#SG-VLESS"
        val sampleV2rayJson = runCatching {
            V2RayJsonConverter.convertUriToJson(sampleVlessUri)
        }.getOrDefault("")

        return listOf(
            defaultAutoServer(),
            ServerProfile(
                id = "srv_sg_hy2",
                name = "Singapore 01 — UDP Hysteria 2",
                countryCode = "SG",
                protocol = ProtocolType.HYSTERIA2,
                host = "sg1.atnet-node.net",
                port = 443,
                password = "atnet-hy2-token",
                portHoppingRange = "20000-50000",
                obfsPassword = "atnet-salamander-obfs",
                upMbps = 50,
                downMbps = 150,
                allowInsecure = true,
            ),
            ServerProfile(
                id = "srv_jp_ssh",
                name = "Japan Tokyo — SSH + WebSocket",
                countryCode = "JP",
                protocol = ProtocolType.SSH,
                host = "jp1.atnet-node.net",
                port = 443,
                username = "atnet_user",
                password = "atnet_password",
            ),
            ServerProfile(
                id = "srv_sg_v2ray",
                name = "Singapore 02 — V2Ray / Xray VLESS",
                countryCode = "SG",
                protocol = ProtocolType.V2RAY,
                host = "sg-v2.atnet-node.net",
                port = 443,
                v2rayRawUri = sampleVlessUri,
                v2rayFullJson = sampleV2rayJson,
            ),
            ServerProfile(
                id = "srv_us_ovpn",
                name = "USA New York — OpenVPN TCP/UDP",
                countryCode = "US",
                protocol = ProtocolType.OPENVPN,
                host = "us1.atnet-node.net",
                port = 1194,
                username = "atnet_ovpn",
                password = "atnet_ovpn_pass",
                ovpnRawContent = """
                    client
                    dev tun
                    proto udp
                    remote us1.atnet-node.net 1194
                    resolv-retry infinite
                    nobind
                    persist-key
                    persist-tun
                    cipher AES-256-GCM
                    verb 3
                """.trimIndent(),
            ),
            ServerProfile(
                id = "srv_sg_ovpn_ca",
                name = "Singapore 03 — OpenVPN TCP 1194",
                countryCode = "SG",
                protocol = ProtocolType.OPENVPN,
                serverType = "WS Server",
                host = "sg-ovpn.atnet-node.net",
                port = 1194,
                tcpPort = 1194,
                udpPort = 53,
                sslPort = 443,
                username = "atnet_ovpn",
                password = "atnet_ovpn_pass",
                ovpnRawContent = """
                    client
                    dev tun
                    proto tcp
                    remote ServerIP 1194
                    cipher none
                    auth none
                    auth-user-pass
                    ping-timer-rem
                    redirect-gateway def1
                    setenv CLIENT_CERT 0
                    verb 3
                    <ca>
                    -----BEGIN CERTIFICATE-----
                    MIICMTCCAZqgAwIBAgIUAaQBApMS2dYBqYPcA3Pa7cjjw7cwDQYJKoZIhvcNAQEL
                    BQAwDzENMAsGA1UEAwwES29iWjAeFw0yMDA3MjIyMjIzMzNaFw0zMDA3MjAyMjIz
                    MzNaMA8xDTALBgNVBAMMBEtvYlowgZ8wDQYJKoZIhvcNAQEBBQADgY0AMIGJAoGB
                    AMF46UVi2O5pZpddOPyzU2EyIrr8NrpXqs8BlYhUjxOcCrkMjFu2G9hk7QIZ4qO0
                    GWVZpPhYk5qWk+LxCsryrSoe0a5HaqIye8BFJmXV0k+O/3e6k06UGNii3gxBWQpF
                    7r/2CyQLus9OSpQPYszByBvtkwiBAo/V98jdpm+EVu6tAgMBAAGjgYkwgYYwHQYD
                    VR0OBBYEFGRJMm/+ZmLxV027kahdvSY+UaTSMEoGA1UdIwRDMEGAFGRJMm/+ZmLx
                    V027kahdvSY+UaTSoROkETAPMQ0wCwYDVQQDDARLb2JaghQBpAECkxLZ1gGpg9wD
                    c9rtyOPDtzAMBgNVHRMEBTADAQH/MAsGA1UdDwQEAwIBBjANBgkqhkiG9w0BAQsF
                    AAOBgQC0f8wb5hyEOEEX64l8QCNpyd/WLjoeE5bE+xnIcKE+XpEoDRZwugLoyQdc
                    HKa3aRHNqKpR7H696XJReo4+pocDeyj7rATbO5dZmSMNmMzbsjQeXux0XjwmZIHu
                    eDKMefDi0ZfiZmnU2njmTncyZKxv18Ikjws0Myc8PtAxy2qdcA==
                    -----END CERTIFICATE-----
                    </ca>
                """.trimIndent(),
            ),
            ServerProfile(
                id = "srv_ph_dnstt",
                name = "Philippines — DNSTT SlowDNS",
                countryCode = "PH",
                protocol = ProtocolType.DNSTT,
                host = "ph-dns.atnet-node.net",
                port = 53,
                username = "atnet_dnstt",
                password = "atnet_dnstt_pass",
                dnsResolver = "8.8.8.8",
                dohUrl = "https://dns.google/dns-query",
                nameserverDomain = "ns1.atnet-node.net",
                publicKey = "0000000000000000000000000000000000000000000000000000000000000000",
            ),
        )
    }

    private fun defaultTweaks(): List<TweakProfile> = listOf(
        TweakProfile(
            id = DEFAULT_TWEAK_ID,
            name = "Wifi & Mobile DATA",
            networkTag = "Universal",
            supportedProtocols = ProtocolType.entries,
            setupMode = SetupMode.DIRECT,
        ),
        TweakProfile(
            id = "twk_globe_ws",
            name = "Globe/TM — WS HTTP Payload",
            networkTag = "Globe/TM",
            supportedProtocols = listOf(ProtocolType.SSH, ProtocolType.OPENVPN, ProtocolType.V2RAY),
            setupMode = SetupMode.HTTP_PAYLOAD,
            customPayload = "GET / HTTP/1.1[crlf]Host: [sni][crlf]Upgrade: websocket[crlf]Connection: Upgrade[crlf][crlf]",
            remoteProxyHost = "",
            remoteProxyPort = 80,
            sniHost = "m.globe.com.ph",
            wsPath = "/",
            wsHost = "m.globe.com.ph",
        ),
        TweakProfile(
            id = "twk_smart_sni",
            name = "Smart/TNT — SSL/TLS SNI Tunnel",
            networkTag = "Smart/TNT",
            supportedProtocols = listOf(ProtocolType.SSH, ProtocolType.V2RAY, ProtocolType.OPENVPN),
            setupMode = SetupMode.SSL_SNI,
            sniHost = "v.whatsapp.net",
        ),
        TweakProfile(
            id = "twk_dito_ssl_payload",
            name = "DITO — SSL + Split Payload",
            networkTag = "DITO",
            supportedProtocols = listOf(ProtocolType.SSH, ProtocolType.OPENVPN, ProtocolType.V2RAY),
            setupMode = SetupMode.SSL_PAYLOAD,
            customPayload = "CONNECT [host_port] [protocol][crlf][split]GET http://dito.ph/ HTTP/1.1[crlf]Host: dito.ph[crlf]Connection: Keep-Alive[crlf][crlf]",
            sniHost = "dito.ph",
            wsHost = "dito.ph",
        ),
        TweakProfile(
            id = "twk_dnstt_udp",
            name = "All Networks — DNSTT UDP 53",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.DNSTT),
            setupMode = SetupMode.DNSTT_UDP,
        ),
        TweakProfile(
            id = "twk_dnstt_doh",
            name = "All Networks — DNSTT DoH Tunnel",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.DNSTT),
            setupMode = SetupMode.DNSTT_DOH,
        ),
        TweakProfile(
            id = "twk_hy2_obfs",
            name = "UDP Hysteria 2 — Salamander Obfs",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.HYSTERIA2),
            setupMode = SetupMode.HYSTERIA_OBFS,
        ),
        TweakProfile(
            id = "twk_v2ray_sni",
            name = "V2Ray / Xray — Bug Host SNI Override",
            networkTag = "Universal",
            supportedProtocols = listOf(ProtocolType.V2RAY),
            setupMode = SetupMode.V2RAY_SNI_OVERRIDE,
            sniHost = "cdn.cloudflare.net",
            wsHost = "cdn.cloudflare.net",
            wsPath = "/ws",
        ),
    )

    companion object {
        const val AUTO_SERVER_ID = "auto_select_best"
        const val AUTO_SERVER_NAME = "⚡ Auto Select Best Server"
        const val DEFAULT_TWEAK_ID = "twk_universal_wifi_data"
    }
}
