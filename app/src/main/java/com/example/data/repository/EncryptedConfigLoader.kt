package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.ServerProfile
import com.example.data.model.TweakProfile
import com.technore.tunnel.utils.AESHelper
import org.json.JSONArray
import org.json.JSONObject

data class BundledConfigPayload(
    val configVersion: String = "6.20",
    val servers: List<ServerProfile> = emptyList(),
    val tweaks: List<TweakProfile> = emptyList(),
)

/**
 * Loads the bundled configuration stored in `app/src/main/res/raw/servers.json`.
 * Supports plaintext JSON directly as well as [AESHelper]-encrypted Base64 ciphertext
 * (AES-256-CBC / PKCS7Padding, SHA-256 derived key, Base64 NO_WRAP).
 */
object EncryptedConfigLoader {

    /**
     * Passphrase used when `res/raw/servers.json` contains AESHelper-encrypted ciphertext.
     * Replace this value and encrypt with `AESHelper.encrypt(...)` when publishing
     * an encrypted configuration bundle.
     */
    const val DEFAULT_CONFIG_PASSWORD = "janjanyx"

    fun readRawEncryptedText(context: Context): String {
        return runCatching {
            context.resources.openRawResource(R.raw.servers).bufferedReader(Charsets.UTF_8).use {
                it.readText().trim()
            }
        }.getOrDefault("")
    }

    fun decryptConfigJson(
        encryptedBase64: String,
        password: String = DEFAULT_CONFIG_PASSWORD,
    ): String {
        val clean = encryptedBase64.trim()
        if (clean.isEmpty()) return ""
        return AESHelper.decrypt(password, clean)
    }

    fun encryptConfigJson(
        plainJson: String,
        password: String = DEFAULT_CONFIG_PASSWORD,
    ): String = AESHelper.encrypt(password, plainJson)

    fun loadBundledConfig(
        context: Context,
        password: String = DEFAULT_CONFIG_PASSWORD,
    ): BundledConfigPayload {
        val rawContent = readRawEncryptedText(context)
        if (rawContent.isBlank()) return BundledConfigPayload()
        return runCatching {
            val trimmed = rawContent.trim()
            val plainJson = if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                trimmed
            } else {
                decryptConfigJson(trimmed, password)
            }
            parseConfigPayloadJson(plainJson)
        }.getOrDefault(BundledConfigPayload())
    }

    internal fun parseConfigPayloadJson(rawJson: String): BundledConfigPayload {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) return BundledConfigPayload()
        val obj = JSONObject(trimmed)
        val version = sequenceOf("configVersion", "version", "Version", "config_version", "ver", "releaseVersion")
            .map { obj.optString(it, "").trim() }
            .firstOrNull { it.isNotBlank() }
            ?: "6.20"
        val servers = parseServersArray(
            obj.optJSONArray("servers") ?: obj.optJSONArray("Servers"),
        )
        val tweaks = parseTweaksArray(
            obj.optJSONArray("tweaks")
                ?: obj.optJSONArray("payloads")
                ?: obj.optJSONArray("Payloads")
                ?: obj.optJSONArray("Tweaks"),
        )
        return BundledConfigPayload(
            configVersion = version,
            servers = servers,
            tweaks = tweaks,
        )
    }

    private fun parseServersArray(arr: JSONArray?): List<ServerProfile> {
        if (arr == null) return emptyList()
        val list = mutableListOf<ServerProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val fields = ConfigRepository.SERVER_FIELD_KEYS.associateWith { key -> o.optString(key, "") }
            val srv = ConfigRepository.serverFromFieldMap(fields)
            if (srv.id.isNotBlank() && !srv.isAutoSelect) {
                list += srv.copy(isCustom = false)
            }
        }
        return list
    }

    private fun parseTweaksArray(arr: JSONArray?): List<TweakProfile> {
        if (arr == null) return emptyList()
        val list = mutableListOf<TweakProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val supportedProtosStr = o.optJSONArray("supportedProtocols")?.let { protosArr ->
                buildList {
                    for (j in 0 until protosArr.length()) {
                        val item = protosArr.optString(j, "")
                        if (item.isNotBlank()) add(item)
                    }
                }.joinToString(",")
            } ?: o.optString("supportedProtocols", "")
            val fields = ConfigRepository.TWEAK_FIELD_KEYS.associateWith { key ->
                when (key) {
                    "supportedProtocols" -> supportedProtosStr
                    "payloadType" -> o.optString("payloadType", "").ifBlank { o.optString("serverNeed", "") }
                    "serverNeed" -> o.optString("serverNeed", "").ifBlank { o.optString("payloadType", "") }
                    else -> o.optString(key, "")
                }
            }
            val twk = ConfigRepository.tweakFromFieldMap(fields)
            if (twk.id.isNotBlank()) {
                list += twk.copy(isCustom = false)
            }
        }
        return list
    }
}
