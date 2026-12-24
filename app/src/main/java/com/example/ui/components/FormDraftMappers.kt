package com.example.ui.components

import com.example.data.model.ProtocolType
import com.example.data.model.ServerNeedType
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TlsVersionOption
import com.example.data.model.TunnelType
import com.example.data.model.TweakProfile
import com.example.data.model.V2rayNetworkType
import com.example.data.model.V2rayProtocolOption
import com.example.data.model.V2rayTypeOption
import com.example.data.repository.FormDraftPrefs

internal val ADD_SERVER_PROTOCOL_PILLS: List<Pair<ProtocolType, String>> = listOf(
    ProtocolType.SSH to "SSH",
    ProtocolType.DNSTT to "DNSTT",
    ProtocolType.HYSTERIA2 to "UDP HYSTERIA",
    ProtocolType.OPENVPN to "OPENVPN",
)

internal fun resolveAddServerInitialProtocol(
    editingServer: ServerProfile?,
    requestedProtocol: ProtocolType,
    draftProtocolName: String,
    allowedProtocols: List<Pair<ProtocolType, String>>,
): ProtocolType {
    val allowedSet = allowedProtocols.map { it.first }.toSet()
    if (editingServer != null) {
        return if (editingServer.protocol in allowedSet) editingServer.protocol else allowedProtocols.first().first
    }
    val fromDraft = draftProtocolName
        .takeIf { it.isNotBlank() }
        ?.let { runCatching { ProtocolType.valueOf(it.trim()) }.getOrNull() }
    return when {
        fromDraft != null && fromDraft in allowedSet -> fromDraft
        requestedProtocol in allowedSet -> requestedProtocol
        else -> allowedProtocols.first().first
    }
}

internal fun applyServerDraftToInitialFields(
    base: InitialServerFields,
    draft: Map<String, String>,
): InitialServerFields {
    if (draft.values.all { it.isEmpty() }) return base
    fun pick(key: String, fallback: String): String =
        draft[key]?.takeIf { it.isNotEmpty() } ?: fallback

    val resolvedServerType = draft[FormDraftPrefs.SRV_SERVER_TYPE]
        ?.takeIf { it.isNotBlank() }
        ?.let { ServerNeedType.fromString(it) }
        ?: base.serverType

    return base.copy(
        serverName = pick(FormDraftPrefs.SRV_NAME, base.serverName),
        subname = pick(FormDraftPrefs.SRV_SUBNAME, base.subname),
        serverType = resolvedServerType,
        host = pick(FormDraftPrefs.SRV_HOST, base.host),
        username = pick(FormDraftPrefs.SRV_USERNAME, base.username),
        password = pick(FormDraftPrefs.SRV_PASSWORD, base.password),
        sshPortText = pick(FormDraftPrefs.SRV_SSH_PORT, base.sshPortText),
        sslPortText = pick(FormDraftPrefs.SRV_SSL_PORT, base.sslPortText),
        tcpPortText = pick(FormDraftPrefs.SRV_TCP_PORT, base.tcpPortText),
        udpPortText = pick(FormDraftPrefs.SRV_UDP_PORT, base.udpPortText),
        ovpnRaw = pick(FormDraftPrefs.SRV_OVPN_RAW, base.ovpnRaw),
        nameserverDomain = pick(FormDraftPrefs.SRV_DNSTT_NS_HOST, base.nameserverDomain),
        dnsttPubKey = pick(FormDraftPrefs.SRV_DNSTT_KEY, base.dnsttPubKey),
        dnsResolver = pick(FormDraftPrefs.SRV_UDP_DNS, base.dnsResolver),
        dohUrl = pick(FormDraftPrefs.SRV_DOH_URL, base.dohUrl),
        obfsPass = pick(FormDraftPrefs.SRV_OBFS, base.obfsPass),
        udpConfigJson = pick(FormDraftPrefs.SRV_UDP_CONFIG_JSON, base.udpConfigJson),
    )
}

internal fun resolveTweakDraftProtocolName(
    draft: Map<String, String>,
): String = draft[FormDraftPrefs.TWK_PROTOCOL].orEmpty()

