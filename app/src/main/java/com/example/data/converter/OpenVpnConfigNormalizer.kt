package com.example.data.converter

import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile

/**
 * OpenVPN Connect (net.openvpn.openvpn) & OpenVPN 2.6/2.7 compatible profile normalizer.
 *
 * Supports:
 * - Standard multi-line `.ovpn` files (including Access Server / CloudConnexa / router configs)
 * - Multi-remote & `<connection>` failover blocks
 * - Single-line / concatenated `.ovpn` strings (`clientdev tunproto tcpremote ...`)
 * - Inline XML blocks (`<ca>`, `<cert>`, `<key>`, `<tls-auth>`, `<tls-crypt>`, `<tls-crypt-v2>`, `<pkcs12>`, `<dh>`, `<extra-certs>`, `<http-proxy-user-pass>`, `<connection>`)
 * - Bare PEM certificates & raw Base64 X.509 certificates
 * - Placeholder `remote ServerIP 1194` / `remote [host] [port]` substitution
 * - Legacy OpenVPN Connect compatibility (`ns-cert-type` -> `remote-cert-tls`, `BF-CBC` -> `providers legacy default`, `cipher` -> `data-ciphers` + `data-ciphers-fallback`)
 */
object OpenVpnConfigNormalizer {

    data class RemoteEndpoint(
        val host: String,
        val port: Int?,
        val proto: String?,
    )

