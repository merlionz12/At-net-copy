package com.example.ui.components

import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.data.converter.OpenVpnConfigNormalizer
import com.example.data.converter.V2RayJsonConverter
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
import com.example.ui.theme.DarkInkPrimary
import com.example.ui.theme.DarkInkSecondary
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MyApplicationTheme
import com.example.vpn.UdpConfigValidator
import java.util.UUID

internal val DarkDialogSurface = Color(0xFF141B16)
internal val DarkDialogBorder = Color(0xFF2D3F33)

@Composable
internal fun EnsureTransparentDarkDialogWindow() {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window
        window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
    }
}

@Composable
private fun darkOutlinedTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = DarkInkPrimary,
    unfocusedTextColor = DarkInkPrimary,
    disabledTextColor = DarkInkSecondary.copy(alpha = 0.6f),
    focusedContainerColor = Color(0xFF1B241E),
    unfocusedContainerColor = Color(0xFF1A231D),
    disabledContainerColor = Color(0xFF121814),
    cursorColor = EmeraldBright,
    focusedBorderColor = EmeraldBright,
    unfocusedBorderColor = Color(0xFF3A4E41),
    disabledBorderColor = Color(0xFF28372D),
    focusedLabelColor = EmeraldBright,
    unfocusedLabelColor = DarkInkSecondary,
    disabledLabelColor = DarkInkSecondary.copy(alpha = 0.6f),
    focusedTrailingIconColor = DarkInkSecondary,
    unfocusedTrailingIconColor = DarkInkSecondary,
)

private const val DEFAULT_HTTP_WS_PAYLOAD =
    "GET / HTTP/1.1[crlf]Host: [host][crlf]Connection: Upgrade[crlf]User-Agent: [ua][crlf]Upgrade: websocket[crlf][crlf]"

