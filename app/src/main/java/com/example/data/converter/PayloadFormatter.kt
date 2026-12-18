package com.example.data.converter

import com.example.data.model.ServerProfile
import com.example.data.model.TweakProfile
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * Payload & SNI injector formatter modeled after TRP Tunnel's InjectorService + AESHelper.
 * Supports:
 * - [split], [split_instant], [instant_split] (0ms flush split)
 * - [split_delay], [delay_split] (1500ms delayed split)
 * - [rotate=...], [rotate], [rotation], [repeat], [random]
 * - [cr*N], [lf*N], [crlf*N], [lfcr*N] repeaters
 * - [host], [port], [host_port], [protocol], [method], [ua], [proxy], [rlb], [raw], [real_raw], [netdata]
 * - [sni], [ws_host], [ws_path], [crlf], [lfcr], [cr], [lf], \r, \n
 */
object PayloadFormatter {

    data class PayloadSegment(
        val bytes: ByteArray,
        val delayAfterMs: Long = 0L,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is PayloadSegment) return false
            return delayAfterMs == other.delayAfterMs && bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int {
            var result = bytes.contentHashCode()
            result = 31 * result + delayAfterMs.hashCode()
            return result
        }
    }

    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private const val SPLIT_DELAY_MS = 1500L

    private val INLINE_ROTATE_REGEX = Regex("\\[rotate=([^\\]]+)]")
    private val REPEAT_CR_REGEX = Regex("\\[cr\\*(\\d+)]", RegexOption.IGNORE_CASE)
    private val REPEAT_LF_REGEX = Regex("\\[lf\\*(\\d+)]", RegexOption.IGNORE_CASE)
    private val REPEAT_CRLF_REGEX = Regex("\\[crlf\\*(\\d+)]", RegexOption.IGNORE_CASE)
    private val REPEAT_LFCR_REGEX = Regex("\\[lfcr\\*(\\d+)]", RegexOption.IGNORE_CASE)

    private val rotateCounter = AtomicInteger(0)
    private val repeatCounter = AtomicInteger(0)

    fun resolveSniRotation(rawSni: String, fallbackHost: String): String {
        val trimmed = rawSni.trim().replace("[host]", fallbackHost)
        if (trimmed.isBlank()) return fallbackHost
        val step = rotateCounter.getAndIncrement()
        val resolved = when {
            trimmed.contains("[rotate=") -> parseInlineRotation(trimmed, step)
            trimmed.contains(";") -> {
                val options = trimmed.split(';').map { it.trim() }.filter { it.isNotEmpty() }
                if (options.isNotEmpty()) options[Math.floorMod(step, options.size)] else fallbackHost
            }
            else -> trimmed
        }
        return resolved.ifBlank { fallbackHost }
    }

    fun formatPayloadSegments(
        template: String,
        server: ServerProfile,
        tweak: TweakProfile,
    ): List<ByteArray> = formatPayloadActions(template, server, tweak).map { it.bytes }

    fun formatPayloadActions(
        template: String,
        server: ServerProfile,
        tweak: TweakProfile,
        requestLine: String = "",
        fullRequest: String = "",
    ): List<PayloadSegment> {
        val cleanServerHost = server.parseHostCandidates().firstOrNull()?.first?.ifBlank { server.host } ?: server.host
        val effectivePort = if (server.tcpPort > 0) server.tcpPort else server.port.takeIf { it > 0 } ?: 443
        val defaultRawLine = "CONNECT $cleanServerHost:$effectivePort HTTP/1.1"
        val effectiveRawLine = requestLine.trim().ifBlank { defaultRawLine }
        val effectiveFullRaw = fullRequest.ifBlank { "$effectiveRawLine\r\n\r\n" }
        val parsedMethod = effectiveRawLine.split(Regex("\\s+")).firstOrNull().orEmpty().ifBlank { "CONNECT" }
        val parsedProtocol = effectiveRawLine.split(Regex("\\s+")).getOrNull(2).orEmpty().ifBlank { "HTTP/1.1" }

        val rawTemplate = template.ifBlank {
            "CONNECT [host_port] HTTP/1.1[crlf]Host: ${tweak.sniHost.ifBlank { cleanServerHost }}[crlf]Connection: Keep-Alive[crlf][crlf]"
        }

        val step = rotateCounter.getAndIncrement()
        var selected = parseInlineRotation(rawTemplate, step)

        if (selected.contains("[random]")) {
            val parts = selected.split("[random]")
            selected = parts[Random.nextInt(parts.size)]
        }
        if (selected.contains("[repeat]")) {
            val parts = selected.split("[repeat]")
            val idx = Math.floorMod(repeatCounter.getAndIncrement(), parts.size)
            selected = parts[idx]
        }
        if (selected.contains("[rotate]")) {
            val parts = selected.split("[rotate]")
            selected = parts[Math.floorMod(step, parts.size)]
        }
        if (selected.contains("[rotation]")) {
            val parts = selected.split("[rotation]")
            selected = parts[Math.floorMod(step, parts.size)]
        }

        val rawProxyHost = if (tweak.useDefaultProxy || tweak.remoteProxyHost.isBlank()) {
            cleanServerHost
        } else {
            tweak.remoteProxyHost.trim().substringBefore(':').replace("[host]", cleanServerHost)
        }
        val sniHost = resolveSniRotation(tweak.sniHost, cleanServerHost)
        val wsHost = tweak.wsHost.trim().replace("[host]", cleanServerHost).ifBlank { sniHost }

        var expanded = selected
            .replace("[sni]", sniHost)
            .replace("[ws_host]", wsHost)
            .replace("[ws_path]", tweak.wsPath.ifBlank { "/" })
            .replace("[proxy]", "$rawProxyHost:${tweak.remoteProxyPort}")
            .replace("[rlb]", cleanServerHost)
            .replace("[real_raw]", effectiveFullRaw)
            .replace("[raw]", if (requestLine.isNotBlank()) effectiveRawLine else "$effectiveRawLine\r\n\r\n")
            .replace("[netdata]", "$effectiveRawLine\r\n\r\n")
            .replace("[method]", parsedMethod)
            .replace("[host_port]", "$cleanServerHost:$effectivePort")
            .replace("[host]", cleanServerHost)
            .replace("[port]", effectivePort.toString())
            .replace("[protocol]", parsedProtocol)
            .replace("[ua]", DEFAULT_USER_AGENT)

        expanded = expandRepeaters(expanded)
            .replace("[crlf]", "\r\n")
            .replace("[lfcr]", "\n\r")
            .replace("[lf]", "\n")
            .replace("[cr]", "\r")
            .replace("\\r", "\r")
            .replace("\\n", "\n")

        val output = mutableListOf<PayloadSegment>()
        when {
            expanded.contains("[split_delay]") -> {
                emitSplitChunks(expanded.split("[split_delay]"), SPLIT_DELAY_MS, output)
            }
            expanded.contains("[delay_split]") -> {
                emitSplitChunks(expanded.split("[delay_split]"), SPLIT_DELAY_MS, output)
            }
            expanded.contains("[split_instant]") -> {
                emitSplitChunks(expanded.split("[split_instant]"), 0L, output)
            }
            expanded.contains("[instant_split]") -> {
                emitSplitChunks(expanded.split("[instant_split]"), 0L, output)
            }
            expanded.contains("[split]") -> {
                expanded.split("[split]")
                    .map { it.toByteArray(Charsets.ISO_8859_1) }
                    .filter { it.isNotEmpty() }
                    .forEach { output += PayloadSegment(it, delayAfterMs = 0L) }
            }
            else -> {
                val bytes = expanded.toByteArray(Charsets.ISO_8859_1)
                if (bytes.isNotEmpty()) {
                    output += PayloadSegment(bytes, delayAfterMs = 0L)
                }
            }
        }

        if (output.isEmpty()) {
            output += PayloadSegment(expanded.toByteArray(Charsets.ISO_8859_1), delayAfterMs = 0L)
        }
        return output
    }

    private fun emitSplitChunks(
        chunks: List<String>,
        delayMs: Long,
        output: MutableList<PayloadSegment>,
    ) {
        chunks.forEachIndexed { chunkIdx, chunk ->
            val isLastChunk = chunkIdx == chunks.lastIndex
            if (chunk.contains("[split]")) {
                val nested = chunk.split("[split]")
                    .map { it.toByteArray(Charsets.ISO_8859_1) }
                    .filter { it.isNotEmpty() }
                nested.forEachIndexed { nestedIdx, bytes ->
                    val applyDelay = !isLastChunk && nestedIdx == nested.lastIndex
                    output += PayloadSegment(bytes, delayAfterMs = if (applyDelay) delayMs else 0L)
                }
            } else {
                val bytes = chunk.toByteArray(Charsets.ISO_8859_1)
                if (bytes.isNotEmpty()) {
                    output += PayloadSegment(bytes, delayAfterMs = if (!isLastChunk) delayMs else 0L)
                }
            }
        }
    }

    internal fun parseInlineRotation(payload: String, step: Int): String {
        if (!payload.contains("[rotate=")) return payload
        return INLINE_ROTATE_REGEX.replace(payload) { match ->
            val options = match.groupValues[1].split(';').map { it.trim() }.filter { it.isNotEmpty() }
            if (options.isEmpty()) "" else options[Math.floorMod(step, options.size)]
        }
    }

    private fun expandRepeaters(input: String): String {
        var out = input
        out = REPEAT_CR_REGEX.replace(out) { m -> "\r".repeat((m.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 32)) }
        out = REPEAT_LF_REGEX.replace(out) { m -> "\n".repeat((m.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 32)) }
        out = REPEAT_CRLF_REGEX.replace(out) { m -> "\r\n".repeat((m.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 32)) }
        out = REPEAT_LFCR_REGEX.replace(out) { m -> "\n\r".repeat((m.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 32)) }
        return out
    }

    /**
     * TRP Tunnel AESHelper compatibility (`AES/CBC/PKCS5Padding` with SHA-256("google") and zero IV).
     * Only unwraps when the input is single-line Base64 and decrypted plaintext is clearly OpenVPN text.
     */
    fun decryptTrpConfigIfEncrypted(rawInput: String, password: String = "google"): String {
        val compact = rawInput.trim()
        if (compact.length < 32 || compact.contains(' ') || compact.contains('\n') || compact.startsWith("-----BEGIN")) {
            return rawInput
        }
        return runCatching {
            val decoded = decodeBase64Compat(compact) ?: return@runCatching rawInput
            val keyBytes = MessageDigest.getInstance("SHA-256").digest(password.toByteArray(Charsets.UTF_8))
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                IvParameterSpec(ByteArray(16)),
            )
            val plain = String(cipher.doFinal(decoded), Charsets.UTF_8)
            val looksLikeOvpn = plain.contains("remote ", ignoreCase = true) ||
                plain.contains("client", ignoreCase = true) ||
                plain.contains("<ca>", ignoreCase = true) ||
                plain.contains("-----BEGIN CERTIFICATE-----")
            if (looksLikeOvpn) plain else rawInput
        }.getOrDefault(rawInput)
    }

    private fun decodeBase64Compat(input: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream((input.length * 3) / 4 + 4)
        var buffer = 0
        var bits = 0
        for (ch in input) {
            val value = when (ch) {
                in 'A'..'Z' -> ch.code - 'A'.code
                in 'a'..'z' -> ch.code - 'a'.code + 26
                in '0'..'9' -> ch.code - '0'.code + 52
                '+', '-' -> 62
                '/', '_' -> 63
                '=' -> break
                '\r', '\n', ' ', '\t' -> continue
                else -> return null
            }
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
