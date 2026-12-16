package com.example.data.converter

import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile

/**
 * Normalizes any OpenVPN configuration or certificate format into a clean,
 * line-delimited OpenVPN 2.6 profile:
 * - Standard multi-line `.ovpn` files
 * - Single-line / concatenated `.ovpn` strings (e.g. `clientdev tunproto tcpremote ...`)
 * - Inline XML cert/key blocks (`<ca>-----BEGIN CERTIFICATE-----...-----END CERTIFICATE-----</ca>`)
 * - Bare PEM certificates (`-----BEGIN CERTIFICATE-----...-----END CERTIFICATE-----`)
 * - Bare Base64 X.509 certificates (`MIIC...==`)
 * - Placeholder `remote ServerIP 1194` / `remote [host] [port]` resolution + OpenVPN 2.6 `data-ciphers` fallback
 */
object OpenVpnConfigNormalizer {

    data class RemoteEndpoint(
        val host: String,
        val port: Int?,
        val proto: String?,
    )

    private val BLOCK_TAGS = listOf(
        "ca",
        "cert",
        "key",
        "tls-auth",
        "tls-crypt",
        "tls-crypt-v2",
        "dh",
        "extra-certs",
        "secret",
        "http-proxy-user-pass",
    )

    private val XML_BLOCK_REGEX = Regex(
        pattern = "<(${BLOCK_TAGS.joinToString("|")})>(.*?)</\\1>",
        options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val BARE_PEM_REGEX = Regex(
        pattern = "-----BEGIN ([A-Z0-9 ]+)-----(.*?)-----END \\1-----",
        options = setOf(RegexOption.DOT_MATCHES_ALL),
    )

    private val PLACEHOLDER_HOSTS = setOf(
        "serverip",
        "server_ip",
        "your_server_ip",
        "your-server-ip",
        "[host]",
        "{host}",
        "host",
        "0.0.0.0",
    )

    private val GLUED_DIRECTIVE_SPLITTER = Regex(
        "(?<=[A-Za-z0-9\\]\\)])(?<![_-])(?=" +
            "client(?=\\s|<|$|(?:dev|proto|remote|cipher|auth|verb|nobind|persist|ping|setenv|redirect))|" +
            "dev\\s+(?:tun|tap)|" +
            "dev-type\\s+(?:tun|tap)|" +
            "proto\\s+(?:tcp-client|tcp-server|tcp4|tcp6|udp4|udp6|tcp|udp)|" +
            "remote-cert-tls\\s+[A-Za-z0-9-]+|" +
            "remote\\s+\\S+|" +
            "port\\s+\\d+|" +
            "data-ciphers-fallback\\s+[A-Za-z0-9:-]+|" +
            "data-ciphers\\s+[A-Za-z0-9:-]+|" +
            "ncp-ciphers\\s+[A-Za-z0-9:-]+|" +
            "ncp-disable(?=[A-Za-z0-9\\s<]|$)|" +
            "cipher\\s+[A-Za-z0-9-]+|" +
            "auth-user-pass(?=[A-Za-z0-9_\\s<]|$)|" +
            "auth-nocache(?=[A-Za-z0-9_\\s<]|$)|" +
            "auth\\s+(?:none|[A-Za-z0-9-]+)(?=[A-Za-z\\s<]|$)|" +
            "ping-timer-rem(?=[A-Za-z0-9\\s<]|$)|" +
            "ping-restart\\s+\\d+|" +
            "ping-exit\\s+\\d+|" +
            "ping\\s+\\d+|" +
            "keepalive\\s+\\d+\\s+\\d+|" +
            "redirect-gateway(?:\\s+[a-z0-9-]+)?|" +
            "setenv-safe\\s+[A-Za-z0-9_]+\\s+\\S+|" +
            "setenv\\s+[A-Za-z0-9_]+\\s+\\S+|" +
            "resolv-retry\\s+\\S+|" +
            "nobind(?=[A-Za-z0-9\\s<]|$)|" +
            "persist-key(?=[A-Za-z0-9\\s<]|$)|" +
            "persist-tun(?=[A-Za-z0-9\\s<]|$)|" +
            "comp-lzo(?:\\s+\\S+)?|" +
            "compress(?:\\s+\\S+)?|" +
            "tls-client(?=[A-Za-z0-9\\s<]|$)|" +
            "tls-cipher\\s+\\S+|" +
            "tls-version-min\\s+\\S+|" +
            "key-direction\\s+\\d+|" +
            "mute-replay-warnings(?=[A-Za-z0-9\\s<]|$)|" +
            "explicit-exit-notify(?:\\s+\\d+)?|" +
            "http-proxy-retry(?=[A-Za-z0-9\\s<]|$)|" +
            "http-proxy-option\\s+\\S+|" +
            "http-proxy\\s+\\S+|" +
            "socks-proxy\\s+\\S+|" +
            "verify-x509-name\\s+\\S+|" +
            "reneg-sec\\s+\\d+|" +
            "tun-mtu\\s+\\d+|" +
            "mssfix\\s+\\d+|" +
            "sndbuf\\s+\\d+|" +
            "rcvbuf\\s+\\d+|" +
            "float(?=[A-Za-z0-9\\s<]|$)|" +
            "pull(?=[A-Za-z0-9\\s<]|$)|" +
            "fast-io(?=[A-Za-z0-9\\s<]|$)|" +
            "ignore-unknown-option\\s+\\S+|" +
            "dhcp-option\\s+\\S+|" +
            "route\\s+\\d+\\.\\d+\\.\\d+\\.\\d+|" +
            "verb\\s+\\d+|" +
            "mute\\s+\\d+" +
            ")",
    )

    fun normalizeConfigOrCert(rawInput: String): String {
        val unified = rawInput
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
        if (unified.isEmpty()) return ""

        // Extract XML <tag>...</tag> blocks first so their contents aren't touched by directive splitting
        val extractedBlocks = mutableListOf<String>()
        val withoutXml = XML_BLOCK_REGEX.replace(unified) { match ->
            val tag = match.groupValues[1].lowercase()
            val body = formatBlockBody(match.groupValues[2])
            val index = extractedBlocks.size
            extractedBlocks += "<$tag>\n$body\n</$tag>"
            "\n__OVPN_BLOCK_${index}__\n"
        }

        // Also handle bare -----BEGIN ...-----...-----END ...----- PEM blocks outside XML tags
        val withoutAnyPem = BARE_PEM_REGEX.replace(withoutXml) { match ->
            val label = match.groupValues[1].trim()
            val pemFormatted = formatPemBlock(label, match.groupValues[2])
            val autoTag = when {
                label.contains("PRIVATE KEY", ignoreCase = true) -> "key"
                label.contains("Static key", ignoreCase = true) -> "tls-auth"
                label.contains("DH PARAMETERS", ignoreCase = true) -> "dh"
                else -> "ca"
            }
            val index = extractedBlocks.size
            extractedBlocks += "<$autoTag>\n$pemFormatted\n</$autoTag>"
            "\n__OVPN_BLOCK_${index}__\n"
        }.trim()

        // If user pasted a raw Base64 DER/PEM body without headers or directives
        if (extractedBlocks.isEmpty() && looksLikeRawBase64Certificate(withoutAnyPem)) {
            val wrapped = wrap64(withoutAnyPem.replace(Regex("\\s+"), ""))
            return "<ca>\n-----BEGIN CERTIFICATE-----\n$wrapped\n-----END CERTIFICATE-----\n</ca>"
        }

        val directiveLines = mutableListOf<String>()
        for (rawLine in withoutAnyPem.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("#") || trimmed.startsWith(";") || trimmed.startsWith("__OVPN_BLOCK_")) {
                directiveLines += trimmed
                continue
            }
            val split = GLUED_DIRECTIVE_SPLITTER.split(trimmed)
            for (part in split) {
                val p = part.trim()
                if (p.isNotEmpty()) directiveLines += p
            }
        }

        val outputLines = mutableListOf<String>()
        for (line in directiveLines) {
            val blockMatch = Regex("^__OVPN_BLOCK_(\\d+)__$").matchEntire(line)
            if (blockMatch != null) {
                val idx = blockMatch.groupValues[1].toInt()
                extractedBlocks.getOrNull(idx)?.let { block ->
                    outputLines += block
                }
            } else {
                outputLines += line
            }
        }

        return outputLines.joinToString("\n").trim()
    }