internal fun applyTweakDraftToInitialFields(
    base: InitialTweakFields,
    draft: Map<String, String>,
): InitialTweakFields {
    if (draft.values.all { it.isEmpty() }) return base
    fun pick(key: String, fallback: String): String =
        draft[key]?.takeIf { it.isNotEmpty() } ?: fallback
    fun pickBool(key: String, fallback: Boolean): Boolean =
        draft[key]?.toBooleanStrictOrNull() ?: fallback

    val tunnelType = draft[FormDraftPrefs.TWK_TUNNEL_MODE]
        ?.takeIf { it.isNotBlank() }
        ?.let { raw ->
            TunnelType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) || it.displayName.equals(raw, ignoreCase = true) }
        } ?: base.tunnelType
    val serverNeed = (draft[FormDraftPrefs.TWK_PAYLOAD_TYPE]?.takeIf { it.isNotBlank() }
        ?: draft[FormDraftPrefs.TWK_SERVER_NEED]?.takeIf { it.isNotBlank() })
        ?.let { raw -> ServerNeedType.fromString(raw) }
        ?: base.serverNeed
    val tlsVersion = draft[FormDraftPrefs.TWK_TLS_VERSION]
        ?.takeIf { it.isNotBlank() }
        ?.let { TlsVersionOption.fromString(it) }
        ?: base.tlsVersion
    val v2rayType = draft[FormDraftPrefs.TWK_V2RAY_TYPE]
        ?.takeIf { it.isNotBlank() }
        ?.let { V2rayTypeOption.fromString(it) }
        ?: base.v2rayType
    val v2rayProtocol = draft[FormDraftPrefs.TWK_V2RAY_PROTOCOL]
        ?.takeIf { it.isNotBlank() }
        ?.let { V2rayProtocolOption.fromString(it) }
        ?: base.v2rayProtocol
    val v2rayNetwork = draft[FormDraftPrefs.TWK_V2RAY_NETWORK]
        ?.takeIf { it.isNotBlank() }
        ?.let { raw ->
            V2rayNetworkType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) || it.displayName.equals(raw, ignoreCase = true) }
        } ?: base.v2rayNetwork

    return base.copy(
        tweakName = pick(FormDraftPrefs.TWK_NAME, base.tweakName),
        tweakInfo = pick(FormDraftPrefs.TWK_INFO, base.tweakInfo),
        tunnelType = tunnelType,
        serverNeed = serverNeed,
        proxyPort = pick(FormDraftPrefs.TWK_PROXY_PORT, base.proxyPort),
        useDefaultProxy = pickBool(FormDraftPrefs.TWK_USE_DEFAULT_PROXY, base.useDefaultProxy),
        customProxy = pick(FormDraftPrefs.TWK_CUSTOM_PROXY, base.customProxy),
        payload = pick(FormDraftPrefs.TWK_PAYLOAD, base.payload),
        autoReplaceHeader = pickBool(FormDraftPrefs.TWK_AUTO_REPLACE_HEADER, base.autoReplaceHeader),
        sniHost = pick(FormDraftPrefs.TWK_SNI_HOST, base.sniHost),
        tlsVersion = tlsVersion,
        udpUpMbpsText = pick(FormDraftPrefs.TWK_UDP_UP_MBPS, base.udpUpMbpsText),
        udpDownMbpsText = pick(FormDraftPrefs.TWK_UDP_DOWN_MBPS, base.udpDownMbpsText),
        udpRecvWindowText = pick(FormDraftPrefs.TWK_UDP_RECV_WINDOW, base.udpRecvWindowText),
        bugDns = pick(FormDraftPrefs.TWK_BUG_DNS, base.bugDns),
        v2rayType = v2rayType,
        v2rayUseUri = pickBool(FormDraftPrefs.TWK_V2RAY_USE_URI, base.v2rayUseUri),
        v2rayUri = pick(FormDraftPrefs.TWK_V2RAY_URI, base.v2rayUri),
        v2rayProtocol = v2rayProtocol,
        v2rayNetwork = v2rayNetwork,
        v2rayUuid = pick(FormDraftPrefs.TWK_V2RAY_UUID, base.v2rayUuid),
        v2rayAddress = pick(FormDraftPrefs.TWK_V2RAY_ADDRESS, base.v2rayAddress),
        v2rayPort = pick(FormDraftPrefs.TWK_V2RAY_PORT, base.v2rayPort),
        v2rayHost = pick(FormDraftPrefs.TWK_V2RAY_HOST, base.v2rayHost),
        v2rayPath = pick(FormDraftPrefs.TWK_V2RAY_PATH, base.v2rayPath),
        v2rayTlsEnabled = pickBool(FormDraftPrefs.TWK_V2RAY_TLS_ENABLED, base.v2rayTlsEnabled),
        v2raySni = pick(FormDraftPrefs.TWK_V2RAY_SNI, base.v2raySni),
    )
}
