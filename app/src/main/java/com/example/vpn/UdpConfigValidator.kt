package com.example.vpn

/**
 * Pure-Kotlin validator and Hysteria v1 -> v2 normalizer for raw `udpconfig.json` setups
 * matching the uploaded DNSTunnelThread / ConfigUtil schema:
 * {
 *   "server": "serverip:port",
 *   "obfs": "",
 *   "auth_str": "username:password",
 *   "up_mbps": 1,
 *   "down_mbps": 2,
 *   "retry": 3,
 *   "retry_interval": 1,
 *   "socks5": { "listen": "127.0.0.1:1080" },
 *   "http": { "listen": "127.0.0.1:8989" },
 *   "insecure": true,
 *   "ca": "",
 *   "recv_window_conn": 196608,
 *   "recv_window": 491520
 * }
 */
object UdpConfigValidator {

    data class UdpRetryPolicy(
        val maxRetries: Int = 3,
        val retryIntervalSeconds: Int = 1,
    )

    data class UdpConfigValidationResult(
        val isValid: Boolean,
        val errors: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
        val retryPolicy: UdpRetryPolicy = UdpRetryPolicy(),
        val serverHost: String = "",
        val serverPortOrRange: String = "",
        val auth: String = "",
        val obfs: String = "",
        val upMbps: Int = 1,
        val downMbps: Int = 2,
        val socks5Listen: String = "",
        val httpListen: String = "",
        val insecure: Boolean = true,
        val ca: String = "",
        val recvWindowConn: Long = 0L,
        val recvWindow: Long = 0L,
        val summary: String = "",
    )

    private val PORT_RANGE_REGEX = Regex("^(\\d{1,5})-(\\d{1,5})$")

    fun parseHostAndPortPart(raw: String): Pair<String, String> {
        val clean = raw.trim().replace('\u2013', '-').replace('\u2014', '-')
        if (clean.isEmpty()) return "" to ""
        if (clean.startsWith("[")) {
            val close = clean.indexOf(']')
            if (close > 0) {
                val host = clean.substring(1, close).trim()
                val rest = clean.substring(close + 1).trim()
                val port = if (rest.startsWith(":")) rest.substring(1).trim() else ""
                return host to port
            }
            return clean to ""
        }
        val colonIdx = clean.lastIndexOf(':')
        return if (colonIdx > 0 && clean.count { it == ':' } == 1) {
            clean.substring(0, colonIdx).trim() to clean.substring(colonIdx + 1).trim()
        } else {
            clean to ""
        }
    }

    fun isValidPortOrRange(portPart: String, allowRange: Boolean = true): Boolean {
        val clean = portPart.trim().replace('\u2013', '-').replace('\u2014', '-')
        val single = clean.toIntOrNull()
        if (single != null) return single in 1..65535
        if (!allowRange) return false
        val m = PORT_RANGE_REGEX.matchEntire(clean) ?: return false
        val start = m.groupValues[1].toIntOrNull() ?: return false
        val end = m.groupValues[2].toIntOrNull() ?: return false
        return start in 1..65535 && end in 1..65535 && start <= end
    }

