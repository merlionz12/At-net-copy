package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Persists in-progress Add Server and Custom Payload/Tweak form fields using
 * SharedPreferences (`prefs`), `getString`, `putString`, and `JSONObject.optString`.
 */
class FormDraftPrefs(context: Context) {

    val prefs: SharedPreferences =
        context.getSharedPreferences(ConfigRepository.PREFS_NAME, Context.MODE_PRIVATE)

    fun getString(key: String, default: String = ""): String =
        prefs.getString(key, default) ?: default

    fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    fun loadServerDraft(): Map<String, String> {
        val jsonObj = runCatching {
            val raw = getString(KEY_SERVER_DRAFT_JSON, "")
            if (raw.isNotBlank()) JSONObject(raw) else null
        }.getOrNull()

        return SERVER_DRAFT_KEYS.associateWith { key ->
            val prefKey = SERVER_DRAFT_PREFIX + key
            if (prefs.contains(prefKey)) {
                getString(prefKey, "")
            } else {
                jsonObj?.optString(key, "").orEmpty()
            }
        }
    }

    fun saveServerDraftField(key: String, value: String) {
        if (key !in SERVER_DRAFT_KEYS) return
        val editor = prefs.edit()
        editor.putString(SERVER_DRAFT_PREFIX + key, value)
        val merged = loadServerDraft().toMutableMap()
        merged[key] = value
        editor.putString(KEY_SERVER_DRAFT_JSON, mapToJson(merged).toString())
        editor.apply()
    }

    fun saveServerDraft(fields: Map<String, String>) {
        val sanitized = SERVER_DRAFT_KEYS.associateWith { key -> fields[key].orEmpty() }
        val editor = prefs.edit()
        sanitized.forEach { (key, value) ->
            editor.putString(SERVER_DRAFT_PREFIX + key, value)
        }
        editor.putString(KEY_SERVER_DRAFT_JSON, mapToJson(sanitized).toString())
        editor.apply()
    }

    fun clearServerDraft() {
        val editor = prefs.edit()
        SERVER_DRAFT_KEYS.forEach { key ->
            editor.remove(SERVER_DRAFT_PREFIX + key)
        }
        editor.remove(KEY_SERVER_DRAFT_JSON)
        editor.apply()
    }

    fun loadTweakDraft(): Map<String, String> {
        val jsonObj = runCatching {
            val raw = getString(KEY_TWEAK_DRAFT_JSON, "")
            if (raw.isNotBlank()) JSONObject(raw) else null
        }.getOrNull()

        return TWEAK_DRAFT_KEYS.associateWith { key ->
            val prefKey = TWEAK_DRAFT_PREFIX + key
            if (prefs.contains(prefKey)) {
                getString(prefKey, "")
            } else {
                jsonObj?.optString(key, "").orEmpty()
            }
        }
    }

    fun saveTweakDraftField(key: String, value: String) {
        if (key !in TWEAK_DRAFT_KEYS) return
        val editor = prefs.edit()
        editor.putString(TWEAK_DRAFT_PREFIX + key, value)
        val merged = loadTweakDraft().toMutableMap()
        merged[key] = value
        editor.putString(KEY_TWEAK_DRAFT_JSON, mapToJson(merged).toString())
        editor.apply()
    }

    fun saveTweakDraft(fields: Map<String, String>) {
        val sanitized = TWEAK_DRAFT_KEYS.associateWith { key -> fields[key].orEmpty() }
        val editor = prefs.edit()
        sanitized.forEach { (key, value) ->
            editor.putString(TWEAK_DRAFT_PREFIX + key, value)
        }
        editor.putString(KEY_TWEAK_DRAFT_JSON, mapToJson(sanitized).toString())
        editor.apply()
    }

    fun clearTweakDraft() {
        val editor = prefs.edit()
        TWEAK_DRAFT_KEYS.forEach { key ->
            editor.remove(TWEAK_DRAFT_PREFIX + key)
        }
        editor.remove(KEY_TWEAK_DRAFT_JSON)
        editor.apply()
    }