    data class OvpnProfileSummary(
        val profileName: String = "",
        val remotes: List<RemoteEndpoint> = emptyList(),
        val requiresCredentials: Boolean = false,
        val hasCa: Boolean = false,
        val hasClientCert: Boolean = false,
        val hasPrivateKey: Boolean = false,
        val hasTlsAuth: Boolean = false,
        val hasTlsCrypt: Boolean = false,
        val hasPkcs12: Boolean = false,
        val clientCertOptional: Boolean = false,
        val cipher: String = "",
        val compression: String = "",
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
        "pkcs12",
        "http-proxy-user-pass",
        "connection",
        "peer-fingerprint",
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

    private val LEGACY_OPENSSL_CIPHERS = setOf(
        "BF-CBC",
        "DES-CBC",
        "DES-EDE3-CBC",
        "DESX-CBC",
        "CAST5-CBC",
        "RC2-CBC",
        "RC2-40-CBC",
        "RC2-64-CBC",
        "IDEA-CBC",
        "SEED-CBC",
    )

    private val GLUED_DIRECTIVE_SPLITTER = Regex(
        "(?<=[A-Za-z0-9\\]\\)])(?<![_-])(?=" +
            "client(?=\\s|<|$|(?:dev|proto|remote|cipher|auth|verb|nobind|persist|ping|setenv|redirect))|" +
            "dev\\s+(?:tun|tap)|" +
            "dev-type\\s+(?:tun|tap)|" +
            "proto\\s+(?:tcp-client|tcp-server|tcp4-client|tcp6-client|tcp4|tcp6|udp4|udp6|tcp|udp)|" +
            "remote-cert-tls\\s+[A-Za-z0-9-]+|" +
            "remote-random(?=[A-Za-z0-9\\s<]|$)|" +
            "remote\\s+\\S+|" +
            "ns-cert-type\\s+[A-Za-z0-9-]+|" +
            "remote-port\\s+\\d+|" +
            "local-port\\s+\\d+|" +
            "rport\\s+\\d+|" +
            "port\\s+\\d+|" +
            "data-ciphers-fallback\\s+[A-Za-z0-9:-]+|" +
            "data-ciphers\\s+[A-Za-z0-9:-]+|" +
            "ncp-ciphers\\s+[A-Za-z0-9:-]+|" +
            "ncp-disable(?=[A-Za-z0-9\\s<]|$)|" +
            "cipher\\s+[A-Za-z0-9-]+|" +
            "keysize\\s+\\d+|" +
            "auth-user-pass(?=[A-Za-z0-9_\\s<]|$)|" +
            "auth-nocache(?=[A-Za-z0-9_\\s<]|$)|" +
            "auth-retry\\s+\\S+|" +
            "auth\\s+(?:none|[A-Za-z0-9-]+)(?=[A-Za-z\\s<]|$)|" +
            "ping-timer-rem(?=[A-Za-z0-9\\s<]|$)|" +
            "ping-restart\\s+\\d+|" +
            "ping-exit\\s+\\d+|" +
            "ping\\s+\\d+|" +
            "keepalive\\s+\\d+\\s+\\d+|" +
            "connect-retry-max\\s+\\S+|" +
            "connect-retry\\s+\\S+|" +
            "connect-timeout\\s+\\d+|" +
            "redirect-gateway(?:\\s+[a-z0-9-]+)?|" +
            "redirect-private(?:\\s+[a-z0-9-]+)?|" +
            "setenv-safe\\s+[A-Za-z0-9_]+\\s+\\S+|" +
            "setenv\\s+[A-Za-z0-9_]+\\s+\\S+|" +
            "resolv-retry\\s+\\S+|" +
            "nobind(?=[A-Za-z0-9\\s<]|$)|" +
            "persist-key(?=[A-Za-z0-9\\s<]|$)|" +
            "persist-tun(?=[A-Za-z0-9\\s<]|$)|" +
            "comp-lzo(?:\\s+\\S+)?|" +
            "comp-noadapt(?=[A-Za-z0-9\\s<]|$)|" +
            "compress(?:\\s+\\S+)?|" +
            "allow-compression\\s+\\S+|" +
            "tls-client(?=[A-Za-z0-9\\s<]|$)|" +
            "tls-cipher\\s+\\S+|" +
            "tls-cert-profile\\s+\\S+|" +
            "tls-version-min\\s+\\S+|" +
            "key-direction\\s+\\d+|" +
            "mute-replay-warnings(?=[A-Za-z0-9\\s<]|$)|" +
            "explicit-exit-notify(?:\\s+\\d+)?|" +
            "http-proxy-retry(?=[A-Za-z0-9\\s<]|$)|" +
            "http-proxy-timeout\\s+\\d+|" +
            "http-proxy-option\\s+\\S+|" +
            "http-proxy\\s+\\S+|" +
            "socks-proxy\\s+\\S+|" +
            "verify-x509-name\\s+\\S+|" +
            "x509-username-field\\s+\\S+|" +
            "crl-verify\\s+\\S+|" +
            "reneg-sec\\s+\\d+|" +
            "tun-mtu-extra\\s+\\d+|" +
            "tun-mtu\\s+\\d+|" +
            "tun-ipv6(?=[A-Za-z0-9\\s<]|$)|" +
            "block-ipv6(?=[A-Za-z0-9\\s<]|$)|" +
            "fragment\\s+\\d+|" +
            "mtu-disc\\s+\\S+|" +
            "mssfix(?:\\s+\\d+)?|" +
            "sndbuf\\s+\\d+|" +
            "rcvbuf\\s+\\d+|" +
            "float(?=[A-Za-z0-9\\s<]|$)|" +
            "proto-force\\s+\\S+|" +
            "pull-filter\\s+\\S+|" +
            "pull(?=[A-Za-z0-9\\s<]|$)|" +
            "route-nopull(?=[A-Za-z0-9\\s<]|$)|" +
            "fast-io(?=[A-Za-z0-9\\s<]|$)|" +
            "push-peer-info(?=[A-Za-z0-9\\s<]|$)|" +
            "ignore-unknown-option\\s+\\S+|" +
            "dhcp-option\\s+\\S+|" +
            "route\\s+\\d+\\.\\d+\\.\\d+\\.\\d+|" +
            "verb\\s+\\d+|" +
            "mute\\s+\\d+" +
            ")",
    )

    fun normalizeConfigOrCert(rawInput: String): String {
        val decrypted = PayloadFormatter.decryptTrpConfigIfEncrypted(rawInput)
        val unified = decrypted
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
        if (unified.isEmpty()) return ""

        // Extract XML <tag>...</tag> blocks first so their contents aren't touched by directive splitting
        val extractedBlocks = mutableListOf<String>()
        val withoutXml = XML_BLOCK_REGEX.replace(unified) { match ->
            val tag = match.groupValues[1].lowercase()
            val body = formatBlockBody(tag, match.groupValues[2])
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

        val directiveLines = splitGluedDirectives(withoutAnyPem)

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

    private fun splitGluedDirectives(text: String): List<String> {
        val directiveLines = mutableListOf<String>()
        for (rawLine in text.lines()) {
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
        return directiveLines
    }

    fun summarizeProfile(rawInput: String): OvpnProfileSummary {
        val normalized = normalizeConfigOrCert(rawInput)
        if (normalized.isBlank()) return OvpnProfileSummary()

        var profileName = ""
        var globalProto: String? = null
        var globalPort: Int? = null
        val remotes = mutableListOf<RemoteEndpoint>()
        var requiresCreds = false
        var clientCertOptional = false
        var cipher = ""
        var compression = ""
        var inBlockTag: String? = null

        val hasCa = Regex("(?is)<ca>").containsMatchIn(normalized) ||
            Regex("(?im)^ca\\s+\\S+").containsMatchIn(normalized)
        val hasClientCert = Regex("(?is)<cert>").containsMatchIn(normalized) ||
            Regex("(?im)^cert\\s+\\S+").containsMatchIn(normalized)
        val hasPrivateKey = Regex("(?is)<key>").containsMatchIn(normalized) ||
            Regex("(?im)^key\\s+\\S+").containsMatchIn(normalized)
        val hasTlsAuth = Regex("(?is)<tls-auth>").containsMatchIn(normalized) ||
            Regex("(?im)^tls-auth\\s+\\S+").containsMatchIn(normalized)
        val hasTlsCrypt = Regex("(?is)<tls-crypt(?:-v2)?>").containsMatchIn(normalized) ||
            Regex("(?im)^tls-crypt(?:-v2)?\\s+\\S+").containsMatchIn(normalized)
        val hasPkcs12 = Regex("(?is)<pkcs12>").containsMatchIn(normalized) ||
            Regex("(?im)^pkcs12\\s+\\S+").containsMatchIn(normalized)

        for (line in normalized.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("#") || trimmed.startsWith(";")) {
                val comment = trimmed.drop(1).trim()
                if (profileName.isBlank()) {
                    when {
                        comment.startsWith("OVPN_ACCESS_SERVER_PROFILE=", ignoreCase = true) ->
                            profileName = comment.substringAfter("=").trim()
                        comment.startsWith("Profile:", ignoreCase = true) ->
                            profileName = comment.substringAfter(":").trim()
                        comment.startsWith("Server:", ignoreCase = true) ->
                            profileName = comment.substringAfter(":").trim()
                    }
                }
                continue
            }
            if (trimmed.startsWith("<") && !trimmed.startsWith("</")) {
                inBlockTag = trimmed.trim('<', '>').lowercase()
                continue
            }
            if (trimmed.startsWith("</")) {
                inBlockTag = null
                continue
            }
            if (inBlockTag != null && inBlockTag != "connection") continue

            val parts = trimmed.split(Regex("\\s+"))
            if (parts.isEmpty()) continue
            when (parts[0].lowercase()) {
                "proto" -> if (parts.size >= 2) globalProto = parts[1].lowercase()
                "port" -> if (parts.size >= 2) globalPort = parts[1].toIntOrNull()
                "remote" -> if (parts.size >= 2) {
                    val rawHost = parts[1].trim()
                    val cleanHost = if (rawHost.lowercase() in PLACEHOLDER_HOSTS) "" else rawHost
                    val rawPort = parts.getOrNull(2)?.toIntOrNull() ?: globalPort
                    val rawProto = parts.getOrNull(3)?.lowercase() ?: globalProto
                    remotes += RemoteEndpoint(cleanHost, rawPort, rawProto)
                }
                "auth-user-pass" -> requiresCreds = true
                "setenv", "setenv-safe" -> {
                    if (parts.getOrNull(1).equals("CLIENT_CERT", ignoreCase = true) &&
                        parts.getOrNull(2) == "0"
                    ) {
                        clientCertOptional = true
                    }
                }
                "data-ciphers", "cipher" -> {
                    if (cipher.isBlank() && parts.size >= 2) cipher = parts[1]
                }
                "comp-lzo" -> compression = if (parts.getOrNull(1).equals("no", ignoreCase = true)) "lzo-off" else "lzo"
                "compress" -> compression = parts.getOrNull(1)?.lowercase() ?: "stub"
            }
        }

        val resolvedRemotes = remotes.map { ep ->
            ep.copy(
                port = ep.port ?: globalPort,
                proto = ep.proto ?: globalProto,
            )
        }
        val effectiveName = profileName.ifBlank {
            resolvedRemotes.firstOrNull { it.host.isNotBlank() }?.host.orEmpty()
        }

        return OvpnProfileSummary(
            profileName = effectiveName,
            remotes = resolvedRemotes,
            requiresCredentials = requiresCreds,
            hasCa = hasCa,
            hasClientCert = hasClientCert,
            hasPrivateKey = hasPrivateKey,
            hasTlsAuth = hasTlsAuth,
            hasTlsCrypt = hasTlsCrypt,
            hasPkcs12 = hasPkcs12,
            clientCertOptional = clientCertOptional,
            cipher = cipher,
            compression = compression,
        )
    }

    fun extractRemoteEndpoint(rawInput: String): RemoteEndpoint? {
        val summary = summarizeProfile(rawInput)
        val firstWithHost = summary.remotes.firstOrNull { it.host.isNotBlank() }
        if (firstWithHost != null) return firstWithHost
        val firstAny = summary.remotes.firstOrNull()
        if (firstAny != null) return firstAny

        val normalized = normalizeConfigOrCert(rawInput)
        var detectedProto: String? = null
        var detectedPort: Int? = null
        for (line in normalized.lines()) {
            val parts = line.trim().split(Regex("\\s+"))
            when (parts.firstOrNull()?.lowercase()) {
                "proto" -> detectedProto = parts.getOrNull(1)?.lowercase()
                "port" -> detectedPort = parts.getOrNull(1)?.toIntOrNull()
            }
        }
        return if (detectedProto != null || detectedPort != null) {
            RemoteEndpoint(host = "", port = detectedPort, proto = detectedProto)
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
        "route-up",
        "route-pre-down",
        "ipchange",
        "client-connect",
        "client-disconnect",
        "learn-address",
        "auth-user-pass-verify",
        "tls-verify",
        "plugin",
        "script-security",
        "syslog",
        "log",
        "log-append",
        "status",
        "management",
        "management-client",
        "management-hold",
        "management-query-passwords",
        "management-query-proxy",
        "management-query-remote",
        "management-signal",
        "management-forget-disconnect",
        "management-external-key",
        "management-log-cache",
        "management-up-down",
        "management-client-user",
        "management-client-group",
        "machine-readable-output",
        "askpass",
        "auth-nocache",
        "suppress-timestamps",
        "tls-server",
        "proto-force",
        "win-sys",
        "ip-win32",
        "show-net-up",
        "dhcp-renew",
        "dhcp-release",
        "tap-sleep",
        "pause-exit",
        "service",
        "chroot",
        "tmp-dir",
        "lport",
        "local-port",
        "local",
        "multihome",
        "ifconfig-nowarn",
        "management-client-auth",
        "up-restart",
        "up-delay",
        "route-delay",
        "allow-recursive-routing",
        "tls-exit",
    )

    private val PROXY_AUTH_MODES = setOf("auto", "auto-nct", "stdin", "ntlm", "ntlm2", "basic")

    fun buildEffectiveOvpnConfig(
        server: ServerProfile,
        tweak: TweakProfile,
        localRelayPort: Int? = null,
        forceTargetHost: Boolean = false,
    ): String {
        val isSslDirect = tweak.setupMode == SetupMode.SSL_SNI
        val isSsl = isSslDirect || tweak.setupMode == SetupMode.SSL_PAYLOAD
        val usesRelay = localRelayPort != null && localRelayPort > 0
        val usesHttpProxyRelay = usesRelay && (
            tweak.setupMode == SetupMode.HTTP_PAYLOAD ||
                tweak.setupMode == SetupMode.SSL_SNI ||
                tweak.setupMode == SetupMode.SSL_PAYLOAD
            )
        val usesDirectLoopbackRelay = usesRelay && !usesHttpProxyRelay

        val normalizedRaw = normalizeConfigOrCert(server.ovpnRawContent)
        val embeddedRemote = extractRemoteEndpoint(normalizedRaw)
        val hasGlobalPort = Regex("(?im)^(?:port|rport)\\s+\\d+").containsMatchIn(normalizedRaw)
        val protoForceMatch = Regex("(?im)^proto-force\\s+(tcp|udp)\\b").find(normalizedRaw)
        val forcedProto = protoForceMatch?.groupValues?.getOrNull(1)?.lowercase()

        val resolvedTargetHost = server.host.trim()
            .takeIf { it.isNotBlank() && it.lowercase() !in PLACEHOLDER_HOSTS }
            ?: embeddedRemote?.host.orEmpty().ifBlank { server.host.trim() }

        val effectiveProto = when {
            usesRelay || isSsl || tweak.setupMode == SetupMode.HTTP_PAYLOAD -> "tcp-client"
            forcedProto == "tcp" -> "tcp-client"
            forcedProto == "udp" -> "udp"
            else -> embeddedRemote?.proto ?: "udp"
        }
        val effectiveTcpOrOvpnPort = when {
            embeddedRemote?.port != null && server.tcpPort == 110 -> embeddedRemote.port
            server.tcpPort > 0 && server.tcpPort != 110 -> server.tcpPort
            embeddedRemote?.port != null -> embeddedRemote.port
            server.tcpPort > 0 -> server.tcpPort
            server.port > 0 -> server.port
            else -> 1194
        }
        val effectivePort = when {
            isSslDirect && server.sslPort > 0 -> server.sslPort
            effectiveProto.startsWith("udp", ignoreCase = true) && !usesRelay -> {
                when {
                    embeddedRemote?.port != null && (server.udpPort == 53 || server.udpPort <= 0) -> embeddedRemote.port
                    server.udpPort > 0 && server.udpPort != 53 -> server.udpPort
                    embeddedRemote?.port != null -> embeddedRemote.port
                    server.udpPort > 0 -> server.udpPort
                    server.port > 0 -> server.port
                    else -> 1194
                }
            }
            else -> effectiveTcpOrOvpnPort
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
            if (!hasProto && !Regex("(?is)<connection>").containsMatchIn(normalizedRaw)) {
                resultLines += "proto $effectiveProto"
            }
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

            var currentBlockTag: String? = null
            var skipBlockTag: String? = null
            var emittedLoopbackRemote = false
            var replacedPrimaryRemoteHost = false
            for (line in normalizedRaw.lines()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed.startsWith("<") && !trimmed.startsWith("</")) {
                    val tag = trimmed.trim('<', '>').lowercase()
                    if (usesRelay && tag == "http-proxy-user-pass") {
                        skipBlockTag = tag
                        continue
                    }
                    currentBlockTag = tag
                    resultLines += line
                    continue
                }
                if (trimmed.startsWith("</")) {
                    val tag = trimmed.removePrefix("</").trim('>').lowercase()
                    if (skipBlockTag == tag) {
                        skipBlockTag = null
                        continue
                    }
                    currentBlockTag = null
                    resultLines += line
                    continue
                }
                if (skipBlockTag != null) continue
                if ((currentBlockTag != null && currentBlockTag != "connection") ||
                    trimmed.startsWith("#") ||
                    trimmed.startsWith(";")
                ) {
                    resultLines += line
                    continue
                }

                val firstWord = trimmed.split(Regex("\\s+"), limit = 2).firstOrNull().orEmpty().lowercase()
                if (firstWord in UNSUPPORTED_ANDROID_PREFIXES) continue
                if (firstWord == "setenv" &&
                    (trimmed.contains("block-outside-dns", ignoreCase = true) ||
                        trimmed.contains("IV_GUI_VER", ignoreCase = true) ||
                        trimmed.contains("IV_OPENVPN_GUI_VERSION", ignoreCase = true))
                ) {
                    continue
                }
                if (firstWord == "engine" && trimmed.contains("dynamic", ignoreCase = true)) continue

                // OpenVPN 2.6/2.7 compatibility: map legacy ns-cert-type -> remote-cert-tls
                if (firstWord == "ns-cert-type") {
                    val certRole = trimmed.split(Regex("\\s+")).getOrNull(1)?.lowercase() ?: "server"
                    resultLines += "remote-cert-tls $certRole"
                    continue
                }

                // Normalize `auth-user-pass file.txt` -> `auth-user-pass` for management-query-passwords
                if (firstWord == "auth-user-pass") {
                    resultLines += "auth-user-pass"
                    continue
                }

                // Avoid external proxy auth filenames that do not exist on Android unless inline block is used
                if (firstWord == "http-proxy" && !usesRelay) {
                    val parts = trimmed.split(Regex("\\s+"))
                    if (parts.size >= 4 && parts[3].lowercase() !in PROXY_AUTH_MODES) {
                        resultLines += "${parts[0]} ${parts[1]} ${parts[2]}"
                        continue
                    }
                }

                if (usesRelay || effectiveProto.startsWith("tcp", ignoreCase = true)) {
                    if (firstWord == "fragment" ||
                        firstWord == "mtu-disc" ||
                        firstWord == "explicit-exit-notify" ||
                        firstWord == "fast-io"
                    ) {
                        continue
                    }
                }

                if (isSslDirect && usesHttpProxyRelay && (firstWord == "port" || firstWord == "rport")) {
                    continue
                }

                if (usesRelay) {
                    if (firstWord == "http-proxy" ||
                        firstWord == "http-proxy-retry" ||
                        firstWord == "http-proxy-option" ||
                        firstWord == "socks-proxy" ||
                        firstWord == "socks-proxy-retry"
                    ) {
                        continue
                    }
                    if (usesHttpProxyRelay && (firstWord == "connect-retry" || firstWord == "connect-retry-max")) {
                        continue
                    }
                    if (firstWord == "proto") {
                        resultLines += "proto tcp-client"
                        continue
                    }
                } else if (forcedProto != null && firstWord == "proto") {
                    resultLines += if (forcedProto == "tcp") "proto tcp-client" else "proto udp"
                    continue
                }

                if (firstWord == "remote") {
                    if (usesDirectLoopbackRelay) {
                        if (!emittedLoopbackRemote) {
                            resultLines += "remote 127.0.0.1 $localRelayPort"
                            emittedLoopbackRemote = true
                        }
                        continue
                    }
                    val parts = trimmed.split(Regex("\\s+")).toMutableList()
                    if (parts.size >= 2) {
                        val h = parts[1].lowercase()
                        if ((h in PLACEHOLDER_HOSTS || (forceTargetHost && !replacedPrimaryRemoteHost)) &&
                            resolvedTargetHost.isNotBlank()
                        ) {
                            parts[1] = resolvedTargetHost
                            replacedPrimaryRemoteHost = true
                        }
                        if (isSslDirect && usesHttpProxyRelay && server.sslPort > 0) {
                            if (parts.size >= 3) parts[2] = server.sslPort.toString() else parts.add(server.sslPort.toString())
                        } else if (parts.size >= 3 && (parts[2] == "[port]" || parts[2] == "{port}")) {
                            parts[2] = effectivePort.toString()
                        } else if (parts.size == 2 && (!hasGlobalPort || (isSslDirect && usesHttpProxyRelay))) {
                            parts.add(effectivePort.toString())
                        }
                        if (usesRelay && parts.size >= 4 && parts[3].startsWith("udp", ignoreCase = true)) {
                            parts[3] = "tcp-client"
                        } else if (!usesRelay && forcedProto == "tcp" && parts.size >= 4 && parts[3].startsWith("udp", ignoreCase = true)) {
                            parts[3] = "tcp-client"
                        } else if (!usesRelay && forcedProto == "udp" && parts.size >= 4 && parts[3].startsWith("tcp", ignoreCase = true)) {
                            parts[3] = "udp"
                        }
                        resultLines += parts.joinToString(" ")
                        continue
                    }
                }

                resultLines += line
            }
        }

        val combinedSoFar = resultLines.joinToString("\n")

        // OpenVPN 2.6/2.7 compatibility: if `cipher <X>` (especially `cipher none` or `BF-CBC`) is set without `data-ciphers`,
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

        // Load OpenSSL legacy provider automatically when profile uses BF-CBC / DES / RC2 / CAST5
        val dataCiphersLine = Regex("(?im)^(?:data-ciphers|ncp-ciphers|cipher)\\s+(.+)$")
            .findAll(resultLines.joinToString("\n"))
            .joinToString(":") { it.groupValues[1] }
            .uppercase()
        val needsLegacyProvider = LEGACY_OPENSSL_CIPHERS.any { legacy -> dataCiphersLine.contains(legacy) }
        val hasProviders = Regex("(?im)^providers\\s+").containsMatchIn(combinedSoFar)
        if (needsLegacyProvider && !hasProviders) {
            resultLines += "providers legacy default"
        }

        // Support 1024-bit RSA & legacy CA/server certificates unless profile overrides tls-cert-profile
        if (!Regex("(?im)^tls-cert-profile\\s+").containsMatchIn(combinedSoFar)) {
            resultLines += if (server.allowInsecure) "tls-cert-profile insecure" else "tls-cert-profile legacy"
        }

        // Android non-root requires nobind
        if (!Regex("(?im)^nobind\\b").containsMatchIn(combinedSoFar)) {
            resultLines += "nobind"
        }
        if (!Regex("(?im)^persist-key\\b").containsMatchIn(combinedSoFar)) {
            resultLines += "persist-key"
        }

        // Faster multi-remote failover like OpenVPN Connect when connect-timeout is not set
        val remoteCount = Regex("(?im)^remote\\s+").findAll(combinedSoFar).count()
        if (remoteCount > 1 && !Regex("(?im)^connect-timeout\\s+").containsMatchIn(combinedSoFar)) {
            resultLines += "connect-timeout 10"
        }

        if (usesHttpProxyRelay) {
            // TRP Tunnel OpenVPNService proxy directives (without OpenVPN3-only http-retry-max)
            resultLines += "connect-retry 1"
            resultLines += "connect-retry-max 4"
            resultLines += "http-proxy-retry"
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

    private fun formatBlockBody(tag: String, rawBody: String): String {
        val trimmed = rawBody.trim()
        if (tag == "connection") {
            return splitGluedDirectives(trimmed).joinToString("\n")
        }
        if (tag == "http-proxy-user-pass" || tag == "peer-fingerprint") {
            return trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        }
        if (BARE_PEM_REGEX.containsMatchIn(trimmed)) {
            return BARE_PEM_REGEX.replace(trimmed) { match ->
                formatPemBlock(match.groupValues[1].trim(), match.groupValues[2])
            }
        }
        if (tag == "pkcs12" && !trimmed.contains("-----BEGIN")) {
            return wrap64(trimmed.replace(Regex("\\s+"), ""))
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