private const val DEFAULT_SSL_WS_PAYLOAD =
    "GET wss://[host] HTTP/1.1[crlf]Host: [host][crlf]Connection: upgrade[crlf]Upgrade: websocket[crlf][crlf]"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> AtNetDropdownField(
    label: String,
    selectedLabel: String,
    options: List<Pair<String, T>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = darkOutlinedTextFieldColors(),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = Color(0xFF1F2A22),
        ) {
            options.forEach { (display, value) ->
                DropdownMenuItem(
                    text = { Text(display, color = MaterialTheme.colorScheme.onSurface) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
        }
    }
}

private enum class TweakProtocolCategory(val displayName: String) {
    OPENVPN("OpenVPN"),
    SSH("SSH"),
    UDP("UDP"),
    SLOW_DNS("Slow DNS"),
    V2RAY("V2Ray"),
    ;

    companion object {
        fun fromTweak(tweak: TweakProfile?, fallbackProtocol: ProtocolType?): TweakProtocolCategory {
            if (tweak != null) {
                return when {
                    tweak.isV2rayTweak() || tweak.tunnelType.equals("V2ray", ignoreCase = true) -> V2RAY
                    tweak.setupMode == SetupMode.HYSTERIA_OBFS ||
                        tweak.targetProtocol == ProtocolType.HYSTERIA2 ||
                        tweak.tunnelType.contains("UDP", ignoreCase = true) -> UDP
                    tweak.setupMode == SetupMode.DNSTT_UDP ||
                        tweak.setupMode == SetupMode.DNSTT_DOH ||
                        tweak.targetProtocol == ProtocolType.DNSTT ||
                        tweak.tunnelType.contains("DNS", ignoreCase = true) -> SLOW_DNS
                    tweak.targetProtocol == ProtocolType.SSH ||
                        (tweak.supportedProtocols.size == 1 && tweak.supportedProtocols.first() == ProtocolType.SSH) -> SSH
                    else -> OPENVPN
                }
            }
            return when (fallbackProtocol) {
                ProtocolType.SSH -> SSH
                ProtocolType.HYSTERIA2 -> UDP
                ProtocolType.DNSTT -> SLOW_DNS
                ProtocolType.V2RAY -> V2RAY
                else -> OPENVPN
            }
        }
    }
}

internal data class InitialServerFields(
    val serverName: String,
    val subname: String,
    val serverType: ServerNeedType,
    val host: String,
    val countryCode: String,
    val tcpPortText: String,
    val udpPortText: String,
    val sslPortText: String,
    val sshPortText: String,
    val username: String,
    val password: String,
    val ovpnRaw: String,
    val nameserverDomain: String,
    val dnsttPubKey: String,
    val dnsResolver: String,
    val dohUrl: String,
    val obfsPass: String,
    val hysteriaPortText: String,
    val portHopping: String,
    val hopIntervalText: String,
    val upMbps: String,
    val downMbps: String,
    val allowInsecure: Boolean,
    val fastOpen: Boolean,
    val udpConfigJson: String,
    val v2rayUri: String,
    val v2rayJsonPreview: String,
)

private fun buildInitialServerFields(
    srv: ServerProfile?,
    resolvedProto: ProtocolType,
    defaultServerType: ServerNeedType = ServerNeedType.NORMAL,
): InitialServerFields {
    val sub = srv?.serverType ?: if (resolvedProto == ProtocolType.HYSTERIA2) "UDP TEST" else ServerNeedType.NORMAL.displayName
    val resolvedSrvType = if (srv != null && srv.supportsServerType()) {
        ServerNeedType.fromString(srv.serverType)
    } else {
        defaultServerType
    }
    val rawHost = if (srv != null) {
        val raw = srv.host.trim()
        if (srv.protocol == ProtocolType.HYSTERIA2 &&
            !raw.contains(':') &&
            srv.portHoppingRange.isNotBlank() &&
            raw.isNotBlank()
        ) {
            "$raw:${srv.portHoppingRange}"
        } else {
            raw
        }
    } else {
        ""
    }
    val parsedUser = if (srv != null && srv.username.isBlank() && srv.password.contains(':')) {
        srv.password.substringBefore(':')
    } else {
        srv?.username.orEmpty()
    }
    val parsedPass = if (srv != null && srv.username.isBlank() && srv.password.contains(':')) {
        srv.password.substringAfter(':')
    } else {
        srv?.password.orEmpty()
    }
    return InitialServerFields(
        serverName = srv?.name.orEmpty(),
        subname = sub,
        serverType = resolvedSrvType,
        host = rawHost,
        countryCode = srv?.countryCode?.ifBlank { "UN" } ?: "UN",
        tcpPortText = (srv?.tcpPort ?: 110).toString(),
        udpPortText = (srv?.udpPort ?: 53).toString(),
        sslPortText = (srv?.sslPort ?: 443).toString(),
        sshPortText = (srv?.tcpPort ?: 22).toString(),
        username = parsedUser,
        password = parsedPass,
        ovpnRaw = srv?.ovpnRawContent.orEmpty(),
        nameserverDomain = srv?.nameserverDomain.orEmpty(),
        dnsttPubKey = srv?.publicKey.orEmpty(),
        dnsResolver = srv?.dnsResolver?.ifBlank { "8.8.8.8" } ?: "8.8.8.8",
        dohUrl = srv?.dohUrl?.ifBlank { "https://dns.google/dns-query" } ?: "https://dns.google/dns-query",
        obfsPass = srv?.obfsPassword.orEmpty(),
        hysteriaPortText = (srv?.udpPort?.takeIf { it > 0 } ?: 443).toString(),
        portHopping = srv?.portHoppingRange?.ifBlank { "20000-50000" } ?: "20000-50000",
        hopIntervalText = (srv?.hopIntervalSeconds ?: 30).toString(),
        upMbps = (srv?.upMbps ?: 50).toString(),
        downMbps = (srv?.downMbps ?: 100).toString(),
        allowInsecure = srv?.allowInsecure ?: true,
        fastOpen = srv?.fastOpen ?: false,
        udpConfigJson = srv?.udpConfigJson.orEmpty(),
        v2rayUri = srv?.v2rayRawUri.orEmpty(),
        v2rayJsonPreview = srv?.v2rayFullJson.orEmpty(),
    )
}

@Composable
fun ServerSetupForm(
    editingServer: ServerProfile? = null,
    initialProtocol: ProtocolType = ProtocolType.OPENVPN,
    initialServerType: ServerNeedType? = null,
    lockedProtocols: Set<ProtocolType>? = null,
    onPreviewXray: (String) -> Result<String>,
    onSave: (ServerProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val editKey = editingServer?.id
    val draftPrefs = remember(context) { FormDraftPrefs(context) }
    val savedDraft = remember(editKey) {
        if (editingServer == null) draftPrefs.loadServerDraft() else emptyMap()
    }
    fun saveDraft(key: String, value: String) {
        if (editingServer == null) {
            draftPrefs.saveServerDraftField(key, value)
        }
    }

    val allowedPillProtocols = remember(lockedProtocols) {
        if (lockedProtocols.isNullOrEmpty()) {
            ADD_SERVER_PROTOCOL_PILLS
        } else {
            ADD_SERVER_PROTOCOL_PILLS.filter { it.first in lockedProtocols }.ifEmpty { ADD_SERVER_PROTOCOL_PILLS }
        }
    }
    val resolvedInitialProtocol = remember(editKey, initialProtocol, allowedPillProtocols) {
        resolveAddServerInitialProtocol(
            editingServer = editingServer,
            requestedProtocol = initialProtocol,
            draftProtocolName = savedDraft[FormDraftPrefs.SRV_PROTOCOL].orEmpty(),
            allowedProtocols = allowedPillProtocols,
        )
    }
    val defaultServerType = remember(editKey, initialServerType) {
        initialServerType ?: ServerNeedType.fromString(draftPrefs.loadServerType())
    }
    val init = remember(editKey, resolvedInitialProtocol, defaultServerType) {
        val base = buildInitialServerFields(editingServer, resolvedInitialProtocol, defaultServerType)
        if (editingServer == null) applyServerDraftToInitialFields(base, savedDraft) else base
    }

    var selectedProtocol by remember(editKey, resolvedInitialProtocol) { mutableStateOf(resolvedInitialProtocol) }
    var serverName by remember(editKey) { mutableStateOf(init.serverName) }
    var subname by remember(editKey) { mutableStateOf(init.subname) }
    var serverType by remember(editKey, initialServerType) {
        mutableStateOf(
            if (editingServer != null) init.serverType else (initialServerType ?: init.serverType),
        )
    }
    var host by remember(editKey) { mutableStateOf(init.host) }

    // Ports & Auth
    var tcpPortText by remember(editKey) { mutableStateOf(init.tcpPortText) }
    var udpPortText by remember(editKey) { mutableStateOf(init.udpPortText) }
    var sslPortText by remember(editKey) { mutableStateOf(init.sslPortText) }
    var sshPortText by remember(editKey) { mutableStateOf(init.sshPortText) }
    var username by remember(editKey) { mutableStateOf(init.username) }
    var password by remember(editKey) { mutableStateOf(init.password) }

    // OpenVPN Certificate / .ovpn Profile
    var ovpnRaw by remember(editKey) { mutableStateOf(init.ovpnRaw) }
    val ovpnSummary = remember(ovpnRaw) {
        if (ovpnRaw.isBlank()) null else OpenVpnConfigNormalizer.summarizeProfile(ovpnRaw)
    }
    fun applyImportedOvpn(rawContent: String, suggestedFilename: String? = null) {
        val normalized = OpenVpnConfigNormalizer.normalizeConfigOrCert(rawContent)
        ovpnRaw = normalized
        saveDraft(FormDraftPrefs.SRV_OVPN_RAW, normalized)
        val summary = OpenVpnConfigNormalizer.summarizeProfile(normalized)
        val firstRemote = summary.remotes.firstOrNull { it.host.isNotBlank() } ?: summary.remotes.firstOrNull()
        if (host.isBlank() && firstRemote != null && firstRemote.host.isNotBlank()) {
            host = firstRemote.host
            saveDraft(FormDraftPrefs.SRV_HOST, host)
        }
        if (firstRemote?.port != null) {
            if (firstRemote.proto?.startsWith("udp", ignoreCase = true) == true) {
                if (udpPortText == "53") {
                    udpPortText = firstRemote.port.toString()
                    saveDraft(FormDraftPrefs.SRV_UDP_PORT, udpPortText)
                }
            } else {
                if (tcpPortText == "110") {
                    tcpPortText = firstRemote.port.toString()
                    saveDraft(FormDraftPrefs.SRV_TCP_PORT, tcpPortText)
                }
            }
        }
        if (serverName.isBlank()) {
            val fromFile = suggestedFilename
                ?.substringBeforeLast('.')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            serverName = fromFile ?: summary.profileName.ifBlank { "Custom OpenVPN" }
            saveDraft(FormDraftPrefs.SRV_NAME, serverName)
        }
    }
    val ovpnPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val fileDisplayName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            }.getOrNull()?.let { content ->
                applyImportedOvpn(content, fileDisplayName)
            }
        }
    }

    // DNSTT Slow DNS
    var nameserverDomain by remember(editKey) { mutableStateOf(init.nameserverDomain) }
    var dnsttPubKey by remember(editKey) { mutableStateOf(init.dnsttPubKey) }
    var dnsResolver by remember(editKey) { mutableStateOf(init.dnsResolver) }
    var dohUrl by remember(editKey) { mutableStateOf(init.dohUrl) }

    // UDP Hysteria
    var obfsPass by remember(editKey) { mutableStateOf(init.obfsPass) }
    var udpConfigJson by remember(editKey) { mutableStateOf(init.udpConfigJson) }
    var udpValidation by remember(editKey) {
        mutableStateOf<UdpConfigValidator.UdpConfigValidationResult?>(null)
    }

    // V2Ray / Xray
    var v2rayUri by remember(editKey) { mutableStateOf(init.v2rayUri) }
    var v2rayJsonPreview by remember(editKey) { mutableStateOf(init.v2rayJsonPreview) }
    var v2rayParseError by remember(editKey) { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Horizontal 1-tap protocol pill selector matching reference screenshot
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            allowedPillProtocols.forEach { (proto, pillLabel) ->
                val isSelected = selectedProtocol == proto
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) Color(0xFF3E3852) else Color.Transparent,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) Color(0xFF7B73A1) else Color(0xFF3A4E41),
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            selectedProtocol = proto
                            saveDraft(FormDraftPrefs.SRV_PROTOCOL, proto.name)
                            if (proto == ProtocolType.HYSTERIA2 && (subname.isBlank() || subname == "WS Server")) {
                                subname = "UDP TEST"
                                saveDraft(FormDraftPrefs.SRV_SUBNAME, subname)
                            } else if (proto != ProtocolType.HYSTERIA2 && subname == "UDP TEST") {
                                subname = "WS Server"
                                saveDraft(FormDraftPrefs.SRV_SUBNAME, subname)
                            }
                        }
                        .testTag("server_proto_pill_${proto.name.lowercase()}"),
                ) {
                    Text(
                        text = pillLabel,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelected) Color.White else DarkInkPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        OutlinedTextField(
            value = serverName,
            onValueChange = {
                serverName = it
                saveDraft(FormDraftPrefs.SRV_NAME, it)
            },
            label = { Text("Server Name") },
            colors = darkOutlinedTextFieldColors(),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("create_server_name_input"),
        )

        when (selectedProtocol) {
            ProtocolType.OPENVPN, ProtocolType.SSH -> {
                AtNetDropdownField(
                    label = "Server Type",
                    selectedLabel = serverType.displayName,
                    options = ServerNeedType.SELECTABLE_TYPES.map { it.displayName to it },
                    onSelect = { selected ->
                        serverType = selected
                        subname = selected.displayName
                        if (editingServer == null) {
                            draftPrefs.saveServerType(selected.displayName)
                            saveDraft(FormDraftPrefs.SRV_SUBNAME, selected.displayName)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_server_type_spinner"),
                )
            }
            ProtocolType.HYSTERIA2 -> {
                OutlinedTextField(
                    value = subname,
                    onValueChange = {
                        subname = it
                        saveDraft(FormDraftPrefs.SRV_SUBNAME, it)
                    },
                    label = { Text("Subname") },
                    placeholder = { Text("e.g. UDP TEST") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_server_subname_input"),
                )
            }
            ProtocolType.DNSTT, ProtocolType.V2RAY -> Unit
        }

        OutlinedTextField(
            value = host,
            onValueChange = {
                host = it
                saveDraft(FormDraftPrefs.SRV_HOST, it)
            },
            label = { Text("Server IP/Host") },
            placeholder = {
                Text(
                    if (selectedProtocol == ProtocolType.HYSTERIA2) {
                        "e.g. fudp1.focusapps.site:20000-50000"
                    } else {
                        "e.g. server1~server2"
                    },
                )
            },
            colors = darkOutlinedTextFieldColors(),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("create_server_host_input"),
        )

        when (selectedProtocol) {
            ProtocolType.HYSTERIA2 -> {
                OutlinedTextField(
                    value = obfsPass,
                    onValueChange = {
                        obfsPass = it
                        saveDraft(FormDraftPrefs.SRV_OBFS, it)
                    },
                    label = { Text("Obfs") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("udp_hysteria_obfs_input"),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            saveDraft(FormDraftPrefs.SRV_USERNAME, it)
                        },
                        label = { Text("Username") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("udp_hysteria_username_input"),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            saveDraft(FormDraftPrefs.SRV_PASSWORD, it)
                        },
                        label = { Text("Password") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("udp_hysteria_password_input"),
                    )
                }

                UdpConfigJsonEditor(
                    udpConfigJson = udpConfigJson,
                    validation = udpValidation,
                    onJsonChange = {
                        udpConfigJson = it
                        saveDraft(FormDraftPrefs.SRV_UDP_CONFIG_JSON, it)
                        udpValidation = null
                    },
                    onValidate = {
                        val res = UdpConfigValidator.validateJson(udpConfigJson)
                        udpValidation = res
                        if (res.isValid) {
                            if (host.isBlank() && res.serverHost.isNotBlank() &&
                                !res.serverHost.equals("serverip", ignoreCase = true)
                            ) {
                                host = if (res.serverPortOrRange.isNotBlank() &&
                                    !res.serverPortOrRange.equals("port", ignoreCase = true)
                                ) {
                                    "${res.serverHost}:${res.serverPortOrRange}"
                                } else {
                                    res.serverHost
                                }
                                saveDraft(FormDraftPrefs.SRV_HOST, host)
                            }
                            if (obfsPass.isBlank() && res.obfs.isNotBlank()) {
                                obfsPass = res.obfs
                                saveDraft(FormDraftPrefs.SRV_OBFS, obfsPass)
                            }
                            if (username.isBlank() && password.isBlank() &&
                                res.auth.isNotBlank() &&
                                !res.auth.equals("username:password", ignoreCase = true)
                            ) {
                                if (res.auth.contains(':')) {
                                    username = res.auth.substringBefore(':')
                                    password = res.auth.substringAfter(':')
                                } else {
                                    password = res.auth
                                }
                                saveDraft(FormDraftPrefs.SRV_USERNAME, username)
                                saveDraft(FormDraftPrefs.SRV_PASSWORD, password)
                            }
                        }
                    },
                )
            }

            ProtocolType.OPENVPN -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            saveDraft(FormDraftPrefs.SRV_USERNAME, it)
                        },
                        label = { Text("Username") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            saveDraft(FormDraftPrefs.SRV_PASSWORD, it)
                        },
                        label = { Text("Password") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = tcpPortText,
                        onValueChange = {
                            tcpPortText = it
                            saveDraft(FormDraftPrefs.SRV_TCP_PORT, it)
                        },
                        label = { Text("TCP Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = udpPortText,
                        onValueChange = {
                            udpPortText = it
                            saveDraft(FormDraftPrefs.SRV_UDP_PORT, it)
                        },
                        label = { Text("UDP Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = sslPortText,
                        onValueChange = {
                            sslPortText = it
                            saveDraft(FormDraftPrefs.SRV_SSL_PORT, it)
                        },
                        label = { Text("SSL Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = ovpnRaw,
                    onValueChange = {
                        ovpnRaw = it
                        saveDraft(FormDraftPrefs.SRV_OVPN_RAW, it)
                    },
                    label = { Text("OpenVPN Certificate / .ovpn Profile") },
                    placeholder = { Text("Import .ovpn file, <ca>...</ca>, or PEM certificate") },
                    colors = darkOutlinedTextFieldColors(),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = {
                                val pasted = clipboard.getText()?.text.orEmpty()
                                if (pasted.isNotBlank()) applyImportedOvpn(pasted)
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = "Paste OpenVPN certificate",
                                )
                            }
                            IconButton(onClick = { ovpnPicker.launch(arrayOf("*/*")) }) {
                                Icon(
                                    imageVector = Icons.Rounded.FileOpen,
                                    contentDescription = "Import .ovpn file",
                                )
                            }
                        }
                    },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ovpn_certificate_input"),
                )
                if (ovpnSummary != null) {
                    val tags = buildList {
                        if (ovpnSummary.hasCa) add("CA")
                        if (ovpnSummary.hasClientCert) add("Cert")
                        if (ovpnSummary.hasPrivateKey) add("Key")
                        if (ovpnSummary.hasTlsCrypt) add("TLS-Crypt")
                        else if (ovpnSummary.hasTlsAuth) add("TLS-Auth")
                        if (ovpnSummary.hasPkcs12) add("PKCS12")
                        if (ovpnSummary.requiresCredentials) add("User/Pass")
                    }
                    val firstEp = ovpnSummary.remotes.firstOrNull { it.host.isNotBlank() }
                        ?: ovpnSummary.remotes.firstOrNull()
                    val epLabel = if (firstEp != null) {
                        val h = firstEp.host.ifBlank { host.ifBlank { "auto" } }
                        val p = firstEp.port?.toString() ?: tcpPortText
                        val pr = firstEp.proto?.uppercase() ?: "UDP/TCP"
                        val extraCount = (ovpnSummary.remotes.size - 1).coerceAtLeast(0)
                        val suffix = if (extraCount > 0) " (+$extraCount failover)" else ""
                        "$h:$p • $pr$suffix"
                    } else {
                        "Direct / Certificate Profile"
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF101913),
                        border = BorderStroke(1.dp, DarkDialogBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Parsed .ovpn: $epLabel",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldBright,
                            )
                            val detailParts = buildList {
                                if (tags.isNotEmpty()) add("Blocks: ${tags.joinToString(", ")}")
                                if (ovpnSummary.cipher.isNotBlank()) add("Cipher: ${ovpnSummary.cipher}")
                                if (ovpnSummary.compression.isNotBlank()) add("Comp: ${ovpnSummary.compression}")
                            }
                            if (detailParts.isNotEmpty()) {
                                Text(
                                    text = detailParts.joinToString(" • "),
                                    fontSize = 11.sp,
                                    color = DarkInkSecondary,
                                )
                            }
                        }
                    }
                }
            }

            ProtocolType.SSH -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            saveDraft(FormDraftPrefs.SRV_USERNAME, it)
                        },
                        label = { Text("Username") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            saveDraft(FormDraftPrefs.SRV_PASSWORD, it)
                        },
                        label = { Text("Password") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = sshPortText,
                        onValueChange = {
                            sshPortText = it
                            saveDraft(FormDraftPrefs.SRV_SSH_PORT, it)
                        },
                        label = { Text("SSH Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = sslPortText,
                        onValueChange = {
                            sslPortText = it
                            saveDraft(FormDraftPrefs.SRV_SSL_PORT, it)
                        },
                        label = { Text("SSL Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            ProtocolType.DNSTT -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            saveDraft(FormDraftPrefs.SRV_USERNAME, it)
                        },
                        label = { Text("Username") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            saveDraft(FormDraftPrefs.SRV_PASSWORD, it)
                        },
                        label = { Text("Password") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = nameserverDomain,
                    onValueChange = {
                        nameserverDomain = it
                        saveDraft(FormDraftPrefs.SRV_DNSTT_NS_HOST, it)
                    },
                    label = { Text("Slow DNS NS Host") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = dnsttPubKey,
                    onValueChange = {
                        dnsttPubKey = it
                        saveDraft(FormDraftPrefs.SRV_DNSTT_KEY, it)
                    },
                    label = { Text("Slow DNS KEY") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = sshPortText,
                        onValueChange = {
                            sshPortText = it
                            saveDraft(FormDraftPrefs.SRV_SSH_PORT, it)
                        },
                        label = { Text("SSH Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = dnsResolver,
                        onValueChange = {
                            dnsResolver = it
                            saveDraft(FormDraftPrefs.SRV_UDP_DNS, it)
                        },
                        label = { Text("UDP DNS") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = dohUrl,
                    onValueChange = {
                        dohUrl = it
                        saveDraft(FormDraftPrefs.SRV_DOH_URL, it)
                    },
                    label = { Text("DoH URL") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            ProtocolType.V2RAY -> {
                OutlinedTextField(
                    value = v2rayUri,
                    onValueChange = {
                        v2rayUri = it
                        v2rayParseError = null
                    },
                    label = { Text("vmess://, vless://, or trojan:// URI") },
                    colors = darkOutlinedTextFieldColors(),
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("v2ray_uri_input"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val pasted = clipboard.getText()?.text.orEmpty()
                            if (pasted.isNotBlank()) v2rayUri = pasted
                        },
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paste")
                    }
                    Button(
                        onClick = {
                            onPreviewXray(v2rayUri)
                                .onSuccess { json ->
                                    v2rayJsonPreview = json
                                    v2rayParseError = null
                                }
                                .onFailure { err ->
                                    v2rayParseError = err.message ?: "Invalid V2Ray URI"
                                }
                        },
                        modifier = Modifier.testTag("convert_xray_json_button"),
                    ) {
                        Text("Convert Xray")
                    }
                }
                if (v2rayParseError != null) {
                    Text(
                        text = v2rayParseError!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (v2rayJsonPreview.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF0E1410),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = v2rayJsonPreview,
                            fontFamily = JetBrainsMono,
                            fontSize = 10.sp,
                            color = Color(0xFFCCE7D3),
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.size(4.dp))

        Button(
            onClick = {
                val normalizedOvpn = if (selectedProtocol == ProtocolType.OPENVPN && ovpnRaw.isNotBlank()) {
                    OpenVpnConfigNormalizer.normalizeConfigOrCert(ovpnRaw)
                } else {
                    ovpnRaw.trim()
                }
                val ovpnEndpoint = if (selectedProtocol == ProtocolType.OPENVPN && normalizedOvpn.isNotBlank()) {
                    OpenVpnConfigNormalizer.extractRemoteEndpoint(normalizedOvpn)
                } else {
                    null
                }
                val parsedHost = when {
                    host.isNotBlank() -> host.trim()
                    ovpnEndpoint != null && ovpnEndpoint.host.isNotBlank() -> ovpnEndpoint.host
                    selectedProtocol == ProtocolType.V2RAY && v2rayUri.isNotBlank() ->
                        runCatching { Uri.parse(v2rayUri.trim()).host.orEmpty() }
                            .getOrDefault("")
                    else -> host.trim()
                }
                val finalJson = if (selectedProtocol == ProtocolType.V2RAY && v2rayUri.isNotBlank()) {
                    runCatching { V2RayJsonConverter.convertUriToJson(v2rayUri.trim()) }
                        .getOrDefault(v2rayJsonPreview)
                } else {
                    v2rayJsonPreview
                }
                val sshPort = sshPortText.toIntOrNull() ?: 22
                val tcp = when {
                    selectedProtocol == ProtocolType.SSH || selectedProtocol == ProtocolType.DNSTT -> sshPort
                    selectedProtocol == ProtocolType.OPENVPN && tcpPortText == "110" && ovpnEndpoint?.port != null ->
                        ovpnEndpoint.port
                    else -> tcpPortText.toIntOrNull() ?: selectedProtocol.defaultPort
                }
                val defaultHy2Port = init.hysteriaPortText.toIntOrNull() ?: 443
                val detailedCandidates = ServerProfile(
                    id = "tmp",
                    name = "",
                    countryCode = "UN",
                    protocol = selectedProtocol,
                    host = parsedHost,
                    port = defaultHy2Port,
                ).parseHostCandidatesDetailed()
                val firstCand = detailedCandidates.firstOrNull()
                val effectiveHopRange = when {
                    firstCand?.portRange?.isNotBlank() == true -> firstCand.portRange
                    selectedProtocol == ProtocolType.HYSTERIA2 ->
                        init.portHopping.trim().replace('\u2013', '-').replace('\u2014', '-')
                    else -> ""
                }
                val udp = when (selectedProtocol) {
                    ProtocolType.HYSTERIA2 -> firstCand?.port ?: defaultHy2Port
                    else -> udpPortText.toIntOrNull() ?: 53
                }
                val ssl = when (selectedProtocol) {
                    ProtocolType.HYSTERIA2 -> firstCand?.port ?: defaultHy2Port
                    else -> sslPortText.toIntOrNull() ?: 443
                }
                val primaryPort = when (selectedProtocol) {
                    ProtocolType.HYSTERIA2, ProtocolType.V2RAY -> ssl
                    ProtocolType.DNSTT -> udp
                    ProtocolType.OPENVPN -> ovpnEndpoint?.port ?: firstCand?.port ?: tcp
                    else -> firstCand?.port ?: tcp
                }

                val rawUdpJson = if (selectedProtocol == ProtocolType.HYSTERIA2) udpConfigJson.trim() else ""
                val udpCheck = if (rawUdpJson.isNotBlank()) UdpConfigValidator.validateJson(rawUdpJson) else null
                if (udpCheck != null && !udpCheck.isValid) {
                    udpValidation = udpCheck
                    return@Button
                }
                val finalUpMbps = udpCheck?.upMbps ?: (init.upMbps.toIntOrNull() ?: 50)
                val finalDownMbps = udpCheck?.downMbps ?: (init.downMbps.toIntOrNull() ?: 100)
                val finalAllowInsecure = udpCheck?.insecure ?: init.allowInsecure
                val effectiveHost = if (parsedHost.isBlank() && udpCheck != null && udpCheck.serverHost.isNotBlank()) {
                    if (udpCheck.serverPortOrRange.isNotBlank()) {
                        "${udpCheck.serverHost}:${udpCheck.serverPortOrRange}"
                    } else {
                        udpCheck.serverHost
                    }
                } else {
                    parsedHost
                }

                if (editingServer == null) {
                    draftPrefs.clearServerDraft()
                }
                onSave(
                    ServerProfile(
                        id = editingServer?.id ?: "custom_${UUID.randomUUID()}",
                        name = serverName.trim().ifBlank { "Custom ${selectedProtocol.badgeLabel} Server" },
                        countryCode = init.countryCode,
                        isCustom = true,
                        protocol = selectedProtocol,
                        serverType = when (selectedProtocol) {
                            ProtocolType.OPENVPN, ProtocolType.SSH -> serverType.displayName
                            ProtocolType.HYSTERIA2 -> subname.trim().ifBlank { "UDP TEST" }
                            ProtocolType.DNSTT, ProtocolType.V2RAY -> ""
                        },
                        host = effectiveHost,
                        port = primaryPort,
                        tcpPort = tcp,
                        udpPort = udp,
                        sslPort = ssl,
                        username = username.trim(),
                        password = password.trim(),
                        ovpnRawContent = normalizedOvpn,
                        dnsResolver = dnsResolver.trim(),
                        dohUrl = dohUrl.trim(),
                        nameserverDomain = nameserverDomain.trim(),
                        publicKey = dnsttPubKey.trim(),
                        portHoppingRange = effectiveHopRange,
                        hopIntervalSeconds = (init.hopIntervalText.toIntOrNull() ?: 30).coerceIn(5, 3600),
                        obfsPassword = obfsPass.trim(),
                        upMbps = finalUpMbps,
                        downMbps = finalDownMbps,
                        allowInsecure = finalAllowInsecure,
                        fastOpen = init.fastOpen,
                        udpConfigJson = rawUdpJson,
                        v2rayRawUri = v2rayUri.trim(),
                        v2rayFullJson = finalJson,
                    ),
                )
            },
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = EmeraldBright,
                contentColor = Color(0xFF0A140D),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .testTag("save_custom_server_button"),
        ) {
            Text(
                text = if (editingServer != null) "Update Server" else "Save Server",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun UdpConfigJsonEditor(
    udpConfigJson: String,
    validation: UdpConfigValidator.UdpConfigValidationResult?,
    onJsonChange: (String) -> Unit,
    onValidate: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = udpConfigJson,
            onValueChange = onJsonChange,
            label = { Text("UDP Config JSON (optional)") },
            placeholder = {
                Text(
                    "{\"server\":\"ip:port\",\"obfs\":\"\",\"auth_str\":\"user:pass\",\"up_mbps\":1,\"down_mbps\":2,\"retry\":3,\"retry_interval\":1,\"socks5\":{\"listen\":\"127.0.0.1:1080\"},\"http\":{\"listen\":\"127.0.0.1:8989\"},\"insecure\":true,\"ca\":\"\",\"recv_window_conn\":196608,\"recv_window\":491520}",
                    fontSize = 11.sp,
                )
            },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
            colors = darkOutlinedTextFieldColors(),
            minLines = 3,
            maxLines = 8,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("udp_config_json_input"),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onValidate,
                enabled = udpConfigJson.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, EmeraldBright.copy(alpha = 0.6f)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("udp_validate_json_button"),
            ) {
                Text("Validate UDP JSON", color = EmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            if (udpConfigJson.isNotBlank()) {
                TextButton(
                    onClick = { onJsonChange("") },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text("Clear", color = DarkInkSecondary, fontSize = 12.sp)
                }
            }
        }
        if (validation != null) {
            val borderColor = when {
                !validation.isValid -> Color(0xFFEF5350)
                validation.warnings.isNotEmpty() -> Color(0xFFFFB74D)
                else -> EmeraldBright
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = borderColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, borderColor.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("udp_json_validation_status"),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (validation.isValid) validation.summary else "Validation failed",
                        color = borderColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    validation.errors.forEach { err ->
                        Text(text = "• $err", color = Color(0xFFFF8A80), fontSize = 11.sp)
                    }
                    validation.warnings.forEach { warn ->
                        Text(text = "• $warn", color = Color(0xFFFFD180), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun CustomServerEditorDialog(
    editingServer: ServerProfile? = null,
    initialProtocol: ProtocolType = ProtocolType.OPENVPN,
    onPreviewXray: (String) -> Result<String>,
    onSave: (ServerProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)

    MyApplicationTheme(darkTheme = true) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            EnsureTransparentDarkDialogWindow()
            MyApplicationTheme(darkTheme = true) {
                CompositionLocalProvider(LocalContentColor provides DarkInkPrimary) {
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 24.dp)
                            .navigationBarsPadding()
                            .imePadding(),
                        shape = RoundedCornerShape(28.dp),
                        color = DarkDialogSurface,
                        contentColor = DarkInkPrimary,
                        tonalElevation = 0.dp,
                        border = BorderStroke(1.dp, DarkDialogBorder),
                        shadowElevation = 14.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 680.dp)
                                .padding(horizontal = 20.dp, vertical = 18.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (editingServer != null) "Edit Server" else "Add Server",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = DarkInkPrimary,
                                )
                                TextButton(onClick = onDismiss) {
                                    Text("Close")
                                }
                            }

                            Spacer(Modifier.size(8.dp))

                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                ServerSetupForm(
                                    editingServer = editingServer,
                                    initialProtocol = initialProtocol,
                                    onPreviewXray = onPreviewXray,
                                    onSave = onSave,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal data class InitialTweakFields(
    val tweakName: String,
    val tweakInfo: String,
    val tunnelType: TunnelType,
    val serverNeed: ServerNeedType,
    val proxyPort: String,
    val useDefaultProxy: Boolean,
    val customProxy: String,
    val payload: String,
    val autoReplaceHeader: Boolean,
    val sniHost: String,
    val tlsVersion: TlsVersionOption,
    val udpUpMbpsText: String,
    val udpDownMbpsText: String,
    val udpRecvWindowText: String,
    val v2rayType: V2rayTypeOption,
    val v2rayUseUri: Boolean,
    val v2rayUri: String,
    val v2rayProtocol: V2rayProtocolOption,
    val v2rayUuid: String,
    val v2rayNetwork: V2rayNetworkType,
    val v2rayTlsEnabled: Boolean,
    val v2rayAddress: String,
    val v2rayPort: String,
    val v2rayHost: String,
    val v2rayPath: String,
    val v2raySni: String,
    val bugDns: String,
)

private fun buildInitialTweakFields(twk: TweakProfile?): InitialTweakFields {
    val tType = if (twk != null) {
        TunnelType.entries.firstOrNull { it.displayName.equals(twk.tunnelType, ignoreCase = true) }
            ?: TunnelType.entries.firstOrNull { it.setupMode == twk.setupMode }
            ?: TunnelType.HTTP_WS_PROXY
    } else {
        TunnelType.HTTP_WS_PROXY
    }
    val sNeed = if (twk != null) {
        ServerNeedType.fromString(twk.effectivePayloadType())
    } else {
        ServerNeedType.NORMAL
    }
    val v2Net = if (twk != null) {
        V2rayNetworkType.entries.firstOrNull { it.displayName.equals(twk.v2rayNetwork, ignoreCase = true) }
            ?: V2rayNetworkType.WEBSOCKET
    } else {
        V2rayNetworkType.WEBSOCKET
    }
    return InitialTweakFields(
        tweakName = twk?.name.orEmpty(),
        tweakInfo = twk?.tweakInfo.orEmpty(),
        tunnelType = tType,
        serverNeed = sNeed,
        proxyPort = (twk?.remoteProxyPort?.takeIf { it > 0 } ?: 80).toString(),
        useDefaultProxy = twk?.useDefaultProxy ?: false,
        customProxy = twk?.remoteProxyHost.orEmpty(),
        payload = twk?.customPayload?.ifBlank { DEFAULT_HTTP_WS_PAYLOAD } ?: DEFAULT_HTTP_WS_PAYLOAD,
        autoReplaceHeader = twk?.autoReplaceHeader ?: true,
        sniHost = twk?.sniHost.orEmpty(),
        tlsVersion = TlsVersionOption.fromString(twk?.tlsVersion),
        udpUpMbpsText = (twk?.udpUpMbps ?: 2).toString(),
        udpDownMbpsText = (twk?.udpDownMbps ?: 4).toString(),
        udpRecvWindowText = (twk?.udpRecvWindowConn ?: 196608L).toString(),
        v2rayType = V2rayTypeOption.fromString(twk?.v2rayType),
        v2rayUseUri = twk?.v2rayUseUri ?: false,
        v2rayUri = twk?.v2rayUri.orEmpty(),
        v2rayProtocol = V2rayProtocolOption.fromString(twk?.v2rayProtocol),
        v2rayUuid = twk?.v2rayUuid.orEmpty(),
        v2rayNetwork = v2Net,
        v2rayTlsEnabled = twk?.v2rayTlsEnabled ?: true,
        v2rayAddress = twk?.v2rayAddress.orEmpty(),
        v2rayPort = (twk?.v2rayPort?.takeIf { it > 0 } ?: 443).toString(),
        v2rayHost = twk?.wsHost.orEmpty(),
        v2rayPath = twk?.wsPath?.ifBlank { "/" } ?: "/",
        v2raySni = twk?.sniHost.orEmpty(),
        bugDns = twk?.bugDns.orEmpty(),
    )
}

@Composable
fun TweakSetupForm(
    editingTweak: TweakProfile? = null,
    initialProtocol: ProtocolType? = null,
    onSave: (TweakProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val editKey = editingTweak?.id
    val draftPrefs = remember(context) { FormDraftPrefs(context) }
    val savedDraft = remember(editKey) {
        if (editingTweak == null) draftPrefs.loadTweakDraft() else emptyMap()
    }
    fun saveDraft(key: String, value: String) {
        if (editingTweak == null) {
            draftPrefs.saveTweakDraftField(key, value)
        }
    }

    val initialCategory = remember(editKey, initialProtocol) {
        if (editingTweak == null) {
            val draftProto = resolveTweakDraftProtocolName(savedDraft)
            TweakProtocolCategory.entries.firstOrNull {
                it.name.equals(draftProto, ignoreCase = true) || it.displayName.equals(draftProto, ignoreCase = true)
            } ?: TweakProtocolCategory.fromTweak(null, initialProtocol)
        } else {
            TweakProtocolCategory.fromTweak(editingTweak, initialProtocol)
        }
    }
    val init = remember(editKey) {
        val base = buildInitialTweakFields(editingTweak)
        if (editingTweak == null) applyTweakDraftToInitialFields(base, savedDraft) else base
    }

    var protocolCategory by remember(editKey, initialCategory) { mutableStateOf(initialCategory) }
    var tweakName by remember(editKey) { mutableStateOf(init.tweakName) }
    var tweakInfo by remember(editKey) { mutableStateOf(init.tweakInfo) }
    var tunnelType by remember(editKey) { mutableStateOf(init.tunnelType) }
    var serverNeed by remember(editKey) { mutableStateOf(init.serverNeed) }

    // Proxy & Payload & SSL
    var proxyPort by remember(editKey) { mutableStateOf(init.proxyPort) }
    var useDefaultProxy by remember(editKey) { mutableStateOf(init.useDefaultProxy) }
    var customProxy by remember(editKey) { mutableStateOf(init.customProxy) }
    var payload by remember(editKey) { mutableStateOf(init.payload) }
    var autoReplaceHeader by remember(editKey) { mutableStateOf(init.autoReplaceHeader) }
    var sniHost by remember(editKey) { mutableStateOf(init.sniHost) }
    var tlsVersion by remember(editKey) { mutableStateOf(init.tlsVersion) }

    // UDP Hysteria Preset Tuning (matching Screenshot 2)
    var udpUpMbpsText by remember(editKey) { mutableStateOf(init.udpUpMbpsText) }
    var udpDownMbpsText by remember(editKey) { mutableStateOf(init.udpDownMbpsText) }
    var udpRecvWindowText by remember(editKey) { mutableStateOf(init.udpRecvWindowText) }

    // V2ray Tweak
    var v2rayType by remember(editKey) { mutableStateOf(init.v2rayType) }
    var v2rayUseUri by remember(editKey) { mutableStateOf(init.v2rayUseUri) }
    var v2rayUri by remember(editKey) { mutableStateOf(init.v2rayUri) }
    var v2rayProtocol by remember(editKey) { mutableStateOf(init.v2rayProtocol) }
    var v2rayUuid by remember(editKey) { mutableStateOf(init.v2rayUuid) }
    var v2rayNetwork by remember(editKey) { mutableStateOf(init.v2rayNetwork) }
    var v2rayTlsEnabled by remember(editKey) { mutableStateOf(init.v2rayTlsEnabled) }
    var v2rayAddress by remember(editKey) { mutableStateOf(init.v2rayAddress) }
    var v2rayPort by remember(editKey) { mutableStateOf(init.v2rayPort) }
    var v2rayHost by remember(editKey) { mutableStateOf(init.v2rayHost) }
    var v2rayPath by remember(editKey) { mutableStateOf(init.v2rayPath) }
    var v2raySni by remember(editKey) { mutableStateOf(init.v2raySni) }

    // Slow DNS Tweak
    var bugDns by remember(editKey) { mutableStateOf(init.bugDns) }

    val sshOrOvpnModes = remember {
        listOf(
            TunnelType.HTTP_WS_PROXY,
            TunnelType.SSL_DIRECT,
            TunnelType.SSL_PAYLOAD,
            TunnelType.SSL_PAYLOAD_WS,
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AtNetDropdownField(
            label = "Protocol",
            selectedLabel = protocolCategory.displayName,
            options = TweakProtocolCategory.entries.map { it.displayName to it },
            onSelect = { selected ->
                protocolCategory = selected
                saveDraft(FormDraftPrefs.TWK_PROTOCOL, selected.name)
                if (selected == TweakProtocolCategory.OPENVPN || selected == TweakProtocolCategory.SSH) {
                    if (tunnelType !in sshOrOvpnModes) {
                        tunnelType = TunnelType.HTTP_WS_PROXY
                        saveDraft(FormDraftPrefs.TWK_TUNNEL_MODE, tunnelType.name)
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tweak_protocol_spinner"),
        )

        OutlinedTextField(
            value = tweakName,
            onValueChange = {
                tweakName = it
                saveDraft(FormDraftPrefs.TWK_NAME, it)
            },
            label = { Text("Network Name") },
            colors = darkOutlinedTextFieldColors(),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("create_tweak_name_input"),
        )

        when (protocolCategory) {
            TweakProtocolCategory.UDP -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = udpUpMbpsText,
                        onValueChange = {
                            udpUpMbpsText = it
                            saveDraft(FormDraftPrefs.TWK_UDP_UP_MBPS, it)
                        },
                        label = { Text("Upload Mbps") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("udp_tweak_up_mbps_input"),
                    )
                    OutlinedTextField(
                        value = udpDownMbpsText,
                        onValueChange = {
                            udpDownMbpsText = it
                            saveDraft(FormDraftPrefs.TWK_UDP_DOWN_MBPS, it)
                        },
                        label = { Text("Download Mbps") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("udp_tweak_down_mbps_input"),
                    )
                }

                OutlinedTextField(
                    value = udpRecvWindowText,
                    onValueChange = {
                        udpRecvWindowText = it
                        saveDraft(FormDraftPrefs.TWK_UDP_RECV_WINDOW, it)
                    },
                    label = { Text("Recv Window Connection") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("udp_tweak_recv_window_input"),
                )

                OutlinedTextField(
                    value = tweakInfo,
                    onValueChange = {
                        tweakInfo = it
                        saveDraft(FormDraftPrefs.TWK_INFO, it)
                    },
                    label = { Text("Network Info") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_tweak_info_input"),
                )
            }

            TweakProtocolCategory.OPENVPN,
            TweakProtocolCategory.SSH,
            -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AtNetDropdownField(
                        label = "Tunnel Mode",
                        selectedLabel = tunnelType.displayName,
                        options = sshOrOvpnModes.map { it.displayName to it },
                        onSelect = { selected ->
                            tunnelType = selected
                            saveDraft(FormDraftPrefs.TWK_TUNNEL_MODE, selected.name)
                            when (selected) {
                                TunnelType.HTTP_WS_PROXY -> {
                                    proxyPort = "80"
                                    saveDraft(FormDraftPrefs.TWK_PROXY_PORT, proxyPort)
                                    if (payload == DEFAULT_SSL_WS_PAYLOAD || payload.isBlank()) {
                                        payload = DEFAULT_HTTP_WS_PAYLOAD
                                        saveDraft(FormDraftPrefs.TWK_PAYLOAD, payload)
                                    }
                                }
                                TunnelType.SSL_PAYLOAD -> {
                                    if (payload == DEFAULT_HTTP_WS_PAYLOAD || payload.isBlank()) {
                                        payload = DEFAULT_SSL_WS_PAYLOAD
                                        saveDraft(FormDraftPrefs.TWK_PAYLOAD, payload)
                                    }
                                    if (sniHost.isBlank()) {
                                        sniHost = "[host]"
                                        saveDraft(FormDraftPrefs.TWK_SNI_HOST, sniHost)
                                    }
                                }
                                TunnelType.SSL_PAYLOAD_WS -> {
                                    proxyPort = "443"
                                    saveDraft(FormDraftPrefs.TWK_PROXY_PORT, proxyPort)
                                    if (payload == DEFAULT_HTTP_WS_PAYLOAD || payload.isBlank()) {
                                        payload = DEFAULT_SSL_WS_PAYLOAD
                                        saveDraft(FormDraftPrefs.TWK_PAYLOAD, payload)
                                    }
                                    if (sniHost.isBlank()) {
                                        sniHost = "[host]"
                                        saveDraft(FormDraftPrefs.TWK_SNI_HOST, sniHost)
                                    }
                                }
                                else -> Unit
                            }
                        },
                        modifier = Modifier.weight(1.2f),
                    )
                    AtNetDropdownField(
                        label = "Payload Type",
                        selectedLabel = serverNeed.displayName,
                        options = ServerNeedType.SELECTABLE_TYPES.map { it.displayName to it },
                        onSelect = {
                            serverNeed = it
                            if (editingTweak == null) {
                                draftPrefs.savePayloadType(it.displayName)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tweak_payload_type_spinner"),
                    )
                }

                when (tunnelType) {
                    TunnelType.HTTP_WS_PROXY -> {
                        ProxyPortRow(
                            proxyPort = proxyPort,
                            onProxyPortChange = {
                                proxyPort = it
                                saveDraft(FormDraftPrefs.TWK_PROXY_PORT, it)
                            },
                            useDefaultProxy = useDefaultProxy,
                            onToggleDefaultProxy = {
                                useDefaultProxy = it
                                saveDraft(FormDraftPrefs.TWK_USE_DEFAULT_PROXY, it.toString())
                            },
                            customProxy = customProxy,
                            onCustomProxyChange = {
                                customProxy = it
                                saveDraft(FormDraftPrefs.TWK_CUSTOM_PROXY, it)
                            },
                        )
                        PayloadBoxWithTokens(
                            payload = payload,
                            onPayloadChange = {
                                payload = it
                                saveDraft(FormDraftPrefs.TWK_PAYLOAD, it)
                            },
                        )
                        AutoReplaceHeaderRow(
                            enabled = autoReplaceHeader,
                            onToggle = {
                                autoReplaceHeader = it
                                saveDraft(FormDraftPrefs.TWK_AUTO_REPLACE_HEADER, it.toString())
                            },
                        )
                    }

                    TunnelType.SSL_DIRECT -> {
                        AtNetDropdownField(
                            label = "TLS Version",
                            selectedLabel = tlsVersion.displayName,
                            options = TlsVersionOption.entries.map { it.displayName to it },
                            onSelect = {
                                tlsVersion = it
                                saveDraft(FormDraftPrefs.TWK_TLS_VERSION, it.displayName)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tls_version_spinner"),
                        )
                        OutlinedTextField(
                            value = sniHost,
                            onValueChange = {
                                sniHost = it
                                saveDraft(FormDraftPrefs.TWK_SNI_HOST, it)
                            },
                            label = { Text("SNI") },
                            colors = darkOutlinedTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    TunnelType.SSL_PAYLOAD -> {
                        AtNetDropdownField(
                            label = "TLS Version",
                            selectedLabel = tlsVersion.displayName,
                            options = TlsVersionOption.entries.map { it.displayName to it },
                            onSelect = {
                                tlsVersion = it
                                saveDraft(FormDraftPrefs.TWK_TLS_VERSION, it.displayName)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tls_version_spinner"),
                        )
                        PayloadBoxWithTokens(
                            payload = payload,
                            onPayloadChange = {
                                payload = it
                                saveDraft(FormDraftPrefs.TWK_PAYLOAD, it)
                            },
                        )
                        AutoReplaceHeaderRow(
                            enabled = autoReplaceHeader,
                            onToggle = {
                                autoReplaceHeader = it
                                saveDraft(FormDraftPrefs.TWK_AUTO_REPLACE_HEADER, it.toString())
                            },
                        )
                        OutlinedTextField(
                            value = sniHost,
                            onValueChange = {
                                sniHost = it
                                saveDraft(FormDraftPrefs.TWK_SNI_HOST, it)
                            },
                            label = { Text("SNI") },
                            colors = darkOutlinedTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    else -> {
                        AtNetDropdownField(
                            label = "TLS Version",
                            selectedLabel = tlsVersion.displayName,
                            options = TlsVersionOption.entries.map { it.displayName to it },
                            onSelect = {
                                tlsVersion = it
                                saveDraft(FormDraftPrefs.TWK_TLS_VERSION, it.displayName)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tls_version_spinner"),
                        )
                        ProxyPortRow(
                            proxyPort = proxyPort,
                            onProxyPortChange = {
                                proxyPort = it
                                saveDraft(FormDraftPrefs.TWK_PROXY_PORT, it)
                            },
                            useDefaultProxy = useDefaultProxy,
                            onToggleDefaultProxy = {
                                useDefaultProxy = it
                                saveDraft(FormDraftPrefs.TWK_USE_DEFAULT_PROXY, it.toString())
                            },
                            customProxy = customProxy,
                            onCustomProxyChange = {
                                customProxy = it
                                saveDraft(FormDraftPrefs.TWK_CUSTOM_PROXY, it)
                            },
                        )
                        PayloadBoxWithTokens(
                            payload = payload,
                            onPayloadChange = {
                                payload = it
                                saveDraft(FormDraftPrefs.TWK_PAYLOAD, it)
                            },
                        )
                        AutoReplaceHeaderRow(
                            enabled = autoReplaceHeader,
                            onToggle = {
                                autoReplaceHeader = it
                                saveDraft(FormDraftPrefs.TWK_AUTO_REPLACE_HEADER, it.toString())
                            },
                        )
                        OutlinedTextField(
                            value = sniHost,
                            onValueChange = {
                                sniHost = it
                                saveDraft(FormDraftPrefs.TWK_SNI_HOST, it)
                            },
                            label = { Text("SNI") },
                            colors = darkOutlinedTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                OutlinedTextField(
                    value = tweakInfo,
                    onValueChange = {
                        tweakInfo = it
                        saveDraft(FormDraftPrefs.TWK_INFO, it)
                    },
                    label = { Text("Network Info") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_tweak_info_input"),
                )
            }

            TweakProtocolCategory.SLOW_DNS -> {
                OutlinedTextField(
                    value = bugDns,
                    onValueChange = {
                        bugDns = it
                        saveDraft(FormDraftPrefs.TWK_BUG_DNS, it)
                    },
                    label = { Text("Bug DNS (UDP IP or https://... DoH)") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tweakInfo,
                    onValueChange = {
                        tweakInfo = it
                        saveDraft(FormDraftPrefs.TWK_INFO, it)
                    },
                    label = { Text("Network Info") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_tweak_info_input"),
                )
            }

            TweakProtocolCategory.V2RAY -> {
                AtNetDropdownField(
                    label = "V2ray Type",
                    selectedLabel = v2rayType.displayName,
                    options = V2rayTypeOption.entries.map { it.displayName to it },
                    onSelect = { selected ->
                        v2rayType = selected
                        saveDraft(FormDraftPrefs.TWK_V2RAY_TYPE, selected.displayName)
                        if (selected == V2rayTypeOption.V2RAY_PROXY_PAYLOAD) {
                            v2rayUseUri = true
                            saveDraft(FormDraftPrefs.TWK_V2RAY_USE_URI, "true")
                            if (payload.isBlank()) {
                                payload = DEFAULT_HTTP_WS_PAYLOAD
                                saveDraft(FormDraftPrefs.TWK_PAYLOAD, payload)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("v2ray_type_spinner"),
                )

                if (v2rayType == V2rayTypeOption.V2RAY_PROXY_PAYLOAD) {
                    OutlinedTextField(
                        value = v2rayUri,
                        onValueChange = {
                            v2rayUri = it
                            saveDraft(FormDraftPrefs.TWK_V2RAY_URI, it)
                        },
                        label = { Text("V2ray URL") },
                        placeholder = { Text("vmess://, vless://, or trojan://") },
                        colors = darkOutlinedTextFieldColors(),
                        minLines = 3,
                        maxLines = 5,
                        trailingIcon = {
                            IconButton(onClick = {
                                val pasted = clipboard.getText()?.text.orEmpty()
                                if (pasted.isNotBlank()) {
                                    v2rayUri = pasted
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_URI, pasted)
                                }
                            }) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste V2ray URL")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("v2ray_proxy_payload_url_input"),
                    )

                    OutlinedTextField(
                        value = v2raySni,
                        onValueChange = {
                            v2raySni = it
                            saveDraft(FormDraftPrefs.TWK_V2RAY_SNI, it)
                        },
                        label = { Text("SNI Bughost") },
                        placeholder = { Text("e.g. bug.example.com") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("v2ray_sni_bughost_input"),
                    )

                    OutlinedTextField(
                        value = v2rayAddress,
                        onValueChange = {
                            v2rayAddress = it
                            saveDraft(FormDraftPrefs.TWK_V2RAY_ADDRESS, it)
                        },
                        label = { Text("Server IP") },
                        placeholder = { Text("e.g. 203.0.113.10 or IP:port") },
                        colors = darkOutlinedTextFieldColors(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("v2ray_server_ip_input"),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customProxy,
                            onValueChange = {
                                customProxy = it
                                saveDraft(FormDraftPrefs.TWK_CUSTOM_PROXY, it)
                            },
                            label = { Text("Remote Proxy") },
                            placeholder = { Text("e.g. proxy.example.com") },
                            colors = darkOutlinedTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.6f)
                                .testTag("v2ray_remote_proxy_input"),
                        )
                        OutlinedTextField(
                            value = proxyPort,
                            onValueChange = {
                                proxyPort = it
                                saveDraft(FormDraftPrefs.TWK_PROXY_PORT, it)
                            },
                            label = { Text("Remote Proxy Port") },
                            placeholder = { Text("80") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = darkOutlinedTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("v2ray_remote_proxy_port_input"),
                        )
                    }

                    PayloadBoxWithTokens(
                        payload = payload,
                        onPayloadChange = {
                            payload = it
                            saveDraft(FormDraftPrefs.TWK_PAYLOAD, it)
                        },
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("V2Ray / Xray Configuration", color = DarkInkSecondary, fontSize = 13.sp)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    v2rayUseUri = !v2rayUseUri
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_USE_URI, v2rayUseUri.toString())
                                },
                        ) {
                            Checkbox(
                                checked = v2rayUseUri,
                                onCheckedChange = {
                                    v2rayUseUri = it
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_USE_URI, it.toString())
                                },
                            )
                            Text("uri", fontSize = 14.sp)
                        }
                    }

                    if (v2rayUseUri) {
                        OutlinedTextField(
                            value = v2rayUri,
                            onValueChange = {
                                v2rayUri = it
                                saveDraft(FormDraftPrefs.TWK_V2RAY_URI, it)
                            },
                            label = { Text("V2ray URI (vmess://, vless://, trojan://)") },
                            colors = darkOutlinedTextFieldColors(),
                            minLines = 3,
                            maxLines = 5,
                            trailingIcon = {
                                IconButton(onClick = {
                                    val pasted = clipboard.getText()?.text.orEmpty()
                                    if (pasted.isNotBlank()) {
                                        v2rayUri = pasted
                                        saveDraft(FormDraftPrefs.TWK_V2RAY_URI, pasted)
                                    }
                                }) {
                                    Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste URI")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AtNetDropdownField(
                                label = "V2ray Protocol",
                                selectedLabel = v2rayProtocol.displayName,
                                options = V2rayProtocolOption.entries.map { it.displayName to it },
                                onSelect = {
                                    v2rayProtocol = it
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_PROTOCOL, it.protocolKey)
                                },
                                modifier = Modifier.weight(1f),
                            )
                            AtNetDropdownField(
                                label = "V2ray Network",
                                selectedLabel = v2rayNetwork.displayName,
                                options = V2rayNetworkType.entries.map { it.displayName to it },
                                onSelect = {
                                    v2rayNetwork = it
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_NETWORK, it.displayName)
                                },
                                modifier = Modifier.weight(1.2f),
                            )
                        }

                        OutlinedTextField(
                            value = v2rayUuid,
                            onValueChange = {
                                v2rayUuid = it
                                saveDraft(FormDraftPrefs.TWK_V2RAY_UUID, it)
                            },
                            label = {
                                Text(
                                    if (v2rayProtocol == V2rayProtocolOption.TROJAN) "Trojan Password" else "UUID",
                                )
                            },
                            colors = darkOutlinedTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = v2rayAddress,
                                onValueChange = {
                                    v2rayAddress = it
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_ADDRESS, it)
                                },
                                label = { Text("Address") },
                                placeholder = { Text("e.g. server1~server2") },
                                colors = darkOutlinedTextFieldColors(),
                                singleLine = true,
                                modifier = Modifier.weight(1.7f),
                            )
                            OutlinedTextField(
                                value = v2rayPort,
                                onValueChange = {
                                    v2rayPort = it
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_PORT, it)
                                },
                                label = { Text("Port") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = darkOutlinedTextFieldColors(),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = v2rayHost,
                                onValueChange = {
                                    v2rayHost = it
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_HOST, it)
                                },
                                label = { Text("Host") },
                                colors = darkOutlinedTextFieldColors(),
                                singleLine = true,
                                modifier = Modifier.weight(1.3f),
                            )
                            OutlinedTextField(
                                value = v2rayPath,
                                onValueChange = {
                                    v2rayPath = it
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_PATH, it)
                                },
                                label = { Text("Path / Service") },
                                colors = darkOutlinedTextFieldColors(),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    v2rayTlsEnabled = !v2rayTlsEnabled
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_TLS_ENABLED, v2rayTlsEnabled.toString())
                                },
                        ) {
                            Checkbox(
                                checked = v2rayTlsEnabled,
                                onCheckedChange = {
                                    v2rayTlsEnabled = it
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_TLS_ENABLED, it.toString())
                                },
                            )
                            Text("SNI/TLS", fontSize = 13.sp)
                        }

                        if (v2rayTlsEnabled) {
                            OutlinedTextField(
                                value = v2raySni,
                                onValueChange = {
                                    v2raySni = it
                                    saveDraft(FormDraftPrefs.TWK_V2RAY_SNI, it)
                                },
                                label = { Text("SNI") },
                                colors = darkOutlinedTextFieldColors(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = tweakInfo,
                    onValueChange = {
                        tweakInfo = it
                        saveDraft(FormDraftPrefs.TWK_INFO, it)
                    },
                    label = { Text("Network Info") },
                    colors = darkOutlinedTextFieldColors(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_tweak_info_input"),
                )
            }
        }

        Spacer(Modifier.size(4.dp))

        Button(
            onClick = {
                val effectiveTunnelType = when (protocolCategory) {
                    TweakProtocolCategory.UDP -> TunnelType.UDP_HYSTERIA
                    TweakProtocolCategory.SLOW_DNS -> TunnelType.SLOW_DNS
                    TweakProtocolCategory.V2RAY -> TunnelType.V2RAY
                    else -> if (tunnelType in sshOrOvpnModes) tunnelType else TunnelType.HTTP_WS_PROXY
                }
                val resolvedSetupMode = when (protocolCategory) {
                    TweakProtocolCategory.SLOW_DNS -> {
                        if (bugDns.trim().startsWith("https://", ignoreCase = true)) {
                            SetupMode.DNSTT_DOH
                        } else {
                            SetupMode.DNSTT_UDP
                        }
                    }
                    else -> effectiveTunnelType.setupMode
                }
                val resolvedTargetProtocol = when (protocolCategory) {
                    TweakProtocolCategory.OPENVPN -> ProtocolType.OPENVPN
                    TweakProtocolCategory.SSH -> ProtocolType.SSH
                    TweakProtocolCategory.UDP -> ProtocolType.HYSTERIA2
                    TweakProtocolCategory.SLOW_DNS -> ProtocolType.DNSTT
                    TweakProtocolCategory.V2RAY -> ProtocolType.V2RAY
                }
                val resolvedProtocols = listOf(resolvedTargetProtocol)
                val isV2rayCategory = protocolCategory == TweakProtocolCategory.V2RAY
                val isV2rayProxyPayload = isV2rayCategory && v2rayType == V2rayTypeOption.V2RAY_PROXY_PAYLOAD
                val hasPayload = isV2rayProxyPayload || (effectiveTunnelType in setOf(
                    TunnelType.HTTP_WS_PROXY,
                    TunnelType.SSL_PAYLOAD,
                    TunnelType.SSL_PAYLOAD_WS,
                ) && (protocolCategory == TweakProtocolCategory.OPENVPN || protocolCategory == TweakProtocolCategory.SSH))
                val hasProxy = isV2rayProxyPayload || ((effectiveTunnelType == TunnelType.HTTP_WS_PROXY ||
                    effectiveTunnelType == TunnelType.SSL_PAYLOAD_WS) &&
                    (protocolCategory == TweakProtocolCategory.OPENVPN || protocolCategory == TweakProtocolCategory.SSH))
                val finalSni = when {
                    isV2rayProxyPayload -> v2raySni.trim()
                    isV2rayCategory -> if (v2rayTlsEnabled) v2raySni.trim() else ""
                    protocolCategory == TweakProtocolCategory.UDP -> ""
                    else -> sniHost.trim()
                }
                val finalWsHost = if (isV2rayCategory && !isV2rayProxyPayload) v2rayHost.trim() else ""
                val defaultName = when {
                    protocolCategory == TweakProtocolCategory.UDP -> "UDP Hysteria Preset"
                    protocolCategory == TweakProtocolCategory.SLOW_DNS -> "Slow DNS Preset"
                    isV2rayProxyPayload -> "V2Ray Proxy Payload"
                    isV2rayCategory -> "V2Ray ${v2rayProtocol.displayName}"
                    else -> "${protocolCategory.displayName} • ${effectiveTunnelType.displayName}"
                }
                val resolvedName = tweakName.trim().ifBlank { defaultName }

                if (editingTweak == null) {
                    draftPrefs.clearTweakDraft()
                }
                onSave(
                    TweakProfile(
                        id = editingTweak?.id ?: "tweak_${UUID.randomUUID()}",
                        name = resolvedName,
                        networkTag = tweakName.trim().ifBlank { serverNeed.displayName },
                        tweakInfo = tweakInfo.trim(),
                        tunnelType = effectiveTunnelType.displayName,
                        serverNeed = serverNeed.displayName,
                        payloadType = serverNeed.displayName,
                        useDefaultProxy = hasProxy && !isV2rayProxyPayload && useDefaultProxy,
                        targetProtocol = resolvedTargetProtocol,
                        supportedProtocols = resolvedProtocols,
                        isCustom = true,
                        setupMode = resolvedSetupMode,
                        autoReplaceHeader = !hasPayload || autoReplaceHeader,
                        customPayload = if (hasPayload) payload else "",
                        remoteProxyHost = if (hasProxy && (isV2rayProxyPayload || !useDefaultProxy)) customProxy.trim() else "",
                        remoteProxyPort = if (hasProxy) (proxyPort.toIntOrNull() ?: 80) else 0,
                        sniHost = finalSni,
                        tlsVersion = if (isV2rayCategory) "" else tlsVersion.displayName,
                        wsPath = if (isV2rayCategory && !isV2rayProxyPayload) v2rayPath.trim().ifBlank { "/" } else "/",
                        wsHost = finalWsHost,
                        v2rayType = if (isV2rayCategory) v2rayType.displayName else V2rayTypeOption.V2RAY_URL.displayName,
                        v2rayUseUri = isV2rayCategory && (isV2rayProxyPayload || v2rayUseUri),
                        v2rayUri = if (isV2rayCategory && (isV2rayProxyPayload || v2rayUseUri)) v2rayUri.trim() else "",
                        v2rayProtocol = v2rayProtocol.protocolKey,
                        v2rayUuid = v2rayUuid.trim(),
                        v2rayNetwork = v2rayNetwork.displayName,
                        v2rayTlsEnabled = v2rayTlsEnabled,
                        v2rayAddress = v2rayAddress.trim(),
                        v2rayPort = v2rayPort.toIntOrNull() ?: 443,
                        bugDns = if (protocolCategory == TweakProtocolCategory.SLOW_DNS) bugDns.trim() else "",
                        udpUpMbps = if (protocolCategory == TweakProtocolCategory.UDP) udpUpMbpsText.toIntOrNull()?.coerceAtLeast(1) else null,
                        udpDownMbps = if (protocolCategory == TweakProtocolCategory.UDP) udpDownMbpsText.toIntOrNull()?.coerceAtLeast(1) else null,
                        udpRecvWindowConn = if (protocolCategory == TweakProtocolCategory.UDP) udpRecvWindowText.toLongOrNull()?.takeIf { it > 0L } else null,
                    ),
                )
            },
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = EmeraldBright,
                contentColor = Color(0xFF0A140D),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .testTag("save_custom_tweak_button"),
        ) {
            if (editingTweak == null) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = if (editingTweak != null) "Update Payload Preset" else "Save Payload Preset",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun CustomTweakEditorDialog(
    editingTweak: TweakProfile? = null,
    initialProtocol: ProtocolType? = null,
    onSave: (TweakProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)

    MyApplicationTheme(darkTheme = true) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            EnsureTransparentDarkDialogWindow()
            MyApplicationTheme(darkTheme = true) {
                CompositionLocalProvider(LocalContentColor provides DarkInkPrimary) {
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 24.dp)
                            .navigationBarsPadding()
                            .imePadding(),
                        shape = RoundedCornerShape(28.dp),
                        color = DarkDialogSurface,
                        contentColor = DarkInkPrimary,
                        tonalElevation = 0.dp,
                        border = BorderStroke(1.dp, DarkDialogBorder),
                        shadowElevation = 14.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 680.dp)
                                .padding(horizontal = 20.dp, vertical = 18.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Custom Setup • Payload / Tweaks",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = DarkInkPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onDismiss) {
                                    Text("Close")
                                }
                            }

                            Spacer(Modifier.size(8.dp))

                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                TweakSetupForm(
                                    editingTweak = editingTweak,
                                    initialProtocol = initialProtocol,
                                    onSave = onSave,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProxyPortRow(
    proxyPort: String,
    onProxyPortChange: (String) -> Unit,
    useDefaultProxy: Boolean,
    onToggleDefaultProxy: (Boolean) -> Unit,
    customProxy: String,
    onCustomProxyChange: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = proxyPort,
            onValueChange = onProxyPortChange,
            label = { Text("ProxyPort") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = darkOutlinedTextFieldColors(),
            singleLine = true,
            modifier = Modifier.width(126.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .clickable { onToggleDefaultProxy(!useDefaultProxy) },
        ) {
            Checkbox(
                checked = useDefaultProxy,
                onCheckedChange = onToggleDefaultProxy,
            )
            Text("Use Default Proxy", fontSize = 14.sp)
        }
    }

    OutlinedTextField(
        value = customProxy,
        onValueChange = onCustomProxyChange,
        label = { Text("Custom Proxy") },
        enabled = !useDefaultProxy,
        colors = darkOutlinedTextFieldColors(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AutoReplaceHeaderRow(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable { onToggle(!enabled) }
            .testTag("auto_replace_header_checkbox"),
    ) {
        Checkbox(
            checked = enabled,
            onCheckedChange = onToggle,
        )
        Column {
            Text("Auto Replace Header", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
                "Auto-convert non-200 HTTP proxy responses (e.g. 101/301/400) to 200 OK",
                fontSize = 11.sp,
                color = DarkInkSecondary,
            )
        }
    }
}

@Composable
private fun PayloadBoxWithTokens(
    payload: String,
    onPayloadChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = payload,
        onValueChange = onPayloadChange,
        label = { Text("Payload") },
        colors = darkOutlinedTextFieldColors(),
        minLines = 3,
        maxLines = 5,
        modifier = Modifier.fillMaxWidth(),
    )

    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf("[host]", "[rlb]", "[port]", "[sni]", "[ua]", "[crlf]", "[lf]", "[split]").forEach { token ->
            OutlinedButton(
                onClick = { onPayloadChange(payload + token) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Text(token, fontFamily = JetBrainsMono, fontSize = 11.sp)
            }
        }
    }
}