    fun extractRemoteEndpoint(rawInput: String): RemoteEndpoint? {
        val normalized = normalizeConfigOrCert(rawInput)
        if (normalized.isBlank()) return null

        var detectedProto: String? = null
        var detectedHost: String? = null
        var detectedPort: Int? = null

        for (line in normalized.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#") || trimmed.startsWith(";")) continue
            val parts = trimmed.split(Regex("\\s+"))
            if (parts.isEmpty()) continue
            when {
                parts[0].equals("proto", ignoreCase = true) && parts.size >= 2 -> {
                    detectedProto = parts[1].lowercase()
                }
                parts[0].equals("remote", ignoreCase = true) && parts.size >= 2 -> {
                    val candidateHost = parts[1].trim()
                    if (candidateHost.isNotBlank() && candidateHost.lowercase() !in PLACEHOLDER_HOSTS) {
                        detectedHost = candidateHost
                    }
                    detectedPort = parts.getOrNull(2)?.toIntOrNull()
                    if (parts.size >= 4) {
                        detectedProto = parts[3].lowercase()
                    }
                }
            }
        }

        return if (detectedHost != null || detectedPort != null || detectedProto != null) {
            RemoteEndpoint(
                host = detectedHost.orEmpty(),
                port = detectedPort,
                proto = detectedProto,
            )
        } else {
            null
        }
    }