    fun loadServerType(default: String = "Normal Server"): String {
        val jsonObj = runCatching {
            val raw = getString(KEY_SERVER_DRAFT_JSON, "")
            if (raw.isNotBlank()) JSONObject(raw) else null
        }.getOrNull()
        val prefKey = SERVER_DRAFT_PREFIX + SRV_SERVER_TYPE
        val resolved = if (prefs.contains(prefKey)) {
            getString(prefKey, "")
        } else {
            jsonObj?.optString(SRV_SERVER_TYPE, "").orEmpty()
        }
        return resolved.ifBlank { default }
    }

    fun saveServerType(serverType: String) {
        putString(KEY_ACTIVE_SERVER_TYPE_FILTER, serverType)
        saveServerDraftField(SRV_SERVER_TYPE, serverType)
    }

    fun loadActiveServerTypeFilter(default: String = "Normal Server"): String {
        val fromFilter = getString(KEY_ACTIVE_SERVER_TYPE_FILTER, "")
        if (fromFilter.isNotBlank()) return fromFilter
        val jsonObj = runCatching {
            val raw = getString(ConfigRepository.KEY_TWEAKS_JSON, "")
            if (raw.isNotBlank()) JSONObject(getString(KEY_TWEAK_DRAFT_JSON, "{}")) else null
        }.getOrNull()
        return jsonObj?.optString(TWK_PAYLOAD_TYPE, "").orEmpty().ifBlank { default }
    }

    fun saveActiveServerTypeFilter(serverType: String) {
        putString(KEY_ACTIVE_SERVER_TYPE_FILTER, serverType)
    }

    fun loadPayloadType(default: String = "Normal Server"): String {
        val jsonObj = runCatching {
            val raw = getString(KEY_TWEAK_DRAFT_JSON, "")
            if (raw.isNotBlank()) JSONObject(raw) else null
        }.getOrNull()
        val prefKey = TWEAK_DRAFT_PREFIX + TWK_PAYLOAD_TYPE
        val legacyKey = TWEAK_DRAFT_PREFIX + TWK_SERVER_NEED
        val resolved = when {
            prefs.contains(prefKey) -> getString(prefKey, "")
            jsonObj != null && jsonObj.has(TWK_PAYLOAD_TYPE) -> jsonObj.optString(TWK_PAYLOAD_TYPE, "")
            prefs.contains(legacyKey) -> getString(legacyKey, "")
            else -> jsonObj?.optString(TWK_SERVER_NEED, "").orEmpty()
        }
        return resolved.ifBlank { default }
    }

    fun savePayloadType(payloadType: String) {
        putString(KEY_ACTIVE_SERVER_TYPE_FILTER, payloadType)
        saveTweakDraftField(TWK_PAYLOAD_TYPE, payloadType)
        saveTweakDraftField(TWK_SERVER_NEED, payloadType)
    }

