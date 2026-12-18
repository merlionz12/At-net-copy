package com.example.data.repository

import android.content.Context
import com.example.data.model.ProtocolType
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TlsVersionOption
import com.example.data.model.TweakProfile
import com.example.data.model.V2rayProtocolOption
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
    val selectedServerId: String = "",
    val selectedTweakId: String = "",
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
        val customOnly = normalizeServerList(loaded.orEmpty().filter { it.isCustom && !it.isAutoSelect })
        if (!serversFile.exists() || (loaded != null && customOnly.size != loaded.size)) {
            saveServersInternal(customOnly)
        }
        customOnly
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
            val customServer = server.copy(isCustom = true, isAutoSelect = false)
            val idx = current.indexOfFirst { it.id == customServer.id }
            if (idx >= 0) {
                current[idx] = customServer
            } else {
                current.add(customServer)
            }
            saveServers(current)
        }

    suspend fun deleteServer(serverId: String): List<ServerProfile> =
        withContext(Dispatchers.IO) {
            val current = loadServers().filterNot { it.id == serverId }
            saveServers(current)
        }

    suspend fun loadTweaks(): List<TweakProfile> = withContext(Dispatchers.IO) {
        val loaded = if (tweaksFile.exists()) {
            runCatching { parseTweaksJson(tweaksFile.readText()) }.getOrNull()
        } else {
            null
        }
        val customOnly = loaded.orEmpty().filter { it.isCustom }
        if (!tweaksFile.exists() || (loaded != null && customOnly.size != loaded.size)) {
            saveTweaksInternal(customOnly)
        }
        customOnly
    }

    suspend fun saveTweaks(tweaks: List<TweakProfile>): List<TweakProfile> =
        withContext(Dispatchers.IO) {
            saveTweaksInternal(tweaks)
            tweaks
        }

    suspend fun upsertTweak(tweak: TweakProfile): List<TweakProfile> =
        withContext(Dispatchers.IO) {
            val current = loadTweaks().toMutableList()
            val customTweak = tweak.copy(isCustom = true)
            val idx = current.indexOfFirst { it.id == customTweak.id }
            if (idx >= 0) {
                current[idx] = customTweak
            } else {
                current.add(customTweak)
            }
            saveTweaks(current)
        }

    suspend fun deleteTweak(tweakId: String): List<TweakProfile> =
        withContext(Dispatchers.IO) {
            val current = loadTweaks().filterNot { it.id == tweakId }
            saveTweaks(current)
        }

    suspend fun resetBuiltInDefaultsPreserveCustom(): Pair<List<ServerProfile>, List<TweakProfile>> =
        withContext(Dispatchers.IO) {
            val customServers = normalizeServerList(loadServers().filter { it.isCustom && !it.isAutoSelect })
            val customTweaks = loadTweaks().filter { it.isCustom }
            saveServersInternal(customServers)
            saveTweaksInternal(customTweaks)
            customServers to customTweaks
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
                selectedServerId = obj.optString("selectedServerId", ""),
                selectedTweakId = obj.optString("selectedTweakId", ""),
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
                File(context.filesDir, "udpconfig.json"),
                File(context.filesDir, "active_profile.ovpn"),
                File(context.filesDir, "hev_tproxy.yml"),
            ).forEach { runCatching { if (it.exists()) it.delete() } }

            val defaultSrv = defaultServers()
            val defaultTwk = defaultTweaks()
            val defaultPrefs = AppPreferences()
            saveServersInternal(defaultSrv)
            saveTweaksInternal(defaultTwk)
            savePreferences(defaultPrefs)
            Triple(defaultSrv, defaultTwk, defaultPrefs)
        }

    private fun normalizeServerList(input: List<ServerProfile>): List<ServerProfile> =
        input.filterNot { it.isAutoSelect }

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
            .put("hopIntervalSeconds", s.hopIntervalSeconds)
            .put("obfsPassword", s.obfsPassword)
            .put("upMbps", s.upMbps)
            .put("downMbps", s.downMbps)
            .put("allowInsecure", s.allowInsecure)
            .put("fastOpen", s.fastOpen)
            .put("disableMtuDiscovery", s.disableMtuDiscovery)
            .put("udpConfigJson", s.udpConfigJson)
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
                hopIntervalSeconds = o.optInt("hopIntervalSeconds", 30).coerceIn(5, 3600),
                obfsPassword = o.optString("obfsPassword"),
                upMbps = o.optInt("upMbps", 50),
                downMbps = o.optInt("downMbps", 100),
                allowInsecure = o.optBoolean("allowInsecure", true),
                fastOpen = o.optBoolean("fastOpen", false),
                disableMtuDiscovery = o.optBoolean("disableMtuDiscovery", false),
                udpConfigJson = o.optString("udpConfigJson"),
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
            .put("autoReplaceHeader", t.autoReplaceHeader)
            .put("customPayload", t.customPayload)
            .put("remoteProxyHost", t.remoteProxyHost)
            .put("remoteProxyPort", t.remoteProxyPort)
            .put("sniHost", t.sniHost)
            .put("tlsVersion", t.tlsVersion)
            .put("wsPath", t.wsPath)
            .put("wsHost", t.wsHost)
            .put("v2rayUseUri", t.v2rayUseUri)
            .put("v2rayUri", t.v2rayUri)
            .put("v2rayProtocol", t.v2rayProtocol)
            .put("v2rayUuid", t.v2rayUuid)
            .put("v2rayNetwork", t.v2rayNetwork)
            .put("v2rayTlsEnabled", t.v2rayTlsEnabled)
            .put("v2rayAddress", t.v2rayAddress)
            .put("v2rayPort", t.v2rayPort)
            .put("bugDns", t.bugDns)
            .put("udpUpMbps", t.udpUpMbps ?: -1)
            .put("udpDownMbps", t.udpDownMbps ?: -1)
            .put("udpRecvWindowConn", t.udpRecvWindowConn ?: -1L)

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
                autoReplaceHeader = o.optBoolean("autoReplaceHeader", true),
                customPayload = o.optString("customPayload"),
                remoteProxyHost = o.optString("remoteProxyHost"),
                remoteProxyPort = o.optInt("remoteProxyPort", 80),
                sniHost = o.optString("sniHost"),
                tlsVersion = o.optString("tlsVersion", TlsVersionOption.TLS_V1_2.displayName)
                    .ifBlank { TlsVersionOption.TLS_V1_2.displayName },
                wsPath = o.optString("wsPath", "/"),
                wsHost = o.optString("wsHost"),
                v2rayUseUri = o.optBoolean("v2rayUseUri", false),
                v2rayUri = o.optString("v2rayUri"),
                v2rayProtocol = o.optString("v2rayProtocol", V2rayProtocolOption.VLESS.protocolKey)
                    .ifBlank { V2rayProtocolOption.VLESS.protocolKey },
                v2rayUuid = o.optString("v2rayUuid"),
                v2rayNetwork = o.optString("v2rayNetwork", "Websocket"),
                v2rayTlsEnabled = o.optBoolean("v2rayTlsEnabled", true),
                v2rayAddress = o.optString("v2rayAddress", "[host]"),
                v2rayPort = o.optInt("v2rayPort", 443),
                bugDns = o.optString("bugDns"),
                udpUpMbps = o.optInt("udpUpMbps", -1).takeIf { it > 0 },
                udpDownMbps = o.optInt("udpDownMbps", -1).takeIf { it > 0 },
                udpRecvWindowConn = o.optLong("udpRecvWindowConn", -1L).takeIf { it > 0L },
            )
        }
        return list
    }

    fun defaultServers(): List<ServerProfile> = emptyList()

    fun defaultTweaks(): List<TweakProfile> = emptyList()
}
