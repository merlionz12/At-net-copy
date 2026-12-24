package com.example.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

sealed class RemoteUpdateResult {
    data class Updated(
        val newVersion: String,
        val previousVersion: String,
        val payload: BundledConfigPayload,
        val rawJson: String,
        val notes: String = "",
    ) : RemoteUpdateResult()

    data class UpToDate(
        val currentVersion: String,
    ) : RemoteUpdateResult()

    data class Failed(
        val reason: String,
    ) : RemoteUpdateResult()
}

/**
 * Checks GitHub for a newer Server & Payload configuration version using [DEFAULT_UPDATER_URL].
 * Supports both plaintext JSON and AESHelper-encrypted Base64 payloads, as well as either:
 * - A full config bundle directly inside `version1` (`configVersion`/`version`, `servers`, `tweaks`/`payloads`)
 * - A manifest containing `configVersion`/`version` plus a `configUrl`/`url`/`serversUrl` link to fetch.
 */
object RemoteConfigUpdater {

    const val DEFAULT_UPDATER_URL =
        "https://raw.githubusercontent.com/Jcacanog12/Config-Updater/refs/heads/main/version1"

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000

    suspend fun checkAndFetchUpdate(
        currentVersion: String,
        hasCachedRemoteConfig: Boolean,
        updaterUrl: String = DEFAULT_UPDATER_URL,
        password: String = EncryptedConfigLoader.DEFAULT_CONFIG_PASSWORD,
        forceCheckBundle: Boolean = false,
    ): RemoteUpdateResult = withContext(Dispatchers.IO) {
        try {
            val rawRemote = fetchText(updaterUrl)
            if (rawRemote.isBlank()) {
                return@withContext RemoteUpdateResult.Failed("Remote updater response is empty")
            }

            val decodedManifest = decodePayload(rawRemote, password).trim()
            if (decodedManifest.isBlank()) {
                return@withContext RemoteUpdateResult.Failed("Could not decode remote updater content")
            }

            val manifestJson = JSONObject(decodedManifest)
            val remoteVersion = extractVersion(manifestJson)
            val notes = extractNotes(manifestJson)
            val isNewer = remoteVersion.isNotBlank() && isNewerVersion(remoteVersion, currentVersion)

            val hasInlineEntries = manifestJson.has("servers") ||
                manifestJson.has("Servers") ||
                manifestJson.has("tweaks") ||
                manifestJson.has("Tweaks") ||
                manifestJson.has("payloads") ||
                manifestJson.has("Payloads")

            val linkedConfigUrl = extractConfigUrl(manifestJson)

            if (!isNewer && hasCachedRemoteConfig && !forceCheckBundle) {
                return@withContext RemoteUpdateResult.UpToDate(currentVersion)
            }

            val bundleJsonText = when {
                hasInlineEntries -> decodedManifest
                linkedConfigUrl.isNotBlank() -> {
                    val rawLinked = fetchText(linkedConfigUrl)
                    if (rawLinked.isBlank()) {
                        return@withContext RemoteUpdateResult.Failed("Linked config file is empty")
                    }
                    decodePayload(rawLinked, password).trim()
                }
                else -> {
                    if (isNewer) {
                        return@withContext RemoteUpdateResult.Failed(
                            "New version ($remoteVersion) detected, but no servers/payloads bundle was found",
                        )
                    }
                    return@withContext RemoteUpdateResult.UpToDate(currentVersion)
                }
            }

            val parsedBundle = EncryptedConfigLoader.parseConfigPayloadJson(bundleJsonText)
            val effectiveVersion = remoteVersion.ifBlank { parsedBundle.configVersion }
            val normalizedBundle = parsedBundle.copy(configVersion = effectiveVersion)

            val versionActuallyNewer = isNewerVersion(effectiveVersion, currentVersion)
            val shouldApply = versionActuallyNewer ||
                (!hasCachedRemoteConfig && (normalizedBundle.servers.isNotEmpty() || normalizedBundle.tweaks.isNotEmpty())) ||
                (forceCheckBundle && !isOlderVersion(effectiveVersion, currentVersion) &&
                    (normalizedBundle.servers.isNotEmpty() || normalizedBundle.tweaks.isNotEmpty()))

            if (!shouldApply) {
                return@withContext RemoteUpdateResult.UpToDate(currentVersion)
            }

            RemoteUpdateResult.Updated(
                newVersion = effectiveVersion,
                previousVersion = currentVersion,
                payload = normalizedBundle,
                rawJson = bundleJsonText,
                notes = notes,
            )
        } catch (t: Throwable) {
            RemoteUpdateResult.Failed(t.message?.takeIf { it.isNotBlank() } ?: "Unable to reach GitHub updater")
        }
    }

    internal fun decodePayload(
        rawBody: String,
        password: String = EncryptedConfigLoader.DEFAULT_CONFIG_PASSWORD,
    ): String {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            trimmed
        } else {
            EncryptedConfigLoader.decryptConfigJson(trimmed, password)
        }
    }

    internal fun extractVersion(obj: JSONObject): String =
        sequenceOf("configVersion", "version", "Version", "config_version", "ver", "releaseVersion")
            .map { obj.optString(it, "").trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()

    internal fun extractNotes(obj: JSONObject): String =
        sequenceOf("notes", "updateNotes", "changelog", "releaseNotes", "message")
            .map { obj.optString(it, "").trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()

    internal fun extractConfigUrl(obj: JSONObject): String =
        sequenceOf("configUrl", "config_url", "serversUrl", "servers_url", "url", "link")
            .map { obj.optString(it, "").trim() }
            .firstOrNull { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            .orEmpty()

    internal fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
        val remote = remoteVersion.trim().removePrefix("v").removePrefix("V").trim()
        val current = currentVersion.trim().removePrefix("v").removePrefix("V").trim()
        if (remote.isEmpty() || remote.equals(current, ignoreCase = true)) return false
        if (current.isEmpty()) return true

        val rParts = remote.split('.', '-', '_').filter { it.isNotBlank() }
        val cParts = current.split('.', '-', '_').filter { it.isNotBlank() }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val rTok = rParts.getOrNull(i) ?: "0"
            val cTok = cParts.getOrNull(i) ?: "0"
            val rNum = rTok.toLongOrNull()
            val cNum = cTok.toLongOrNull()
            if (rNum != null && cNum != null) {
                if (rNum != cNum) return rNum > cNum
            } else if (!rTok.equals(cTok, ignoreCase = true)) {
                return rTok.compareTo(cTok, ignoreCase = true) > 0
            }
        }
        return false
    }

    private fun isOlderVersion(remoteVersion: String, currentVersion: String): Boolean {
        if (remoteVersion.trim().equals(currentVersion.trim(), ignoreCase = true)) return false
        return isNewerVersion(currentVersion, remoteVersion)
    }

    private fun fetchText(urlString: String): String {
        val separator = if ('?' in urlString) "&" else "?"
        val cacheBusted = "$urlString${separator}_t=${System.currentTimeMillis()}"
        val connection = (URL(cacheBusted).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            instanceFollowRedirects = true
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Pragma", "no-cache")
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("User-Agent", "AtNetVPN-ConfigUpdater/1.0")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("GitHub returned HTTP $code")
            }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