    private val UNSUPPORTED_ANDROID_PREFIXES = setOf(
        "ncp-disable",
        "block-outside-dns",
        "register-dns",
        "route-method",
        "opt-verify",
        "no-replay",
        "compat-names",
        "daemon",
        "mlock",
        "user",
        "group",
        "up",
        "down",
        "plugin",
        "script-security",
        "syslog",
        "log",
        "log-append",
        "status",
    )

    fun buildEffectiveOvpnConfig(
        server: ServerProfile,
        tweak: TweakProfile,
        localRelayPort: Int? = null,
    ): String {
        val isSsl = tweak.setupMode == SetupMode.SSL_SNI || tweak.setupMode == SetupMode.SSL_PAYLOAD
        val usesRelay = localRelayPort != null && localRelayPort > 0
        val usesHttpProxyRelay = usesRelay && tweak.setupMode == SetupMode.HTTP_PAYLOAD
        val usesDirectLoopbackRelay = usesRelay && !usesHttpProxyRelay

        val normalizedRaw = normalizeConfigOrCert(server.ovpnRawContent)
        val embeddedRemote = extractRemoteEndpoint(normalizedRaw)

        val resolvedTargetHost = server.host.trim()
            .takeIf { it.isNotBlank() && it.lowercase() !in PLACEHOLDER_HOSTS }
            ?: embeddedRemote?.host.orEmpty().ifBlank { server.host.trim() }

        val effectivePort = when {
            isSsl && server.sslPort > 0 -> server.sslPort
            server.tcpPort > 0 && server.tcpPort != 110 -> server.tcpPort
            embeddedRemote?.port != null -> embeddedRemote.port
            server.tcpPort > 0 -> server.tcpPort
            server.port > 0 -> server.port
            else -> 1194
        }
        val effectiveProto = if (usesRelay || isSsl || tweak.setupMode == SetupMode.HTTP_PAYLOAD) {
            "tcp-client"
        } else {
            embeddedRemote?.proto ?: "udp"
        }

        val resultLines = mutableListOf<String>()

        if (normalizedRaw.isBlank()) {
            resultLines += "client"
            resultLines += "dev tun"
            resultLines += "proto $effectiveProto"
            if (usesDirectLoopbackRelay) {
                resultLines += "remote 127.0.0.1 $localRelayPort"
            } else {
                resultLines += "remote $resolvedTargetHost $effectivePort"
            }
            resultLines += "resolv-retry infinite"
            resultLines += "nobind"
            resultLines += "persist-key"
            resultLines += "persist-tun"
        } else {
            val hasClient = Regex("(?m)^client\\b", RegexOption.IGNORE_CASE).containsMatchIn(normalizedRaw)
            val hasDev = Regex("(?m)^dev\\s+", RegexOption.IGNORE_CASE).containsMatchIn(normalizedRaw)
            val hasProto = Regex("(?m)^proto\\s+", RegexOption.IGNORE_CASE).containsMatchIn(normalizedRaw)
            val hasRemote = Regex("(?m)^remote\\s+", RegexOption.IGNORE_CASE).containsMatchIn(normalizedRaw)

            // If the user pasted only a certificate (<ca>...</ca>) or partial profile, add missing client/remote directives
            if (!hasClient) resultLines += "client"
            if (!hasDev) resultLines += "dev tun"
            if (!hasProto) resultLines += "proto $effectiveProto"
            if (!hasRemote) {
                if (usesDirectLoopbackRelay) {
                    resultLines += "remote 127.0.0.1 $localRelayPort"
                } else if (resolvedTargetHost.isNotBlank()) {
                    resultLines += "remote $resolvedTargetHost $effectivePort"
                }
                resultLines += "resolv-retry infinite"
                resultLines += "nobind"
                resultLines += "persist-key"
                resultLines += "persist-tun"
            }

            var inBlock = false
            var emittedLoopbackRemote = false
            for (line in normalizedRaw.lines()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed.startsWith("<") && !trimmed.startsWith("</")) {
                    inBlock = true
                    resultLines += line
                    continue
                }
                if (trimmed.startsWith("</")) {
                    inBlock = false
                    resultLines += line
                    continue
                }
                if (inBlock || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                    resultLines += line
                    continue
                }

                val firstWord = trimmed.split(Regex("\\s+"), limit = 2).firstOrNull().orEmpty().lowercase()
                if (firstWord in UNSUPPORTED_ANDROID_PREFIXES) continue
                if (firstWord == "setenv" && trimmed.contains("block-outside-dns", ignoreCase = true)) continue

                // Normalize `auth-user-pass file.txt` -> `auth-user-pass` for management-query-passwords
                if (firstWord == "auth-user-pass") {
                    resultLines += "auth-user-pass"
                    continue
                }

                if (usesRelay) {
                    if (firstWord == "explicit-exit-notify" ||
                        firstWord == "http-proxy" ||
                        firstWord == "http-proxy-retry" ||
                        firstWord == "http-proxy-option" ||
                        firstWord == "socks-proxy" ||
                        firstWord == "socks-proxy-retry"
                    ) {
                        continue
                    }
                    if (firstWord == "proto") {
                        resultLines += "proto tcp-client"
                        continue
                    }
                }

                if (firstWord == "remote") {
                    if (usesDirectLoopbackRelay) {
                        if (!emittedLoopbackRemote) {
                            resultLines += "remote 127.0.0.1 $localRelayPort"
                            emittedLoopbackRemote = true
                        }
                        continue
                    }
                    if (resolvedTargetHost.isNotBlank()) {
                        val parts = trimmed.split(Regex("\\s+")).toMutableList()
                        if (parts.size >= 2) {
                            val h = parts[1].lowercase()
                            if (h in PLACEHOLDER_HOSTS) {
                                parts[1] = resolvedTargetHost
                            }
                            if (parts.size >= 3 && (parts[2] == "[port]" || parts[2] == "{port}")) {
                                parts[2] = effectivePort.toString()
                            } else if (parts.size == 2) {
                                parts.add(effectivePort.toString())
                            }
                            // Drop trailing UDP marker if switched to TCP relay
                            if (usesRelay && parts.size >= 4 && parts[3].startsWith("udp", ignoreCase = true)) {
                                parts[3] = "tcp-client"
                            }
                            resultLines += parts.joinToString(" ")
                            continue
                        }
                    }
                }

                resultLines += line
            }
        }