    companion object {
        const val SERVER_DRAFT_PREFIX = "draft_srv_"
        const val TWEAK_DRAFT_PREFIX = "draft_twk_"
        const val KEY_SERVER_DRAFT_JSON = "draft_server_json"
        const val KEY_TWEAK_DRAFT_JSON = "draft_tweak_json"
        const val KEY_ACTIVE_SERVER_TYPE_FILTER = "active_server_type_filter"

        // All Add Server fields across SSH, DNSTT, UDP Hysteria, and OpenVPN
        const val SRV_PROTOCOL = "protocol"
        const val SRV_NAME = "serverName"
        const val SRV_SUBNAME = "subname"
        const val SRV_SERVER_TYPE = "serverType"
        const val SRV_HOST = "serverHost"
        const val SRV_USERNAME = "username"
        const val SRV_PASSWORD = "password"
        const val SRV_SSH_PORT = "sshPort"
        const val SRV_SSL_PORT = "sslPort"
        const val SRV_TCP_PORT = "tcpPort"
        const val SRV_UDP_PORT = "udpPort"
        const val SRV_OVPN_RAW = "ovpnRawContent"
        const val SRV_DNSTT_NS_HOST = "slowDnsNsHost"
        const val SRV_DNSTT_KEY = "slowDnsKey"
        const val SRV_UDP_DNS = "udpDns"
        const val SRV_DOH_URL = "dohUrl"
        const val SRV_OBFS = "obfs"
        const val SRV_UDP_CONFIG_JSON = "udpConfigJson"

        val SERVER_DRAFT_KEYS = listOf(
            SRV_PROTOCOL,
            SRV_NAME,
            SRV_SUBNAME,
            SRV_SERVER_TYPE,
            SRV_HOST,
            SRV_USERNAME,
            SRV_PASSWORD,
            SRV_SSH_PORT,
            SRV_SSL_PORT,
            SRV_TCP_PORT,
            SRV_UDP_PORT,
            SRV_OVPN_RAW,
            SRV_DNSTT_NS_HOST,
            SRV_DNSTT_KEY,
            SRV_UDP_DNS,
            SRV_DOH_URL,
            SRV_OBFS,
            SRV_UDP_CONFIG_JSON,
        )

        // All Custom Setup • Payload / Tweaks fields across OpenVPN, SSH, UDP, Slow DNS, and V2Ray
        const val TWK_PROTOCOL = "protocol"
        const val TWK_NAME = "networkName"
        const val TWK_INFO = "networkInfo"
        const val TWK_TUNNEL_MODE = "tunnelMode"
        const val TWK_PAYLOAD_TYPE = "payloadType"
        const val TWK_SERVER_NEED = "serverNeed"
        const val TWK_PROXY_PORT = "proxyPort"
        const val TWK_USE_DEFAULT_PROXY = "useDefaultProxy"
        const val TWK_CUSTOM_PROXY = "customProxy"
        const val TWK_PAYLOAD = "payload"
        const val TWK_AUTO_REPLACE_HEADER = "autoReplaceHeader"
        const val TWK_SNI_HOST = "sniHost"
        const val TWK_TLS_VERSION = "tlsVersion"
        const val TWK_UDP_UP_MBPS = "uploadMbps"
        const val TWK_UDP_DOWN_MBPS = "downloadMbps"
        const val TWK_UDP_RECV_WINDOW = "recvWindowConn"
        const val TWK_BUG_DNS = "bugDns"
        const val TWK_V2RAY_TYPE = "v2rayType"
        const val TWK_V2RAY_USE_URI = "v2rayUseUri"
        const val TWK_V2RAY_URI = "v2rayUri"
        const val TWK_V2RAY_PROTOCOL = "v2rayProtocol"
        const val TWK_V2RAY_NETWORK = "v2rayNetwork"
        const val TWK_V2RAY_UUID = "v2rayUuid"
        const val TWK_V2RAY_ADDRESS = "v2rayAddress"
        const val TWK_V2RAY_PORT = "v2rayPort"
        const val TWK_V2RAY_HOST = "v2rayHost"
        const val TWK_V2RAY_PATH = "v2rayPath"
        const val TWK_V2RAY_TLS_ENABLED = "v2rayTlsEnabled"
        const val TWK_V2RAY_SNI = "v2raySni"

        val TWEAK_DRAFT_KEYS = listOf(
            TWK_PROTOCOL,
            TWK_NAME,
            TWK_INFO,
            TWK_TUNNEL_MODE,
            TWK_PAYLOAD_TYPE,
            TWK_SERVER_NEED,
            TWK_PROXY_PORT,
            TWK_USE_DEFAULT_PROXY,
            TWK_CUSTOM_PROXY,
            TWK_PAYLOAD,
            TWK_AUTO_REPLACE_HEADER,
            TWK_SNI_HOST,
            TWK_TLS_VERSION,
            TWK_UDP_UP_MBPS,
            TWK_UDP_DOWN_MBPS,
            TWK_UDP_RECV_WINDOW,
            TWK_BUG_DNS,
            TWK_V2RAY_TYPE,
            TWK_V2RAY_USE_URI,
            TWK_V2RAY_URI,
            TWK_V2RAY_PROTOCOL,
            TWK_V2RAY_NETWORK,
            TWK_V2RAY_UUID,
            TWK_V2RAY_ADDRESS,
            TWK_V2RAY_PORT,
            TWK_V2RAY_HOST,
            TWK_V2RAY_PATH,
            TWK_V2RAY_TLS_ENABLED,
            TWK_V2RAY_SNI,
        )

        internal fun mapToJson(fields: Map<String, String>): JSONObject {
            val obj = JSONObject()
            fields.forEach { (key, value) -> obj.put(key, value) }
            return obj
        }

        internal fun parseDraftMapFromJson(
            rawJson: String,
            keys: List<String>,
        ): Map<String, String> {
            val obj = JSONObject(rawJson)
            return keys.associateWith { key -> obj.optString(key, "") }
        }
    }
}
