package com.example.data.converter

import android.net.Uri
import android.util.Base64
import com.example.data.model.SetupMode
import com.example.data.model.TlsVersionOption
import com.example.data.model.TweakProfile
import com.example.data.model.V2rayNetworkType
import com.example.data.model.V2rayProtocolOption
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object V2RayJsonConverter {

    private const val LOCAL_SOCKS_PORT = 10808

    fun convertUriToJson(rawUri: String): String {
        val trimmed = rawUri.trim()
        require(trimmed.isNotEmpty()) { "V2Ray URI cannot be empty" }

        val proxyOutbound = when {
            trimmed.startsWith("vmess://", ignoreCase = true) -> parseVmessUri(trimmed)
            trimmed.startsWith("vless://", ignoreCase = true) -> parseVlessUri(trimmed)
            trimmed.startsWith("trojan://", ignoreCase = true) -> parseTrojanUri(trimmed)
            else -> throw IllegalArgumentException(
                "Unsupported URI scheme. Expected vmess://, vless://, or trojan://"
            )
        }

        return buildFullXrayConfig(proxyOutbound).toString(2)
    }

    fun buildConfigFromTweak(tweak: TweakProfile): String {
        val address = tweak.v2rayAddress.trim().takeIf { it.isNotEmpty() && it != "[host]" }
            ?: throw IllegalArgumentException("Please enter V2Ray Address or check 'uri' in Custom Tweak setup")
        val port = tweak.v2rayPort.takeIf { it > 0 } ?: 443
        val credential = tweak.v2rayUuid.trim().ifEmpty {
            throw IllegalArgumentException("Please enter V2Ray UUID / Password or check 'uri' in Custom Tweak setup")
        }
        val proto = V2rayProtocolOption.fromString(tweak.v2rayProtocol)
        val network = V2rayNetworkType.entries
            .firstOrNull { it.displayName.equals(tweak.v2rayNetwork, ignoreCase = true) }
            ?.xrayNetwork ?: "ws"
        val security = if (tweak.v2rayTlsEnabled) "tls" else "none"
        val wsHost = tweak.wsHost.trim().takeIf { it.isNotEmpty() && it != "[host]" }.orEmpty()
        val sni = tweak.sniHost.trim().takeIf { it.isNotEmpty() && it != "[host]" }
            ?: wsHost.ifEmpty { address }
        val wsPath = tweak.wsPath.trim().ifEmpty { "/" }

        val settings = when (proto) {
            V2rayProtocolOption.TROJAN -> JSONObject().put(
                "servers",
                JSONArray().put(
                    JSONObject()
                        .put("address", address)
                        .put("port", port)
                        .put("password", credential),
                ),
            )
            V2rayProtocolOption.VMESS -> JSONObject().put(
                "vnext",
                JSONArray().put(
                    JSONObject()
                        .put("address", address)
                        .put("port", port)
                        .put(
                            "users",
                            JSONArray().put(
                                JSONObject()
                                    .put("id", credential)
                                    .put("alterId", 0)
                                    .put("security", "auto"),
                            ),
                        ),
                ),
            )
            V2rayProtocolOption.VLESS -> JSONObject().put(
                "vnext",
                JSONArray().put(
                    JSONObject()
                        .put("address", address)
                        .put("port", port)
                        .put(
                            "users",
                            JSONArray().put(
                                JSONObject()
                                    .put("id", credential)
                                    .put("encryption", "none"),
                            ),
                        ),
                ),
            )
        }

        val streamSettings = buildStreamSettings(
            network = network,
            security = security,
            sni = sni,
            host = wsHost,
            path = wsPath,
            headerType = "none",
            serviceName = wsPath.trimStart('/'),
            alpn = "",
            fp = "",
            pbk = "",
            sid = "",
            spx = "",
            allowInsecure = false,
            tlsVersion = tweak.tlsVersion,
        )

        val proxyOutbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", proto.protocolKey)
            .put("settings", settings)
            .put("streamSettings", streamSettings)

        return buildFullXrayConfig(proxyOutbound).toString(2)
    }

    fun applyTweakToXrayJson(
        baseJson: String,
        tweak: TweakProfile,
        serverHost: String = "",
    ): String {
        val workingJson = if (tweak.v2rayUseUri && tweak.v2rayUri.isNotBlank()) {
            runCatching { convertUriToJson(tweak.v2rayUri.trim()) }.getOrDefault(baseJson)
        } else {
            baseJson
        }
        val root = JSONObject(workingJson)
        val outbounds = root.optJSONArray("outbounds") ?: return workingJson

        var proxyIndex = -1
        for (i in 0 until outbounds.length()) {
            val item = outbounds.optJSONObject(i) ?: continue
            if (item.optString("tag") == "proxy") {
                proxyIndex = i
                break
            }
        }
        if (proxyIndex < 0 && outbounds.length() > 0) {
            proxyIndex = 0
        }
        if (proxyIndex < 0) return workingJson

        val proxyOutbound = outbounds.getJSONObject(proxyIndex)
        val streamSettings = proxyOutbound.optJSONObject("streamSettings") ?: JSONObject().also {
            proxyOutbound.put("streamSettings", it)
        }

        val resolvedServerHost = serverHost.trim()
        fun resolveHostPlaceholder(value: String): String {
            val trimmed = value.trim()
            return if (resolvedServerHost.isNotEmpty()) {
                trimmed.replace("[host]", resolvedServerHost)
            } else if (trimmed == "[host]") {
                ""
            } else {
                trimmed
            }
        }

        val isV2rayTweak = tweak.tunnelType.equals("V2ray", ignoreCase = true) ||
            tweak.setupMode == SetupMode.V2RAY_SNI_OVERRIDE
        val isV2rayProxyPayload = tweak.isV2rayProxyPayloadMode()

        // Apply Address & Port overrides for manual V2Ray tweaks OR V2ray + Proxy Payload Server IP
        if (isV2rayTweak && (!tweak.v2rayUseUri || isV2rayProxyPayload)) {
            val rawAddress = resolveHostPlaceholder(tweak.v2rayAddress)
            val settings = proxyOutbound.optJSONObject("settings")
            val vnextFirst = settings?.optJSONArray("vnext")?.optJSONObject(0)
            val serverFirst = settings?.optJSONArray("servers")?.optJSONObject(0)
            val currentPort = vnextFirst?.optInt("port", 0)?.takeIf { it > 0 }
                ?: serverFirst?.optInt("port", 0)?.takeIf { it > 0 }
                ?: 443
            val (parsedAddr, parsedPort) = parseHostAndOptionalPort(rawAddress, currentPort)
            val targetPort = if (isV2rayProxyPayload) {
                parsedPort
            } else {
                if (rawAddress.contains(":")) parsedPort else tweak.v2rayPort.takeIf { it > 0 } ?: currentPort
            }
            if (parsedAddr.isNotEmpty()) {
                vnextFirst?.put("address", parsedAddr)
                serverFirst?.put("address", parsedAddr)
            }
            if (targetPort > 0) {
                vnextFirst?.put("port", targetPort)
                serverFirst?.put("port", targetPort)
            }
        }

        val overrideSni = resolveHostPlaceholder(tweak.sniHost)
        val overrideWsHost = resolveHostPlaceholder(tweak.wsHost).ifEmpty { overrideSni }
        val overrideWsPath = tweak.wsPath.trim()

        if (isV2rayTweak && !tweak.v2rayUseUri && !isV2rayProxyPayload) {
            val mappedNet = V2rayNetworkType.entries
                .firstOrNull { it.displayName.equals(tweak.v2rayNetwork, ignoreCase = true) }
                ?.xrayNetwork
            if (mappedNet != null) {
                streamSettings.put("network", mappedNet)
            }
            if (!tweak.v2rayTlsEnabled) {
                streamSettings.put("security", "none")
            } else if (streamSettings.optString("security", "none") == "none") {
                streamSettings.put("security", "tls")
            }
        }

        val resolvedTlsVer = TlsVersionOption.fromString(tweak.tlsVersion)
        val shouldApplySni = overrideSni.isNotEmpty() && (
            tweak.setupMode == SetupMode.V2RAY_SNI_OVERRIDE ||
                tweak.setupMode == SetupMode.SSL_SNI ||
                tweak.setupMode == SetupMode.SSL_PAYLOAD ||
                tweak.setupMode == SetupMode.HTTP_PAYLOAD ||
                isV2rayProxyPayload
            )

        if (shouldApplySni && (!isV2rayTweak || isV2rayProxyPayload || tweak.v2rayTlsEnabled)) {
            val security = streamSettings.optString("security")
            when {
                security.equals("reality", ignoreCase = true) -> {
                    val reality = streamSettings.optJSONObject("realitySettings") ?: JSONObject().also {
                        streamSettings.put("realitySettings", it)
                    }
                    reality.put("serverName", overrideSni)
                }
                security.equals("tls", ignoreCase = true) -> {
                    val tls = streamSettings.optJSONObject("tlsSettings") ?: JSONObject().also {
                        streamSettings.put("tlsSettings", it)
                    }
                    tls.put("serverName", overrideSni)
                    if (!isV2rayTweak && tweak.tlsVersion.isNotBlank()) {
                        tls.put("minVersion", resolvedTlsVer.xrayVersion)
                        tls.put("maxVersion", resolvedTlsVer.xrayVersion)
                    }
                }
                else -> {
                    streamSettings.put("security", "tls")
                    val tls = streamSettings.optJSONObject("tlsSettings") ?: JSONObject()
                    tls.put("serverName", overrideSni)
                    tls.put("allowInsecure", false)
                    if (!isV2rayTweak && tweak.tlsVersion.isNotBlank()) {
                        tls.put("minVersion", resolvedTlsVer.xrayVersion)
                        tls.put("maxVersion", resolvedTlsVer.xrayVersion)
                    }
                    streamSettings.put("tlsSettings", tls)
                }
            }
        } else if (!isV2rayTweak &&
            streamSettings.optString("security").equals("tls", ignoreCase = true) &&
            tweak.tlsVersion.isNotBlank()
        ) {
            val tls = streamSettings.optJSONObject("tlsSettings") ?: JSONObject().also {
                streamSettings.put("tlsSettings", it)
            }
            tls.put("minVersion", resolvedTlsVer.xrayVersion)
            tls.put("maxVersion", resolvedTlsVer.xrayVersion)
        }

        val activePayloadType = tweak.effectivePayloadType()
        val isXhttpNeed = activePayloadType.equals("XHTTP", ignoreCase = true)
        val isCdnWsNeed = activePayloadType.equals("Cloudfront", ignoreCase = true) ||
            activePayloadType.equals("Alibaba", ignoreCase = true) ||
            activePayloadType.equals("CF Worker", ignoreCase = true) ||
            activePayloadType.equals("GCP", ignoreCase = true) ||
            activePayloadType.equals("Fastly", ignoreCase = true) ||
            tweak.tunnelType.contains("WS", ignoreCase = true)

        if (isXhttpNeed) {
            streamSettings.put("network", "xhttp")
        } else if (isCdnWsNeed && streamSettings.optString("network", "tcp") == "tcp") {
            streamSettings.put("network", "ws")
        }

        val network = streamSettings.optString("network", "tcp").lowercase()
        when (network) {
            "ws", "httpupgrade" -> {
                val key = if (network == "httpupgrade") "httpupgradeSettings" else "wsSettings"
                val wsSettings = streamSettings.optJSONObject(key) ?: JSONObject().also {
                    streamSettings.put(key, it)
                }
                if (overrideWsPath.isNotEmpty() && overrideWsPath != "/") {
                    wsSettings.put("path", overrideWsPath)
                } else if (!wsSettings.has("path")) {
                    wsSettings.put("path", "/")
                }
                if (overrideWsHost.isNotEmpty()) {
                    if (network == "httpupgrade") {
                        wsSettings.put("host", overrideWsHost)
                    } else {
                        val headers = wsSettings.optJSONObject("headers") ?: JSONObject()
                        headers.put("Host", overrideWsHost)
                        wsSettings.put("headers", headers)
                    }
                }
            }
            "xhttp", "splithttp" -> {
                val xhttpSettings = streamSettings.optJSONObject("xhttpSettings") ?: JSONObject().also {
                    streamSettings.put("xhttpSettings", it)
                }
                xhttpSettings.put("path", overrideWsPath.ifEmpty { "/" })
                if (overrideWsHost.isNotEmpty()) {
                    xhttpSettings.put("host", overrideWsHost)
                }
                if (!xhttpSettings.has("mode")) {
                    xhttpSettings.put("mode", "auto")
                }
            }
            "grpc" -> {
                val grpcSettings = streamSettings.optJSONObject("grpcSettings") ?: JSONObject().also {
                    streamSettings.put("grpcSettings", it)
                }
                if (!grpcSettings.has("serviceName")) {
                    grpcSettings.put("serviceName", overrideWsPath.trimStart('/'))
                }
            }
            "http", "h2" -> {
                val httpSettings = streamSettings.optJSONObject("httpSettings") ?: JSONObject().also {
                    streamSettings.put("httpSettings", it)
                }
                if (overrideWsHost.isNotEmpty()) {
                    httpSettings.put("host", JSONArray().put(overrideWsHost))
                }
                if (overrideWsPath.isNotEmpty() && overrideWsPath != "/") {
                    httpSettings.put("path", overrideWsPath)
                }
            }
            "tcp" -> {
                if (tweak.setupMode == SetupMode.HTTP_PAYLOAD && overrideWsHost.isNotEmpty()) {
                    val tcpSettings = streamSettings.optJSONObject("tcpSettings") ?: JSONObject()
                    val header = tcpSettings.optJSONObject("header") ?: JSONObject()
                    header.put("type", "http")
                    val request = header.optJSONObject("request") ?: JSONObject()
                    val headers = request.optJSONObject("headers") ?: JSONObject()
                    headers.put("Host", JSONArray().put(overrideWsHost))
                    request.put("headers", headers)
                    if (overrideWsPath.isNotEmpty()) {
                        request.put("path", JSONArray().put(overrideWsPath))
                    }
                    header.put("request", request)
                    tcpSettings.put("header", header)
                    streamSettings.put("tcpSettings", tcpSettings)
                }
            }
        }

        return root.toString(2)
    }

    fun parseHostAndOptionalPort(raw: String, fallbackPort: Int): Pair<String, Int> {
        val clean = raw.trim()
        if (clean.isEmpty()) return "" to fallbackPort
        if (clean.startsWith("[")) {
            val close = clean.indexOf(']')
            if (close > 0) {
                val host = clean.substring(1, close).trim()
                val rest = clean.substring(close + 1).trim()
                val port = if (rest.startsWith(":")) {
                    rest.substring(1).trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: fallbackPort
                } else {
                    fallbackPort
                }
                return host to port
            }
        }
        return if (clean.count { it == ':' } == 1) {
            val host = clean.substringBefore(':').trim()
            val port = clean.substringAfter(':').trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: fallbackPort
            host to port
        } else {
            clean to fallbackPort
        }
    }

    fun extractOutboundEndpoint(json: String): Pair<String, Int> {
        val root = JSONObject(json)
        val outbounds = root.optJSONArray("outbounds") ?: return "" to 443
        val proxyOutbound = (0 until outbounds.length())
            .mapNotNull { outbounds.optJSONObject(it) }
            .firstOrNull { it.optString("tag") == "proxy" }
            ?: outbounds.optJSONObject(0)
            ?: return "" to 443
        val settings = proxyOutbound.optJSONObject("settings") ?: return "" to 443
        val endpoint = settings.optJSONArray("vnext")?.optJSONObject(0)
            ?: settings.optJSONArray("servers")?.optJSONObject(0)
            ?: return "" to 443
        val address = endpoint.optString("address", "").trim()
        val port = endpoint.optInt("port", 443).takeIf { it in 1..65535 } ?: 443
        return address to port
    }

    fun rewriteOutboundEndpoint(json: String, address: String, port: Int): String {
        val root = JSONObject(json)
        val outbounds = root.optJSONArray("outbounds") ?: return json
        val proxyOutbound = (0 until outbounds.length())
            .mapNotNull { outbounds.optJSONObject(it) }
            .firstOrNull { it.optString("tag") == "proxy" }
            ?: outbounds.optJSONObject(0)
            ?: return json
        val settings = proxyOutbound.optJSONObject("settings") ?: return json
        val vnextFirst = settings.optJSONArray("vnext")?.optJSONObject(0)
        val serverFirst = settings.optJSONArray("servers")?.optJSONObject(0)
        vnextFirst?.put("address", address)?.put("port", port)
        serverFirst?.put("address", address)?.put("port", port)
        return root.toString(2)
    }

    fun applySettingsToXrayJson(
        baseJson: String,
        localSocksPort: Int,
        sniffingEnabled: Boolean,
        muxEnabled: Boolean,
        muxConcurrency: Int,
        allowInsecure: Boolean,
        routingMode: com.example.data.repository.V2rayRoutingMode,
        domainStrategy: String,
        primaryDns: String,
        secondaryDns: String,
    ): String {
        val root = JSONObject(baseJson)

        // Update local socks inbound port & sniffing
        val inbounds = root.optJSONArray("inbounds")
        if (inbounds != null && inbounds.length() > 0) {
            val socks = inbounds.getJSONObject(0)
            socks.put("port", localSocksPort)
            val sniffing = socks.optJSONObject("sniffing") ?: JSONObject()
            sniffing.put("enabled", sniffingEnabled)
            if (!sniffing.has("destOverride")) {
                sniffing.put("destOverride", JSONArray().put("http").put("tls").put("quic"))
            }
            socks.put("sniffing", sniffing)
        }

        // Enable Xray Core outbound traffic stats so queryAllOutboundTrafficStats() reports real counters
        if (!root.has("stats")) {
            root.put("stats", JSONObject())
        }
        root.put(
            "policy",
            JSONObject().put(
                "system",
                JSONObject()
                    .put("statsOutboundUplink", true)
                    .put("statsOutboundDownlink", true),
            ),
        )

        // Inject real DNS block so Xray resolves web & Telegram domains cleanly
        root.put(
            "dns",
            JSONObject().put(
                "servers",
                JSONArray()
                    .put(primaryDns.ifBlank { "1.1.1.1" })
                    .put(secondaryDns.ifBlank { "8.8.8.8" }),
            ),
        )

        // Apply Mux & allowInsecure to proxy outbound
        val outbounds = root.optJSONArray("outbounds")
        if (outbounds != null && outbounds.length() > 0) {
            val proxy = outbounds.getJSONObject(0)
            if (muxEnabled) {
                proxy.put(
                    "mux",
                    JSONObject()
                        .put("enabled", true)
                        .put("concurrency", muxConcurrency.coerceIn(1, 128)),
                )
            } else {
                proxy.remove("mux")
            }
            if (allowInsecure) {
                val stream = proxy.optJSONObject("streamSettings")
                val tls = stream?.optJSONObject("tlsSettings")
                tls?.put("allowInsecure", true)
            }
        }

        // Apply routing rules
        val rules = JSONArray()
        if (routingMode != com.example.data.repository.V2rayRoutingMode.GLOBAL) {
            rules.put(
                JSONObject()
                    .put("type", "field")
                    .put("ip", JSONArray().put("geoip:private"))
                    .put("outboundTag", "direct"),
            )
        }
        if (routingMode == com.example.data.repository.V2rayRoutingMode.BYPASS_LAN_AND_CN) {
            rules.put(
                JSONObject()
                    .put("type", "field")
                    .put("ip", JSONArray().put("geoip:cn"))
                    .put("outboundTag", "direct"),
            )
            rules.put(
                JSONObject()
                    .put("type", "field")
                    .put("domain", JSONArray().put("geosite:cn"))
                    .put("outboundTag", "direct"),
            )
        }
        root.put(
            "routing",
            JSONObject()
                .put("domainStrategy", domainStrategy.ifBlank { "IPIfNonMatch" })
                .put("rules", rules),
        )

        return root.toString(2)
    }

    private fun parseVmessUri(uri: String): JSONObject {
        val encodedPayload = uri.substringAfter("vmess://").trim()
        val decodedJson = decodeBase64Flexible(encodedPayload)
        val vmess = JSONObject(decodedJson)

        val address = vmess.optString("add").ifEmpty {
            throw IllegalArgumentException("VMess link is missing server address ('add')")
        }
        val port = vmess.optString("port", "443").toIntOrNull() ?: 443
        val uuid = vmess.optString("id").ifEmpty {
            throw IllegalArgumentException("VMess link is missing UUID ('id')")
        }
        val alterId = vmess.optString("aid", "0").toIntOrNull() ?: 0
        val security = vmess.optString("scy", "auto").ifEmpty { "auto" }
        val network = vmess.optString("net", "tcp").ifEmpty { "tcp" }.lowercase()
        val headerType = vmess.optString("type", "none").ifEmpty { "none" }
        val host = vmess.optString("host", "")
        val path = vmess.optString("path", "/")
        val tls = vmess.optString("tls", "")
        val sni = vmess.optString("sni", "").ifEmpty { host }
        val fp = vmess.optString("fp", "")
        val alpn = vmess.optString("alpn", "")
        val allowInsecure = vmess.optBoolean("allowInsecure", false) ||
            vmess.optInt("insecure", 0) == 1

        val userObj = JSONObject()
            .put("id", uuid)
            .put("alterId", alterId)
            .put("security", security)

        val vnextObj = JSONObject()
            .put("address", address)
            .put("port", port)
            .put("users", JSONArray().put(userObj))

        val settings = JSONObject().put("vnext", JSONArray().put(vnextObj))

        val streamSettings = buildStreamSettings(
            network = network,
            security = if (tls.equals("tls", ignoreCase = true)) "tls" else "none",
            sni = sni,
            host = host,
            path = path,
            headerType = headerType,
            serviceName = path,
            alpn = alpn,
            fp = fp,
            pbk = "",
            sid = "",
            spx = "",
            allowInsecure = allowInsecure,
        )

        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vmess")
            .put("settings", settings)
            .put("streamSettings", streamSettings)
    }

    private fun parseVlessUri(rawUri: String): JSONObject {
        val parsed = Uri.parse(rawUri)
        val uuid = parsed.userInfo?.let { urlDecode(it) }?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("VLESS link is missing UUID")
        val host = parsed.host?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("VLESS link is missing server host")
        val port = if (parsed.port > 0) parsed.port else 443

        val params = parseQueryParams(rawUri)
        val encryption = params["encryption"].orEmpty().ifEmpty { "none" }
        val flow = params["flow"].orEmpty()
        val network = params["type"].orEmpty().ifEmpty { "tcp" }.lowercase()
        val security = params["security"].orEmpty().ifEmpty { "none" }.lowercase()
        val sni = params["sni"].orEmpty().ifEmpty { params["peer"].orEmpty() }
        val wsHost = params["host"].orEmpty()
        val path = params["path"].orEmpty().ifEmpty { "/" }
        val headerType = params["headerType"].orEmpty().ifEmpty { "none" }
        val serviceName = params["serviceName"].orEmpty()
        val alpn = params["alpn"].orEmpty()
        val fp = params["fp"].orEmpty()
        val pbk = params["pbk"].orEmpty()
        val sid = params["sid"].orEmpty()
        val spx = params["spx"].orEmpty()
        val allowInsecure = params["allowInsecure"] == "1" ||
            params["allowInsecure"].equals("true", ignoreCase = true)

        val userObj = JSONObject()
            .put("id", uuid)
            .put("encryption", encryption)
        if (flow.isNotEmpty()) {
            userObj.put("flow", flow)
        }

        val vnextObj = JSONObject()
            .put("address", host)
            .put("port", port)
            .put("users", JSONArray().put(userObj))

        val settings = JSONObject().put("vnext", JSONArray().put(vnextObj))

        val streamSettings = buildStreamSettings(
            network = network,
            security = security,
            sni = sni.ifEmpty { wsHost.ifEmpty { host } },
            host = wsHost,
            path = path,
            headerType = headerType,
            serviceName = serviceName,
            alpn = alpn,
            fp = fp,
            pbk = pbk,
            sid = sid,
            spx = spx,
            allowInsecure = allowInsecure,
        )

        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vless")
            .put("settings", settings)
            .put("streamSettings", streamSettings)
    }

    private fun parseTrojanUri(rawUri: String): JSONObject {
        val parsed = Uri.parse(rawUri)
        val password = parsed.userInfo?.let { urlDecode(it) }?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Trojan link is missing password")
        val host = parsed.host?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Trojan link is missing server host")
        val port = if (parsed.port > 0) parsed.port else 443

        val params = parseQueryParams(rawUri)
        val network = params["type"].orEmpty().ifEmpty { "tcp" }.lowercase()
        val security = params["security"].orEmpty().ifEmpty { "tls" }.lowercase()
        val sni = params["sni"].orEmpty().ifEmpty { params["peer"].orEmpty() }.ifEmpty { host }
        val wsHost = params["host"].orEmpty()
        val path = params["path"].orEmpty().ifEmpty { "/" }
        val headerType = params["headerType"].orEmpty().ifEmpty { "none" }
        val serviceName = params["serviceName"].orEmpty()
        val alpn = params["alpn"].orEmpty()
        val fp = params["fp"].orEmpty()
        val pbk = params["pbk"].orEmpty()
        val sid = params["sid"].orEmpty()
        val spx = params["spx"].orEmpty()
        val allowInsecure = params["allowInsecure"] == "1" ||
            params["allowInsecure"].equals("true", ignoreCase = true)

        val serverObj = JSONObject()
            .put("address", host)
            .put("port", port)
            .put("password", password)

        val settings = JSONObject().put("servers", JSONArray().put(serverObj))

        val streamSettings = buildStreamSettings(
            network = network,
            security = security,
            sni = sni,
            host = wsHost,
            path = path,
            headerType = headerType,
            serviceName = serviceName,
            alpn = alpn,
            fp = fp,
            pbk = pbk,
            sid = sid,
            spx = spx,
            allowInsecure = allowInsecure,
        )

        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "trojan")
            .put("settings", settings)
            .put("streamSettings", streamSettings)
    }

    private fun buildStreamSettings(
        network: String,
        security: String,
        sni: String,
        host: String,
        path: String,
        headerType: String,
        serviceName: String,
        alpn: String,
        fp: String,
        pbk: String,
        sid: String,
        spx: String,
        allowInsecure: Boolean,
        tlsVersion: String = "",
    ): JSONObject {
        val stream = JSONObject()
            .put("network", network)
            .put("security", security)

        when (network) {
            "ws" -> {
                val wsSettings = JSONObject().put("path", path.ifEmpty { "/" })
                if (host.isNotEmpty()) {
                    wsSettings.put("headers", JSONObject().put("Host", host))
                }
                stream.put("wsSettings", wsSettings)
            }
            "grpc" -> {
                val grpcSettings = JSONObject()
                    .put("serviceName", serviceName.ifEmpty { path.trimStart('/') })
                    .put("multiMode", false)
                stream.put("grpcSettings", grpcSettings)
            }
            "xhttp", "splithttp" -> {
                val xhttpSettings = JSONObject()
                    .put("path", path.ifEmpty { "/" })
                    .put("mode", "auto")
                if (host.isNotEmpty()) {
                    xhttpSettings.put("host", host)
                }
                stream.put("xhttpSettings", xhttpSettings)
            }
            "http", "h2" -> {
                val httpSettings = JSONObject()
                    .put("path", path.ifEmpty { "/" })
                if (host.isNotEmpty()) {
                    httpSettings.put("host", JSONArray().put(host))
                }
                stream.put("httpSettings", httpSettings)
            }
            "tcp" -> {
                if (headerType.equals("http", ignoreCase = true)) {
                    val headers = JSONObject()
                    if (host.isNotEmpty()) {
                        headers.put("Host", JSONArray().put(host))
                    }
                    val request = JSONObject()
                        .put("version", "1.1")
                        .put("method", "GET")
                        .put("path", JSONArray().put(path.ifEmpty { "/" }))
                        .put("headers", headers)
                    val header = JSONObject()
                        .put("type", "http")
                        .put("request", request)
                    stream.put("tcpSettings", JSONObject().put("header", header))
                } else {
                    stream.put(
                        "tcpSettings",
                        JSONObject().put("header", JSONObject().put("type", "none")),
                    )
                }
            }
        }

        when (security) {
            "tls" -> {
                val tlsSettings = JSONObject()
                    .put("allowInsecure", allowInsecure)
                if (sni.isNotEmpty()) {
                    tlsSettings.put("serverName", sni)
                }
                if (tlsVersion.isNotBlank()) {
                    val resolvedVer = TlsVersionOption.fromString(tlsVersion).xrayVersion
                    tlsSettings.put("minVersion", resolvedVer)
                    tlsSettings.put("maxVersion", resolvedVer)
                }
                if (fp.isNotEmpty()) {
                    tlsSettings.put("fingerprint", fp)
                }
                if (alpn.isNotEmpty()) {
                    val alpnArray = JSONArray()
                    alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach {
                        alpnArray.put(it)
                    }
                    tlsSettings.put("alpn", alpnArray)
                }
                stream.put("tlsSettings", tlsSettings)
            }
            "reality" -> {
                val realitySettings = JSONObject()
                    .put("show", false)
                    .put("fingerprint", fp.ifEmpty { "chrome" })
                if (sni.isNotEmpty()) {
                    realitySettings.put("serverName", sni)
                }
                if (pbk.isNotEmpty()) {
                    realitySettings.put("publicKey", pbk)
                }
                if (sid.isNotEmpty()) {
                    realitySettings.put("shortId", sid)
                }
                if (spx.isNotEmpty()) {
                    realitySettings.put("spiderX", spx)
                }
                stream.put("realitySettings", realitySettings)
            }
        }

        return stream
    }

    private fun buildFullXrayConfig(proxyOutbound: JSONObject): JSONObject {
        val logObj = JSONObject().put("loglevel", "warning")

        val socksInbound = JSONObject()
            .put("tag", "socks-in")
            .put("port", LOCAL_SOCKS_PORT)
            .put("listen", "127.0.0.1")
            .put("protocol", "socks")
            .put(
                "settings",
                JSONObject()
                    .put("auth", "noauth")
                    .put("udp", true)
                    .put("ip", "127.0.0.1"),
            )
            .put(
                "sniffing",
                JSONObject()
                    .put("enabled", true)
                    .put("destOverride", JSONArray().put("http").put("tls").put("quic")),
            )

        val directOutbound = JSONObject()
            .put("tag", "direct")
            .put("protocol", "freedom")
            .put("settings", JSONObject())

        val blockOutbound = JSONObject()
            .put("tag", "block")
            .put("protocol", "blackhole")
            .put("settings", JSONObject())

        val routing = JSONObject()
            .put("domainStrategy", "IPIfNonMatch")
            .put(
                "rules",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "field")
                            .put("ip", JSONArray().put("geoip:private"))
                            .put("outboundTag", "direct"),
                    )
                    .put(
                        JSONObject()
                            .put("type", "field")
                            .put("protocol", JSONArray().put("bittorrent"))
                            .put("outboundTag", "block"),
                    ),
            )

        return JSONObject()
            .put("log", logObj)
            .put("inbounds", JSONArray().put(socksInbound))
            .put("outbounds", JSONArray().put(proxyOutbound).put(directOutbound).put(blockOutbound))
            .put("routing", routing)
    }

    private fun parseQueryParams(rawUri: String): Map<String, String> {
        val withoutFragment = rawUri.substringBefore("#")
        val query = withoutFragment.substringAfter("?", "")
        if (query.isEmpty()) return emptyMap()
        val result = linkedMapOf<String, String>()
        for (pair in query.split("&")) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = urlDecode(pair.substring(0, idx))
                val value = urlDecode(pair.substring(idx + 1))
                result[key] = value
            } else {
                result[urlDecode(pair)] = ""
            }
        }
        return result
    }

    private fun decodeBase64Flexible(input: String): String {
        val sanitized = input
            .replace("\n", "")
            .replace("\r", "")
            .replace(" ", "")
            .replace('-', '+')
            .replace('_', '/')
        val padded = when (sanitized.length % 4) {
            2 -> "$sanitized=="
            3 -> "$sanitized="
            else -> sanitized
        }
        val bytes = Base64.decode(padded, Base64.DEFAULT)
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun urlDecode(value: String): String =
        try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
}