        val combinedSoFar = resultLines.joinToString("\n")

        // OpenVPN 2.6/2.7 compatibility: if `cipher <X>` (especially `cipher none`) is set without `data-ciphers`,
        // explicitly register `<X>` in `data-ciphers` and `data-ciphers-fallback` so OpenVPN doesn't reject it.
        val cipherMatch = Regex("(?im)^cipher\\s+([A-Za-z0-9-]+)").find(combinedSoFar)
        val hasDataCiphers = Regex("(?im)^(?:data-ciphers|ncp-ciphers)\\s+").containsMatchIn(combinedSoFar)
        if (cipherMatch != null && !hasDataCiphers) {
            val cipherName = cipherMatch.groupValues[1].trim()
            val list = buildList {
                if (cipherName.equals("none", ignoreCase = true)) {
                    add("none")
                }
                add("AES-256-GCM")
                add("AES-128-GCM")
                add("CHACHA20-POLY1305")
                if (!cipherName.equals("none", ignoreCase = true)) {
                    add(cipherName)
                }
            }.distinct().joinToString(":")
            resultLines += "data-ciphers $list"
            resultLines += "data-ciphers-fallback $cipherName"
        }

        if (usesHttpProxyRelay) {
            resultLines += "http-proxy 127.0.0.1 $localRelayPort"
        } else if (!usesRelay &&
            (tweak.setupMode == SetupMode.HTTP_PAYLOAD || tweak.setupMode == SetupMode.SSL_PAYLOAD)
        ) {
            val proxyHost = if (tweak.useDefaultProxy) resolvedTargetHost else tweak.remoteProxyHost
            if (proxyHost.isNotBlank() &&
                tweak.remoteProxyPort > 0 &&
                !combinedSoFar.contains("http-proxy", ignoreCase = true)
            ) {
                resultLines += "http-proxy $proxyHost ${tweak.remoteProxyPort}"
            }
        }