    fun validateJson(rawJson: String): UdpConfigValidationResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return UdpConfigValidationResult(
                isValid = false,
                errors = listOf("UDP Config JSON is empty."),
            )
        }

        val root = try {
            SimpleJsonParser(trimmed).parseRootObject()
        } catch (e: Exception) {
            return UdpConfigValidationResult(
                isValid = false,
                errors = listOf("Invalid JSON syntax: ${e.message ?: "parse error"}"),
            )
        }

        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        // 1. server ("host:port" or "host:start-end")
        val rawServer = root.stringValue("server").trim()
        val (serverHost, serverPortPart) = parseHostAndPortPart(rawServer)
        if (rawServer.isEmpty()) {
            errors += "Missing required \"server\" field (expected \"host:port\")."
        } else {
            if (serverHost.isEmpty()) {
                errors += "Server host is missing in \"server\"."
            } else if (serverHost.equals("serverip", ignoreCase = true)) {
                warnings += "Replace placeholder \"serverip\" with your real server IP or domain."
            }
            if (serverPortPart.isEmpty()) {
                errors += "Missing port in \"server\" (expected \"host:port\")."
            } else if (serverPortPart.equals("port", ignoreCase = true)) {
                warnings += "Replace placeholder \"port\" with a numeric port (1-65535)."
            } else if (!isValidPortOrRange(serverPortPart, allowRange = true)) {
                errors += "Invalid server port/range \"$serverPortPart\" (expected 1-65535 or start-end)."
            }
        }

        // 2. auth_str / auth
        val authV2 = root.stringValue("auth").trim()
        val authV1 = root.stringValue("auth_str").trim()
        val auth = authV2.ifBlank { authV1 }
        if (auth.isEmpty()) {
            warnings += "Both \"auth_str\" and \"auth\" are empty — server must allow unauthenticated access."
        } else if (auth.equals("username:password", ignoreCase = true)) {
            warnings += "Replace placeholder \"username:password\" with your real credentials."
        }

        // 3. obfs ("" string or v2 salamander object)
        val obfs = when (val obfsVal = root["obfs"]) {
            null -> ""
            is String -> obfsVal.trim()
            is Map<*, *> -> {
                val type = (obfsVal["type"] as? String).orEmpty().trim()
                val sal = obfsVal["salamander"] as? Map<*, *>
                val pass = (sal?.get("password") as? String).orEmpty().trim()
                if (type.isNotBlank() && !type.equals("salamander", ignoreCase = true)) {
                    warnings += "Unknown obfs type \"$type\" (Hysteria2 supports \"salamander\")."
                }
                if (type.equals("salamander", ignoreCase = true) && pass.isEmpty()) {
                    errors += "Obfs type \"salamander\" requires a non-empty password."
                }
                pass
            }
            else -> {
                errors += "\"obfs\" must be a string or a salamander object."
                ""
            }
        }

        // 4. bandwidth (up_mbps / down_mbps or bandwidth.up / bandwidth.down)
        val bwMap = root["bandwidth"] as? Map<*, *>
        val bwUp = (bwMap?.get("up") as? String)?.filter { it.isDigit() }?.toIntOrNull()
        val bwDown = (bwMap?.get("down") as? String)?.filter { it.isDigit() }?.toIntOrNull()
        val upRaw = bwUp ?: root.intValue("up_mbps")
        val downRaw = bwDown ?: root.intValue("down_mbps")
        val upMbps = if (upRaw != null) {
            if (upRaw < 1) {
                errors += "\"up_mbps\" must be at least 1."
                1
            } else {
                upRaw
            }
        } else {
            1
        }
        val downMbps = if (downRaw != null) {
            if (downRaw < 1) {
                errors += "\"down_mbps\" must be at least 1."
                2
            } else {
                downRaw
            }
        } else {
            2
        }

        // 5. retry & retry_interval
        val retryRaw = root.intValue("retry")
        val maxRetries = when {
            retryRaw == null -> 3
            retryRaw < 0 -> {
                errors += "\"retry\" must be >= 0."
                0
            }
            else -> retryRaw.coerceAtMost(10)
        }
        val retryIntervalRaw = root.intValue("retry_interval")
        val retryIntervalSeconds = when {
            retryIntervalRaw == null -> 1
            retryIntervalRaw < 1 -> {
                errors += "\"retry_interval\" must be at least 1 second."
                1
            }
            else -> retryIntervalRaw.coerceAtMost(60)
        }

        // 6. socks5.listen
        val socksMap = root["socks5"] as? Map<*, *>
        val socks5Listen = (socksMap?.get("listen") as? String).orEmpty().trim()
        if (root.containsKey("socks5") && socksMap == null) {
            errors += "\"socks5\" must be an object containing \"listen\"."
        } else if (socks5Listen.isNotEmpty()) {
            val (sHost, sPort) = parseHostAndPortPart(socks5Listen)
            if (sHost.isEmpty() || !isValidPortOrRange(sPort, allowRange = false)) {
                errors += "Invalid \"socks5.listen\" address \"$socks5Listen\" (expected \"127.0.0.1:port\")."
            }
        }

        // 7. http.listen
        val httpMap = root["http"] as? Map<*, *>
        val httpListen = (httpMap?.get("listen") as? String).orEmpty().trim()
        if (root.containsKey("http") && httpMap == null) {
            errors += "\"http\" must be an object containing \"listen\"."
        } else if (httpListen.isNotEmpty()) {
            val (hHost, hPort) = parseHostAndPortPart(httpListen)
            if (hHost.isEmpty() || !isValidPortOrRange(hPort, allowRange = false)) {
                errors += "Invalid \"http.listen\" address \"$httpListen\" (expected \"127.0.0.1:port\")."
            } else if (socks5Listen.isNotEmpty() && httpListen.equals(socks5Listen, ignoreCase = true)) {
                errors += "\"http.listen\" cannot use the same address/port as \"socks5.listen\"."
            }
        }

        // 8. TLS insecure & ca
        val tlsMap = root["tls"] as? Map<*, *>
        val insecure = (tlsMap?.get("insecure") as? Boolean)
            ?: (root["insecure"] as? Boolean)
            ?: true
        val ca = ((tlsMap?.get("ca") as? String) ?: root.stringValue("ca")).trim()

        // 9. recv_window_conn & recv_window
        val quicMap = root["quic"] as? Map<*, *>
        val recvConn = (quicMap?.get("initConnReceiveWindow") as? Number)?.toLong()
            ?: root.longValue("recv_window_conn")
            ?: 0L
        val recvTotal = (quicMap?.get("maxConnReceiveWindow") as? Number)?.toLong()
            ?: (quicMap?.get("initStreamReceiveWindow") as? Number)?.toLong()
            ?: root.longValue("recv_window")
            ?: 0L

        if (root.containsKey("recv_window_conn") && recvConn <= 0L) {
            errors += "\"recv_window_conn\" must be a positive integer."
        }
        if (root.containsKey("recv_window") && recvTotal <= 0L) {
            errors += "\"recv_window\" must be a positive integer."
        }
        if (recvConn > 0L && recvTotal > 0L && recvTotal < recvConn) {
            errors += "\"recv_window\" ($recvTotal) should be >= \"recv_window_conn\" ($recvConn)."
        }

        val summary = if (errors.isEmpty()) {
            buildString {
                append("Valid Hysteria setup • ${upMbps}/${downMbps} Mbps")
                append(" • retry ${maxRetries}x/${retryIntervalSeconds}s")
                if (recvConn > 0L || recvTotal > 0L) {
                    append(" • window ${recvConn}/${recvTotal}")
                }
                if (httpListen.isNotEmpty()) {
                    append(" • HTTP proxy ready")
                }
                if (ca.isEmpty()) {
                    append(" • CA omitted (insecure=$insecure)")
                }
            }
        } else {
            errors.first()
        }

        return UdpConfigValidationResult(
            isValid = errors.isEmpty(),
            errors = errors,
            warnings = warnings,
            retryPolicy = UdpRetryPolicy(maxRetries = maxRetries, retryIntervalSeconds = retryIntervalSeconds),
            serverHost = serverHost,
            serverPortOrRange = serverPortPart,
            auth = auth,
            obfs = obfs,
            upMbps = upMbps,
            downMbps = downMbps,
            socks5Listen = socks5Listen,
            httpListen = httpListen,
            insecure = insecure,
            ca = ca,
            recvWindowConn = recvConn,
            recvWindow = recvTotal,
            summary = summary,
        )
    }

    private fun Map<String, Any?>.stringValue(key: String): String =
        (this[key] as? String).orEmpty()

    private fun Map<String, Any?>.intValue(key: String): Int? =
        when (val v = this[key]) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull()
            else -> null
        }

    private fun Map<String, Any?>.longValue(key: String): Long? =
        when (val v = this[key]) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull()
            else -> null
        }

    /** Minimal pure-Kotlin RFC 8259 JSON parser (avoids android.jar stubbed org.json in JVM tests). */
    private class SimpleJsonParser(private val src: String) {
        private var pos = 0

        fun parseRootObject(): Map<String, Any?> {
            skipWs()
            val obj = parseObject()
            skipWs()
            if (pos != src.length) {
                throw IllegalArgumentException("Unexpected trailing character at index $pos")
            }
            return obj
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (val ch = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> expectLiteral("true", true)
                'f' -> expectLiteral("false", false)
                'n' -> expectLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' at index $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            if (pos >= src.length || src[pos] != '{') {
                throw IllegalArgumentException("Expected '{' at index $pos")
            }
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                if (pos >= src.length || src[pos] != ':') {
                    throw IllegalArgumentException("Expected ':' after key \"$key\" at index $pos")
                }
                pos++
                map[key] = parseValue()
                skipWs()
                if (pos >= src.length) throw IllegalArgumentException("Unterminated object")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = mutableListOf<Any?>()
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list += parseValue()
                skipWs()
                if (pos >= src.length) throw IllegalArgumentException("Unterminated array")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            if (pos >= src.length || src[pos] != '"') {
                throw IllegalArgumentException("Expected '\"' at index $pos")
            }
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Bad unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape \\$esc")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun expectLiteral(lit: String, value: Any?): Any? {
            if (!src.startsWith(lit, pos)) {
                throw IllegalArgumentException("Expected $lit at index $pos")
            }
            pos += lit.length
            return value
        }
    }
}
