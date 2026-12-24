package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.data.model.ProtocolType
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TlsVersionOption
import com.example.data.model.TweakProfile
import com.example.data.model.V2rayProtocolOption
import com.example.data.model.V2rayTypeOption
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

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Legacy JSON files retained strictly for one-time migration and cleanup on reset
    private val serversFile: File get() = File(context.filesDir, "servers.json")
    private val tweaksFile: File get() = File(context.filesDir, "tweaks.json")
    private val prefsFile: File get() = File(context.filesDir, "vpn_prefs.json")

    private fun getString(key: String, default: String = ""): String =
        prefs.getString(key, default) ?: default

    suspend fun loadServers(): List<ServerProfile> = withContext(Dispatchers.IO) {
        val raw = if (prefs.contains(KEY_SERVERS_JSON)) {
            getString(KEY_SERVERS_JSON, "[]")
        } else if (serversFile.exists()) {
            runCatching { serversFile.readText() }.getOrNull()
        } else {
            null
        }
        val loaded = raw?.takeIf { it.isNotBlank() }?.let {
            runCatching { parseServersJson(it) }.getOrNull()
        }
        val customOnly = normalizeServerList(loaded.orEmpty().filter { it.isCustom && !it.isAutoSelect })
        if (!prefs.contains(KEY_SERVERS_JSON) || (loaded != null && customOnly.size != loaded.size)) {
            saveServersInternal(customOnly)
        }
        mergeServers(defaultServers(), customOnly)
    }

    suspend fun saveServers(servers: List<ServerProfile>): List<ServerProfile> =
        withContext(Dispatchers.IO) {
            val normalized = normalizeServerList(servers)
            val customOnly = normalized.filter { it.isCustom }
            saveServersInternal(customOnly)
            mergeServers(defaultServers(), customOnly)
        }

    suspend fun upsertServer(server: ServerProfile): List<ServerProfile> =
        withContext(Dispatchers.IO) {
            val current = readServersFromPrefsOrEmpty().filter { it.isCustom && !it.isAutoSelect }.toMutableList()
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
            val current = readServersFromPrefsOrEmpty().filter { it.isCustom && !it.isAutoSelect && it.id != serverId }
            saveServers(current)
        }

    suspend fun loadTweaks(): List<TweakProfile> = withContext(Dispatchers.IO) {
        val raw = if (prefs.contains(KEY_TWEAKS_JSON)) {
            getString(KEY_TWEAKS_JSON, "[]")
        } else if (tweaksFile.exists()) {
            runCatching { tweaksFile.readText() }.getOrNull()
        } else {
            null
        }
        val loaded = raw?.takeIf { it.isNotBlank() }?.let {
            runCatching { parseTweaksJson(it) }.getOrNull()
        }
        val customOnly = loaded.orEmpty().filter { it.isCustom }
        if (!prefs.contains(KEY_TWEAKS_JSON) || (loaded != null && customOnly.size != loaded.size)) {
            saveTweaksInternal(customOnly)
        }
        mergeTweaks(defaultTweaks(), customOnly)
    }

    suspend fun saveTweaks(tweaks: List<TweakProfile>): List<TweakProfile> =
        withContext(Dispatchers.IO) {
            val customOnly = tweaks.filter { it.isCustom }
            saveTweaksInternal(customOnly)
            mergeTweaks(defaultTweaks(), customOnly)
        }

    suspend fun upsertTweak(tweak: TweakProfile): List<TweakProfile> =
        withContext(Dispatchers.IO) {
            val current = readTweaksFromPrefsOrEmpty().filter { it.isCustom }.toMutableList()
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
            val current = readTweaksFromPrefsOrEmpty().filter { it.isCustom && it.id != tweakId }
            saveTweaks(current)
        }

    suspend fun resetBuiltInDefaultsPreserveCustom(): Pair<List<ServerProfile>, List<TweakProfile>> =
        withContext(Dispatchers.IO) {
            val bundled = loadEffectiveBundledConfig()
            val customServers = normalizeServerList(readServersFromPrefsOrEmpty().filter { it.isCustom && !it.isAutoSelect })
            val customTweaks = readTweaksFromPrefsOrEmpty().filter { it.isCustom }
            val mergedServers = mergeServers(bundled.servers, customServers)
            val mergedTweaks = mergeTweaks(bundled.tweaks, customTweaks)
            saveServersInternal(customServers, bundled.servers)
            saveTweaksInternal(customTweaks, bundled.tweaks)
            val currentPrefs = loadPreferences()
            if (bundled.configVersion.isNotBlank() && bundled.configVersion != currentPrefs.configVersion) {
                savePreferencesInternal(currentPrefs.copy(configVersion = bundled.configVersion), bundled.servers, bundled.tweaks)
            }
            mergedServers to mergedTweaks
        }

    fun hasCachedRemoteConfig(): Boolean =
        getString(KEY_REMOTE_CONFIG_JSON, "").isNotBlank()

    fun getRemoteUpdateNotes(): String =
        getString(KEY_REMOTE_UPDATE_NOTES, "")

    suspend fun saveRemoteConfigBundle(
        rawJson: String,
        configVersion: String,
        notes: String = "",
    ): Pair<List<ServerProfile>, List<TweakProfile>> = withContext(Dispatchers.IO) {
        val parsed = EncryptedConfigLoader.parseConfigPayloadJson(rawJson)
        val effectiveVersion = configVersion.ifBlank { parsed.configVersion }
        prefs.edit()
            .putString(KEY_REMOTE_CONFIG_JSON, rawJson)
            .putString(KEY_REMOTE_UPDATE_NOTES, notes)
            .apply()
        val customServers = normalizeServerList(readServersFromPrefsOrEmpty().filter { it.isCustom && !it.isAutoSelect })
        val customTweaks = readTweaksFromPrefsOrEmpty().filter { it.isCustom }
        val mergedServers = mergeServers(parsed.servers, customServers)
        val mergedTweaks = mergeTweaks(parsed.tweaks, customTweaks)
        saveServersInternal(customServers, parsed.servers)
        saveTweaksInternal(customTweaks, parsed.tweaks)
        val currentPrefs = loadPreferences()
        val updatedPrefs = currentPrefs.copy(
            configVersion = effectiveVersion,
            selectedServerId = currentPrefs.selectedServerId
                .takeIf { id -> mergedServers.any { it.id == id } }
                ?: mergedServers.firstOrNull()?.id.orEmpty(),
            selectedTweakId = currentPrefs.selectedTweakId
                .takeIf { id -> mergedTweaks.any { it.id == id } }
                ?: mergedTweaks.firstOrNull()?.id.orEmpty(),
        )
        savePreferencesInternal(updatedPrefs, parsed.servers, parsed.tweaks)
        mergedServers to mergedTweaks
    }

    private fun loadEffectiveBundledConfig(): BundledConfigPayload {
        val cachedRemote = getString(KEY_REMOTE_CONFIG_JSON, "")
        if (cachedRemote.isNotBlank()) {
            val parsed = runCatching { EncryptedConfigLoader.parseConfigPayloadJson(cachedRemote) }.getOrNull()
            if (parsed != null) return parsed
        }
        return EncryptedConfigLoader.loadBundledConfig(context)
    }

    suspend fun loadPreferences(): AppPreferences = withContext(Dispatchers.IO) {
        val hasPrefsKeys = PREF_FIELD_KEYS.any { prefs.contains(it) }
        if (hasPrefsKeys) {
            val fields = PREF_FIELD_KEYS.associateWith { key -> getString(key, "") }
            return@withContext preferencesFromFieldMap(fields)
        }
        if (!prefsFile.exists()) return@withContext AppPreferences()
        val migrated = runCatching {
            val obj = JSONObject(prefsFile.readText())
            val pkgStr = obj.optJSONArray("splitTunnelDisallowedPackages")?.let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val pkg = arr.optString(i, "")
                        if (pkg.isNotBlank()) add(pkg)
                    }
                }.joinToString(",")
            } ?: obj.optString("splitTunnelDisallowedPackages", "")
            val fields = mapOf(
                PREF_SELECTED_SERVER_ID to obj.optString("selectedServerId", ""),
                PREF_SELECTED_TWEAK_ID to obj.optString("selectedTweakId", ""),
                PREF_CONFIG_VERSION to obj.optString("configVersion", "6.20"),
                PREF_REMAINING_MILLIS to obj.optString("remainingMillis", "3600000"),
                PREF_DNS_PRIMARY to obj.optString("customDnsPrimary", "1.1.1.1"),
                PREF_DNS_SECONDARY to obj.optString("customDnsSecondary", "8.8.8.8"),
                PREF_UDP_FORWARDING to obj.optString("udpForwardingEnabled", "true"),
                PREF_WAKE_LOCK to obj.optString("wakeLockEnabled", "true"),
                PREF_SPLIT_TUNNEL_PKGS to pkgStr,
                PREF_V2RAY_MUX_ENABLED to obj.optString("v2rayMuxEnabled", "false"),
                PREF_V2RAY_MUX_CONCURRENCY to obj.optString("v2rayMuxConcurrency", "8"),
                PREF_V2RAY_SNIFFING to obj.optString("v2raySniffingEnabled", "true"),
                PREF_V2RAY_ALLOW_INSECURE to obj.optString("v2rayAllowInsecure", "false"),
                PREF_V2RAY_LOCAL_SOCKS_PORT to obj.optString("v2rayLocalSocksPort", "10808"),
                PREF_V2RAY_ROUTING_MODE to obj.optString("v2rayRoutingMode", V2rayRoutingMode.BYPASS_LAN.name),
                PREF_V2RAY_DOMAIN_STRATEGY to obj.optString("v2rayDomainStrategy", "IPIfNonMatch"),
            )
            preferencesFromFieldMap(fields)
        }.getOrDefault(AppPreferences())
        savePreferencesInternal(migrated)
        migrated
    }

    suspend fun savePreferences(appPrefs: AppPreferences) = withContext(Dispatchers.IO) {
        savePreferencesInternal(appPrefs)
    }

    fun loadActiveServerFromPrefs(): ServerProfile? {
        val id = getString(SERVER_KEY_PREFIX + "id", "")
        if (id.isBlank()) return null
        val fields = SERVER_FIELD_KEYS.associateWith { key -> getString(SERVER_KEY_PREFIX + key, "") }
        return serverFromFieldMap(fields)
    }

    fun loadActiveTweakFromPrefs(): TweakProfile? {
        val id = getString(TWEAK_KEY_PREFIX + "id", "")
        if (id.isBlank()) return null
        val fields = TWEAK_FIELD_KEYS.associateWith { key -> getString(TWEAK_KEY_PREFIX + key, "") }
        return tweakFromFieldMap(fields)
    }

    suspend fun clearAllAppData(): Triple<List<ServerProfile>, List<TweakProfile>, AppPreferences> =
        withContext(Dispatchers.IO) {
            prefs.edit().clear().apply()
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
            savePreferencesInternal(defaultPrefs)
            Triple(defaultSrv, defaultTwk, defaultPrefs)
        }

    private fun normalizeServerList(input: List<ServerProfile>): List<ServerProfile> =
        input.filterNot { it.isAutoSelect }

    private fun mergeServers(
        bundled: List<ServerProfile>,
        custom: List<ServerProfile>,
    ): List<ServerProfile> {
        val customIds = custom.mapTo(HashSet()) { it.id }
        return bundled.filterNot { it.id in customIds } + custom
    }

    private fun mergeTweaks(
        bundled: List<TweakProfile>,
        custom: List<TweakProfile>,
    ): List<TweakProfile> {
        val customIds = custom.mapTo(HashSet()) { it.id }
        return bundled.filterNot { it.id in customIds } + custom
    }

    private fun savePreferencesInternal(
        appPrefs: AppPreferences,
        bundledServers: List<ServerProfile> = defaultServers(),
        bundledTweaks: List<TweakProfile> = defaultTweaks(),
    ) {
        val editor = prefs.edit()
        preferencesFieldsToMap(appPrefs).forEach { (key, value) ->
            editor.putString(key, value)
        }
        val servers = mergeServers(bundledServers, readServersFromPrefsOrEmpty())
        val tweaks = mergeTweaks(bundledTweaks, readTweaksFromPrefsOrEmpty())
        val activeServer = servers.firstOrNull { it.id == appPrefs.selectedServerId }
        val activeTweak = tweaks.firstOrNull { it.id == appPrefs.selectedTweakId }
        writeActiveServerToEditor(editor, activeServer)
        writeActiveTweakToEditor(editor, activeTweak)
        editor.apply()
    }

    private fun saveServersInternal(
        customServers: List<ServerProfile>,
        bundledServers: List<ServerProfile> = defaultServers(),
    ) {
        val array = JSONArray()
        customServers.forEach { array.put(serverToJson(it)) }
        val selectedServerId = getString(PREF_SELECTED_SERVER_ID, "")
        val activeServer = mergeServers(bundledServers, customServers).firstOrNull { it.id == selectedServerId }
        val editor = prefs.edit()
        editor.putString(KEY_SERVERS_JSON, array.toString())
        writeActiveServerToEditor(editor, activeServer)
        editor.apply()
    }

    private fun saveTweaksInternal(
        customTweaks: List<TweakProfile>,
        bundledTweaks: List<TweakProfile> = defaultTweaks(),
    ) {
        val array = JSONArray()
        customTweaks.forEach { array.put(tweakToJson(it)) }
        val selectedTweakId = getString(PREF_SELECTED_TWEAK_ID, "")
        val activeTweak = mergeTweaks(bundledTweaks, customTweaks).firstOrNull { it.id == selectedTweakId }
        val editor = prefs.edit()
        editor.putString(KEY_TWEAKS_JSON, array.toString())
        writeActiveTweakToEditor(editor, activeTweak)
        editor.apply()
    }

    private fun writeActiveServerToEditor(
        editor: SharedPreferences.Editor,
        server: ServerProfile?,
    ) {
        if (server == null) {
            SERVER_FIELD_KEYS.forEach { key -> editor.putString(SERVER_KEY_PREFIX + key, "") }
        } else {
            serverFieldsToMap(server).forEach { (key, value) ->
                editor.putString(SERVER_KEY_PREFIX + key, value)
            }
        }
    }

    private fun writeActiveTweakToEditor(
        editor: SharedPreferences.Editor,
        tweak: TweakProfile?,
    ) {
        if (tweak == null) {
            TWEAK_FIELD_KEYS.forEach { key -> editor.putString(TWEAK_KEY_PREFIX + key, "") }
        } else {
            tweakFieldsToMap(tweak).forEach { (key, value) ->
                editor.putString(TWEAK_KEY_PREFIX + key, value)
            }
        }
    }

    private fun readServersFromPrefsOrEmpty(): List<ServerProfile> {
        val raw = getString(KEY_SERVERS_JSON, "")
        if (raw.isBlank()) return emptyList()
        return runCatching { parseServersJson(raw) }.getOrDefault(emptyList())
    }

    private fun readTweaksFromPrefsOrEmpty(): List<TweakProfile> {
        val raw = getString(KEY_TWEAKS_JSON, "")
        if (raw.isBlank()) return emptyList()
        return runCatching { parseTweaksJson(raw) }.getOrDefault(emptyList())
    }

    private fun serverToJson(s: ServerProfile): JSONObject {
        val obj = JSONObject()
        serverFieldsToMap(s).forEach { (key, value) -> obj.put(key, value) }
        return obj
    }

    private fun parseServersJson(raw: String): List<ServerProfile> {
        val arr = JSONArray(raw)
        val list = mutableListOf<ServerProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val fields = SERVER_FIELD_KEYS.associateWith { key -> o.optString(key, "") }
            list += serverFromFieldMap(fields)
        }
        return list
    }

    private fun tweakToJson(t: TweakProfile): JSONObject {
        val obj = JSONObject()
        tweakFieldsToMap(t).forEach { (key, value) -> obj.put(key, value) }
        return obj
    }

    private fun parseTweaksJson(raw: String): List<TweakProfile> {
        val arr = JSONArray(raw)
        val list = mutableListOf<TweakProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val supportedProtosStr = o.optJSONArray("supportedProtocols")?.let { protosArr ->
                buildList {
                    for (j in 0 until protosArr.length()) {
                        val item = protosArr.optString(j, "")
                        if (item.isNotBlank()) add(item)
                    }
                }.joinToString(",")
            } ?: o.optString("supportedProtocols", "")
            val fields = TWEAK_FIELD_KEYS.associateWith { key ->
                when (key) {
                    "supportedProtocols" -> supportedProtosStr
                    "payloadType" -> o.optString("payloadType", "").ifBlank { o.optString("serverNeed", "") }
                    "serverNeed" -> o.optString("serverNeed", "").ifBlank { o.optString("payloadType", "") }
                    else -> o.optString(key, "")
                }
            }
            list += tweakFromFieldMap(fields)
        }
        return list
    }

    fun defaultServers(): List<ServerProfile> =
        loadEffectiveBundledConfig().servers

    fun defaultTweaks(): List<TweakProfile> =
        loadEffectiveBundledConfig().tweaks

    companion object {
        const val PREFS_NAME = "atnetvpn_prefs"
        const val KEY_SERVERS_JSON = "servers_json"
        const val KEY_TWEAKS_JSON = "tweaks_json"
        const val KEY_REMOTE_CONFIG_JSON = "remote_config_json"
        const val KEY_REMOTE_UPDATE_NOTES = "remote_update_notes"
        const val SERVER_KEY_PREFIX = "srv_"
        const val TWEAK_KEY_PREFIX = "twk_"

        const val PREF_SELECTED_SERVER_ID = "selectedServerId"
        const val PREF_SELECTED_TWEAK_ID = "selectedTweakId"
        const val PREF_CONFIG_VERSION = "configVersion"
        const val PREF_REMAINING_MILLIS = "remainingMillis"
        const val PREF_DNS_PRIMARY = "customDnsPrimary"
        const val PREF_DNS_SECONDARY = "customDnsSecondary"
        const val PREF_UDP_FORWARDING = "udpForwardingEnabled"
        const val PREF_WAKE_LOCK = "wakeLockEnabled"
        const val PREF_SPLIT_TUNNEL_PKGS = "splitTunnelDisallowedPackages"
        const val PREF_V2RAY_MUX_ENABLED = "v2rayMuxEnabled"
        const val PREF_V2RAY_MUX_CONCURRENCY = "v2rayMuxConcurrency"
        const val PREF_V2RAY_SNIFFING = "v2raySniffingEnabled"
        const val PREF_V2RAY_ALLOW_INSECURE = "v2rayAllowInsecure"
        const val PREF_V2RAY_LOCAL_SOCKS_PORT = "v2rayLocalSocksPort"
        const val PREF_V2RAY_ROUTING_MODE = "v2rayRoutingMode"
        const val PREF_V2RAY_DOMAIN_STRATEGY = "v2rayDomainStrategy"

        val PREF_FIELD_KEYS = listOf(
            PREF_SELECTED_SERVER_ID,
            PREF_SELECTED_TWEAK_ID,
            PREF_CONFIG_VERSION,
            PREF_REMAINING_MILLIS,
            PREF_DNS_PRIMARY,
            PREF_DNS_SECONDARY,
            PREF_UDP_FORWARDING,
            PREF_WAKE_LOCK,
            PREF_SPLIT_TUNNEL_PKGS,
            PREF_V2RAY_MUX_ENABLED,
            PREF_V2RAY_MUX_CONCURRENCY,
            PREF_V2RAY_SNIFFING,
            PREF_V2RAY_ALLOW_INSECURE,
            PREF_V2RAY_LOCAL_SOCKS_PORT,
            PREF_V2RAY_ROUTING_MODE,
            PREF_V2RAY_DOMAIN_STRATEGY,
        )

        val SERVER_FIELD_KEYS = listOf(
            "id",
            "name",
            "countryCode",
            "isAutoSelect",
            "isCustom",
            "protocol",
            "serverType",
            "host",
            "port",
            "tcpPort",
            "udpPort",
            "sslPort",
            "username",
            "password",
            "ovpnRawContent",
            "dnsResolver",
            "dohUrl",
            "nameserverDomain",
            "publicKey",
            "portHoppingRange",
            "hopIntervalSeconds",
            "obfsPassword",
            "upMbps",
            "downMbps",
            "allowInsecure",
            "fastOpen",
            "disableMtuDiscovery",
            "udpConfigJson",
            "v2rayRawUri",
            "v2rayFullJson",
        )

        val TWEAK_FIELD_KEYS = listOf(
            "id",
            "name",
            "networkTag",
            "tweakInfo",
            "tunnelType",
            "payloadType",
            "serverNeed",
            "useDefaultProxy",
            "targetProtocol",
            "supportedProtocols",
            "isCustom",
            "setupMode",
            "autoReplaceHeader",
            "customPayload",
            "remoteProxyHost",
            "remoteProxyPort",
            "sniHost",
            "tlsVersion",
            "wsPath",
            "wsHost",
            "v2rayType",
            "v2rayUseUri",
            "v2rayUri",
            "v2rayProtocol",
            "v2rayUuid",
            "v2rayNetwork",
            "v2rayTlsEnabled",
            "v2rayAddress",
            "v2rayPort",
            "bugDns",
            "udpUpMbps",
            "udpDownMbps",
            "udpRecvWindowConn",
        )

        internal fun preferencesFieldsToMap(p: AppPreferences): Map<String, String> = mapOf(
            PREF_SELECTED_SERVER_ID to p.selectedServerId,
            PREF_SELECTED_TWEAK_ID to p.selectedTweakId,
            PREF_CONFIG_VERSION to p.configVersion,
            PREF_REMAINING_MILLIS to p.remainingMillis.toString(),
            PREF_DNS_PRIMARY to p.customDnsPrimary,
            PREF_DNS_SECONDARY to p.customDnsSecondary,
            PREF_UDP_FORWARDING to p.udpForwardingEnabled.toString(),
            PREF_WAKE_LOCK to p.wakeLockEnabled.toString(),
            PREF_SPLIT_TUNNEL_PKGS to p.splitTunnelDisallowedPackages.joinToString(","),
            PREF_V2RAY_MUX_ENABLED to p.v2rayMuxEnabled.toString(),
            PREF_V2RAY_MUX_CONCURRENCY to p.v2rayMuxConcurrency.toString(),
            PREF_V2RAY_SNIFFING to p.v2raySniffingEnabled.toString(),
            PREF_V2RAY_ALLOW_INSECURE to p.v2rayAllowInsecure.toString(),
            PREF_V2RAY_LOCAL_SOCKS_PORT to p.v2rayLocalSocksPort.toString(),
            PREF_V2RAY_ROUTING_MODE to p.v2rayRoutingMode.name,
            PREF_V2RAY_DOMAIN_STRATEGY to p.v2rayDomainStrategy,
        )

        internal fun preferencesFromFieldMap(fields: Map<String, String>): AppPreferences {
            fun str(key: String, def: String = ""): String =
                fields[key]?.takeIf { it.isNotEmpty() } ?: def

            val pkgs = fields[PREF_SPLIT_TUNNEL_PKGS]
                .orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .toSet()
            val routingMode = runCatching {
                V2rayRoutingMode.valueOf(str(PREF_V2RAY_ROUTING_MODE, V2rayRoutingMode.BYPASS_LAN.name))
            }.getOrDefault(V2rayRoutingMode.BYPASS_LAN)

            return AppPreferences(
                selectedServerId = fields[PREF_SELECTED_SERVER_ID].orEmpty(),
                selectedTweakId = fields[PREF_SELECTED_TWEAK_ID].orEmpty(),
                configVersion = str(PREF_CONFIG_VERSION, "6.20"),
                remainingMillis = fields[PREF_REMAINING_MILLIS]?.toLongOrNull() ?: 3_600_000L,
                customDnsPrimary = str(PREF_DNS_PRIMARY, "1.1.1.1"),
                customDnsSecondary = str(PREF_DNS_SECONDARY, "8.8.8.8"),
                udpForwardingEnabled = fields[PREF_UDP_FORWARDING]?.toBooleanStrictOrNull() ?: true,
                wakeLockEnabled = fields[PREF_WAKE_LOCK]?.toBooleanStrictOrNull() ?: true,
                splitTunnelDisallowedPackages = pkgs,
                v2rayMuxEnabled = fields[PREF_V2RAY_MUX_ENABLED]?.toBooleanStrictOrNull() ?: false,
                v2rayMuxConcurrency = fields[PREF_V2RAY_MUX_CONCURRENCY]?.toIntOrNull() ?: 8,
                v2raySniffingEnabled = fields[PREF_V2RAY_SNIFFING]?.toBooleanStrictOrNull() ?: true,
                v2rayAllowInsecure = fields[PREF_V2RAY_ALLOW_INSECURE]?.toBooleanStrictOrNull() ?: false,
                v2rayLocalSocksPort = fields[PREF_V2RAY_LOCAL_SOCKS_PORT]?.toIntOrNull() ?: 10808,
                v2rayRoutingMode = routingMode,
                v2rayDomainStrategy = str(PREF_V2RAY_DOMAIN_STRATEGY, "IPIfNonMatch"),
            )
        }

        internal fun serverFieldsToMap(s: ServerProfile): Map<String, String> = mapOf(
            "id" to s.id,
            "name" to s.name,
            "countryCode" to s.countryCode,
            "isAutoSelect" to s.isAutoSelect.toString(),
            "isCustom" to s.isCustom.toString(),
            "protocol" to s.protocol.name,
            "serverType" to s.serverType,
            "host" to s.host,
            "port" to s.port.toString(),
            "tcpPort" to s.tcpPort.toString(),
            "udpPort" to s.udpPort.toString(),
            "sslPort" to s.sslPort.toString(),
            "username" to s.username,
            "password" to s.password,
            "ovpnRawContent" to s.ovpnRawContent,
            "dnsResolver" to s.dnsResolver,
            "dohUrl" to s.dohUrl,
            "nameserverDomain" to s.nameserverDomain,
            "publicKey" to s.publicKey,
            "portHoppingRange" to s.portHoppingRange,
            "hopIntervalSeconds" to s.hopIntervalSeconds.toString(),
            "obfsPassword" to s.obfsPassword,
            "upMbps" to s.upMbps.toString(),
            "downMbps" to s.downMbps.toString(),
            "allowInsecure" to s.allowInsecure.toString(),
            "fastOpen" to s.fastOpen.toString(),
            "disableMtuDiscovery" to s.disableMtuDiscovery.toString(),
            "udpConfigJson" to s.udpConfigJson,
            "v2rayRawUri" to s.v2rayRawUri,
            "v2rayFullJson" to s.v2rayFullJson,
        )

        internal fun serverFromFieldMap(fields: Map<String, String>): ServerProfile {
            fun str(key: String, def: String = ""): String =
                fields[key]?.takeIf { it.isNotEmpty() } ?: def

            val proto = runCatching {
                ProtocolType.valueOf(str("protocol", ProtocolType.HYSTERIA2.name))
            }.getOrDefault(ProtocolType.HYSTERIA2)
            val basePort = fields["port"]?.toIntOrNull() ?: proto.defaultPort

            return ServerProfile(
                id = fields["id"].orEmpty(),
                name = fields["name"].orEmpty(),
                countryCode = str("countryCode", "UN"),
                isAutoSelect = fields["isAutoSelect"]?.toBooleanStrictOrNull() ?: false,
                isCustom = fields["isCustom"]?.toBooleanStrictOrNull() ?: false,
                protocol = proto,
                serverType = str(
                    "serverType",
                    when (proto) {
                        ProtocolType.OPENVPN, ProtocolType.SSH -> "Normal Server"
                        ProtocolType.HYSTERIA2 -> "UDP TEST"
                        ProtocolType.DNSTT, ProtocolType.V2RAY -> ""
                    },
                ),
                host = fields["host"].orEmpty(),
                port = basePort,
                tcpPort = fields["tcpPort"]?.toIntOrNull() ?: basePort,
                udpPort = fields["udpPort"]?.toIntOrNull() ?: 53,
                sslPort = fields["sslPort"]?.toIntOrNull() ?: 443,
                username = fields["username"].orEmpty(),
                password = fields["password"].orEmpty(),
                ovpnRawContent = fields["ovpnRawContent"].orEmpty(),
                dnsResolver = str("dnsResolver", "8.8.8.8"),
                dohUrl = fields["dohUrl"].orEmpty(),
                nameserverDomain = fields["nameserverDomain"].orEmpty(),
                publicKey = fields["publicKey"].orEmpty(),
                portHoppingRange = fields["portHoppingRange"].orEmpty(),
                hopIntervalSeconds = (fields["hopIntervalSeconds"]?.toIntOrNull() ?: 30).coerceIn(5, 3600),
                obfsPassword = fields["obfsPassword"].orEmpty(),
                upMbps = fields["upMbps"]?.toIntOrNull() ?: 50,
                downMbps = fields["downMbps"]?.toIntOrNull() ?: 100,
                allowInsecure = fields["allowInsecure"]?.toBooleanStrictOrNull() ?: true,
                fastOpen = fields["fastOpen"]?.toBooleanStrictOrNull() ?: false,
                disableMtuDiscovery = fields["disableMtuDiscovery"]?.toBooleanStrictOrNull() ?: false,
                udpConfigJson = fields["udpConfigJson"].orEmpty(),
                v2rayRawUri = fields["v2rayRawUri"].orEmpty(),
                v2rayFullJson = fields["v2rayFullJson"].orEmpty(),
            )
        }

        internal fun tweakFieldsToMap(t: TweakProfile): Map<String, String> = mapOf(
            "id" to t.id,
            "name" to t.name,
            "networkTag" to t.networkTag,
            "tweakInfo" to t.tweakInfo,
            "tunnelType" to t.tunnelType,
            "payloadType" to t.effectivePayloadType(),
            "serverNeed" to t.effectivePayloadType(),
            "useDefaultProxy" to t.useDefaultProxy.toString(),
            "targetProtocol" to (t.targetProtocol?.name ?: ""),
            "supportedProtocols" to t.supportedProtocols.joinToString(",") { it.name },
            "isCustom" to t.isCustom.toString(),
            "setupMode" to t.setupMode.name,
            "autoReplaceHeader" to t.autoReplaceHeader.toString(),
            "customPayload" to t.customPayload,
            "remoteProxyHost" to t.remoteProxyHost,
            "remoteProxyPort" to t.remoteProxyPort.toString(),
            "sniHost" to t.sniHost,
            "tlsVersion" to t.tlsVersion,
            "wsPath" to t.wsPath,
            "wsHost" to t.wsHost,
            "v2rayType" to t.v2rayType,
            "v2rayUseUri" to t.v2rayUseUri.toString(),
            "v2rayUri" to t.v2rayUri,
            "v2rayProtocol" to t.v2rayProtocol,
            "v2rayUuid" to t.v2rayUuid,
            "v2rayNetwork" to t.v2rayNetwork,
            "v2rayTlsEnabled" to t.v2rayTlsEnabled.toString(),
            "v2rayAddress" to t.v2rayAddress,
            "v2rayPort" to t.v2rayPort.toString(),
            "bugDns" to t.bugDns,
            "udpUpMbps" to (t.udpUpMbps?.toString() ?: ""),
            "udpDownMbps" to (t.udpDownMbps?.toString() ?: ""),
            "udpRecvWindowConn" to (t.udpRecvWindowConn?.toString() ?: ""),
        )

        internal fun tweakFromFieldMap(fields: Map<String, String>): TweakProfile {
            fun str(key: String, def: String = ""): String =
                fields[key]?.takeIf { it.isNotEmpty() } ?: def

            val protos = fields["supportedProtocols"]
                .orEmpty()
                .split(',')
                .mapNotNull { token ->
                    val clean = token.trim()
                    if (clean.isEmpty()) null else runCatching { ProtocolType.valueOf(clean) }.getOrNull()
                }
                .ifEmpty { ProtocolType.entries }
            val mode = runCatching {
                SetupMode.valueOf(str("setupMode", SetupMode.DIRECT.name))
            }.getOrDefault(SetupMode.DIRECT)
            val targetProto = fields["targetProtocol"]
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { ProtocolType.valueOf(it.trim()) }.getOrNull() }

            val resolvedPayloadType = fields["payloadType"]?.takeIf { it.isNotBlank() }
                ?: fields["serverNeed"]?.takeIf { it.isNotBlank() }
                ?: "Normal Server"

            return TweakProfile(
                id = fields["id"].orEmpty(),
                name = fields["name"].orEmpty(),
                networkTag = str("networkTag", "Universal"),
                tweakInfo = fields["tweakInfo"].orEmpty(),
                tunnelType = str("tunnelType", "Http/Ws Proxy"),
                serverNeed = resolvedPayloadType,
                payloadType = resolvedPayloadType,
                useDefaultProxy = fields["useDefaultProxy"]?.toBooleanStrictOrNull() ?: false,
                targetProtocol = targetProto,
                supportedProtocols = protos,
                isCustom = fields["isCustom"]?.toBooleanStrictOrNull() ?: false,
                setupMode = mode,
                autoReplaceHeader = fields["autoReplaceHeader"]?.toBooleanStrictOrNull() ?: true,
                customPayload = fields["customPayload"].orEmpty(),
                remoteProxyHost = fields["remoteProxyHost"].orEmpty(),
                remoteProxyPort = fields["remoteProxyPort"]?.toIntOrNull() ?: 80,
                sniHost = fields["sniHost"].orEmpty(),
                tlsVersion = fields["tlsVersion"]?.takeIf { it.isNotBlank() } ?: TlsVersionOption.TLS_V1_2.displayName,
                wsPath = str("wsPath", "/"),
                wsHost = fields["wsHost"].orEmpty(),
                v2rayType = fields["v2rayType"]?.takeIf { it.isNotBlank() } ?: V2rayTypeOption.V2RAY_URL.displayName,
                v2rayUseUri = fields["v2rayUseUri"]?.toBooleanStrictOrNull() ?: false,
                v2rayUri = fields["v2rayUri"].orEmpty(),
                v2rayProtocol = fields["v2rayProtocol"]?.takeIf { it.isNotBlank() } ?: V2rayProtocolOption.VLESS.protocolKey,
                v2rayUuid = fields["v2rayUuid"].orEmpty(),
                v2rayNetwork = str("v2rayNetwork", "Websocket"),
                v2rayTlsEnabled = fields["v2rayTlsEnabled"]?.toBooleanStrictOrNull() ?: true,
                v2rayAddress = str("v2rayAddress", "[host]"),
                v2rayPort = fields["v2rayPort"]?.toIntOrNull() ?: 443,
                bugDns = fields["bugDns"].orEmpty(),
                udpUpMbps = fields["udpUpMbps"]?.toIntOrNull()?.takeIf { it > 0 },
                udpDownMbps = fields["udpDownMbps"]?.toIntOrNull()?.takeIf { it > 0 },
                udpRecvWindowConn = fields["udpRecvWindowConn"]?.toLongOrNull()?.takeIf { it > 0L },
            )
        }
    }
}