        if (server.username.isNotBlank() && !combinedSoFar.contains("auth-user-pass", ignoreCase = true)) {
            resultLines += "auth-user-pass"
        }

        return resultLines.joinToString("\n") + "\n"
    }

    private fun formatBlockBody(rawBody: String): String {
        val trimmed = rawBody.trim()
        if (BARE_PEM_REGEX.containsMatchIn(trimmed)) {
            return BARE_PEM_REGEX.replace(trimmed) { match ->
                formatPemBlock(match.groupValues[1].trim(), match.groupValues[2])
            }
        }
        return trimmed
    }

    private fun formatPemBlock(label: String, rawInner: String): String {
        val cleanBase64 = rawInner.replace(Regex("\\s+"), "")
        val wrapped = wrap64(cleanBase64)
        return "-----BEGIN $label-----\n$wrapped\n-----END $label-----"
    }

    private fun wrap64(text: String): String {
        if (text.isEmpty()) return ""
        return text.chunked(64).joinToString("\n")
    }

    private fun looksLikeRawBase64Certificate(input: String): Boolean {
        val compact = input.replace(Regex("\\s+"), "")
        if (compact.length < 128) return false
        if (compact.contains("<") || compact.contains(">")) return false
        return compact.startsWith("MII") && compact.all {
            it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '='
        }
    }
}
