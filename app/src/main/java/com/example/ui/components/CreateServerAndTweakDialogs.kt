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
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material3.Button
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.example.ui.theme.DarkInkPrimary
import com.example.ui.theme.DarkInkSecondary
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MyApplicationTheme
import com.example.vpn.UdpHysteriaEngine
import org.json.JSONObject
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

private val SERVER_TYPES = listOf(
    "WS Server",
    "Cloudfront",
    "Alibaba",
    "CF Worker",
    "GCP",
    "Fastly",
    "XHTTP",
)

private val FLAG_OPTIONS = listOf(
    "🇸🇬 SG" to "SG",
    "🇺🇸 US" to "US",
    "🇯🇵 JP" to "JP",
    "🇵🇭 PH" to "PH",
    "🇩🇪 DE" to "DE",
    "🇬🇧 UK" to "UK",
    "🇳🇱 NL" to "NL",
    "🇨🇦 CA" to "CA",
    "🇦🇺 AU" to "AU",
    "🌐 UN" to "UN",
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

@Composable
fun CustomServerEditorDialog(
    initialProtocol: ProtocolType = ProtocolType.OPENVPN,
    onPreviewXray: (String) -> Result<String>,
    onSave: (ServerProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var serverName by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var serverType by remember { mutableStateOf("WS Server") }
    var selectedFlag by remember { mutableStateOf<Pair<String, String>?>(null) }
    var selectedProtocol by remember(initialProtocol) { mutableStateOf(initialProtocol) }

    // Ports & Auth
    var tcpPortText by remember { mutableStateOf("110") }
    var udpPortText by remember { mutableStateOf("53") }
    var sslPortText by remember { mutableStateOf("443") }
    var sshPortText by remember { mutableStateOf("22") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    // OpenVPN Certificate / .ovpn Profile
    var ovpnRaw by remember { mutableStateOf("") }
    val ovpnSummary = remember(ovpnRaw) {
        if (ovpnRaw.isBlank()) null else OpenVpnConfigNormalizer.summarizeProfile(ovpnRaw)
    }
    fun applyImportedOvpn(rawContent: String, suggestedFilename: String? = null) {
        val normalized = OpenVpnConfigNormalizer.normalizeConfigOrCert(rawContent)
        ovpnRaw = normalized
        val summary = OpenVpnConfigNormalizer.summarizeProfile(normalized)
        val firstRemote = summary.remotes.firstOrNull { it.host.isNotBlank() } ?: summary.remotes.firstOrNull()
        if (host.isBlank() && firstRemote != null && firstRemote.host.isNotBlank()) {
            host = firstRemote.host
        }
        if (firstRemote?.port != null) {
            if (firstRemote.proto?.startsWith("udp", ignoreCase = true) == true) {
                if (udpPortText == "53") udpPortText = firstRemote.port.toString()
            } else {
                if (tcpPortText == "110") tcpPortText = firstRemote.port.toString()
            }
        }
        if (serverName.isBlank()) {
            val fromFile = suggestedFilename
                ?.substringBeforeLast('.')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            serverName = fromFile ?: summary.profileName.ifBlank { "Custom OpenVPN" }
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
    var nameserverDomain by remember { mutableStateOf("") }
    var dnsttPubKey by remember { mutableStateOf("") }
    var dnsResolver by remember { mutableStateOf("8.8.8.8") }
    var dohUrl by remember { mutableStateOf("https://dns.google/dns-query") }

    // UDP Hysteria
    var obfsPass by remember { mutableStateOf("") }
    var userPassCombined by remember { mutableStateOf("") }
    var hysteriaPortText by remember { mutableStateOf("443") }
    var portHopping by remember { mutableStateOf("20000-50000") }
    var hopIntervalText by remember { mutableStateOf("30") }
    var upMbps by remember { mutableStateOf("50") }
    var downMbps by remember { mutableStateOf("100") }
    var allowInsecure by remember { mutableStateOf(true) }
    var fastOpen by remember { mutableStateOf(false) }
    var udpConfigJson by remember { mutableStateOf("") }
    var udpJsonError by remember { mutableStateOf<String?>(null) }

    fun applyImportedUdpJson(rawJson: String) {
        udpConfigJson = rawJson
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) {
            udpJsonError = null
            return
        }
        runCatching {
            val jo = JSONObject(trimmed)
            val srvField = jo.optString("server").trim()
            if (srvField.isNotBlank()) {
                val (parsedH, parsedP) = UdpHysteriaEngine.parseEndpointParts(srvField, 443)
                if (host.isBlank() && parsedH.isNotBlank()) host = parsedH
                if (parsedP.contains("-")) {
                    portHopping = parsedP
                } else if (parsedP.toIntOrNull() != null) {
                    hysteriaPortText = parsedP
                }
            }
            val auth = jo.optString("auth").ifBlank { jo.optString("auth_str") }.trim()
            if (userPassCombined.isBlank() && auth.isNotBlank()) userPassCombined = auth
            val obfsAny: Any? = jo.opt("obfs")
            val obfsStr = if (obfsAny is String) {
                obfsAny.trim()
            } else if (obfsAny is JSONObject) {
                obfsAny.optJSONObject("salamander")?.optString("password")?.trim().orEmpty()
            } else {
                ""
            }
            if (obfsPass.isBlank() && obfsStr.isNotBlank()) obfsPass = obfsStr
            if (jo.has("up_mbps")) upMbps = jo.optInt("up_mbps", 50).toString()
            if (jo.has("down_mbps")) downMbps = jo.optInt("down_mbps", 100).toString()
            jo.optJSONObject("bandwidth")?.let { bw ->
                bw.optString("up").filter { it.isDigit() }.takeIf { it.isNotBlank() }?.let { upMbps = it }
                bw.optString("down").filter { it.isDigit() }.takeIf { it.isNotBlank() }?.let { downMbps = it }
            }
            if (jo.has("insecure")) allowInsecure = jo.optBoolean("insecure", true)
            jo.optJSONObject("tls")?.let { tls ->
                if (tls.has("insecure")) allowInsecure = tls.optBoolean("insecure", true)
            }
            if (jo.has("fast_open")) fastOpen = jo.optBoolean("fast_open", false)
            if (jo.has("fastOpen")) fastOpen = jo.optBoolean("fastOpen", false)
            udpJsonError = null
        }.onFailure { err ->
            udpJsonError = "Invalid JSON: ${err.message ?: "check format"}"
        }
    }

    // V2Ray / Xray
    var v2rayUri by remember { mutableStateOf("") }
    var v2rayJsonPreview by remember { mutableStateOf("") }
    var v2rayParseError by remember { mutableStateOf<String?>(null) }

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
                        .heightIn(max = 660.dp)
                        .padding(horizontal = 22.dp, vertical = 20.dp),
                ) {
                    Text(
                        text = "Create Own Server",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Spacer(Modifier.size(14.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = serverName,
                            onValueChange = { serverName = it },
                            label = { Text("Server Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_server_name_input"),
                        )

                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text("IP / DNS HOST") },
                            placeholder = { Text("e.g. server1~server2") },
                            supportingText = { Text("Separate multiple IPs/hosts with ~ for auto failover") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_server_host_input"),
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AtNetDropdownField(
                                label = "Server Type",
                                selectedLabel = serverType,
                                options = SERVER_TYPES.map { it to it },
                                onSelect = { serverType = it },
                                modifier = Modifier.weight(1.65f),
                            )
                            AtNetDropdownField(
                                label = "Flag",
                                selectedLabel = selectedFlag?.first ?: "",
                                options = FLAG_OPTIONS.map { it.first to it },
                                onSelect = { selectedFlag = it },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        AtNetDropdownField(
                            label = "Server Protocol",
                            selectedLabel = selectedProtocol.badgeLabel,
                            options = listOf(
                                ProtocolType.OPENVPN,
                                ProtocolType.SSH,
                                ProtocolType.DNSTT,
                                ProtocolType.HYSTERIA2,
                                ProtocolType.V2RAY,
                            ).map { it.badgeLabel to it },
                            onSelect = { proto ->
                                selectedProtocol = proto
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        when (selectedProtocol) {
                            ProtocolType.OPENVPN -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = tcpPortText,
                                        onValueChange = { tcpPortText = it },
                                        label = { Text("TCP Port") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = udpPortText,
                                        onValueChange = { udpPortText = it },
                                        label = { Text("UDP Port") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = sslPortText,
                                        onValueChange = { sslPortText = it },
                                        label = { Text("SSL Port") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                OutlinedTextField(
                                    value = ovpnRaw,
                                    onValueChange = { ovpnRaw = it },
                                    label = { Text("Openvpn Certificate / .ovpn Profile") },
                                    placeholder = { Text("Import .ovpn file, <ca>...</ca>, or PEM certificate") },
                                    trailingIcon = {
                                        Row {
                                            IconButton(onClick = {
                                                val pasted = clipboard.getText()?.text.orEmpty()
                                                if (pasted.isNotBlank()) {
                                                    applyImportedOvpn(pasted)
                                                }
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
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = username,
                                        onValueChange = { username = it },
                                        label = { Text("Username") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        label = { Text("Password") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            ProtocolType.SSH -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = username,
                                        onValueChange = { username = it },
                                        label = { Text("Username") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        label = { Text("Password") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = sshPortText,
                                        onValueChange = { sshPortText = it },
                                        label = { Text("SSH PORT") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = sslPortText,
                                        onValueChange = { sslPortText = it },
                                        label = { Text("SSL Port") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            ProtocolType.DNSTT -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = username,
                                        onValueChange = { username = it },
                                        label = { Text("Username") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        label = { Text("Password") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = sshPortText,
                                        onValueChange = { sshPortText = it },
                                        label = { Text("SSH PORT") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = dnsResolver,
                                        onValueChange = { dnsResolver = it },
                                        label = { Text("UDP DNS") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                OutlinedTextField(
                                    value = dohUrl,
                                    onValueChange = { dohUrl = it },
                                    label = { Text("DoH URL") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = nameserverDomain,
                                    onValueChange = { nameserverDomain = it },
                                    label = { Text("Slow DNS NS Host") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = dnsttPubKey,
                                    onValueChange = { dnsttPubKey = it },
                                    label = { Text("Slow DNS KEY") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            ProtocolType.HYSTERIA2 -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = obfsPass,
                                        onValueChange = { obfsPass = it },
                                        label = { Text("OBFS") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = userPassCombined,
                                        onValueChange = { userPassCombined = it },
                                        label = { Text("User:Pass") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = hysteriaPortText,
                                        onValueChange = { hysteriaPortText = it },
                                        label = { Text("UDP Port") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = portHopping,
                                        onValueChange = { portHopping = it },
                                        label = { Text("Port Hopping") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1.4f),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = upMbps,
                                        onValueChange = { upMbps = it },
                                        label = { Text("Up Mbps") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = downMbps,
                                        onValueChange = { downMbps = it },
                                        label = { Text("Down Mbps") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = hopIntervalText,
                                        onValueChange = { hopIntervalText = it },
                                        label = { Text("Hop (s)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(0.9f),
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize(),
                                ) {
                                    Text("Allow Insecure TLS", color = MaterialTheme.colorScheme.onSurface)
                                    Switch(checked = allowInsecure, onCheckedChange = { allowInsecure = it })
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize(),
                                ) {
                                    Text("Fast Open", color = MaterialTheme.colorScheme.onSurface)
                                    Switch(checked = fastOpen, onCheckedChange = { fastOpen = it })
                                }
                                OutlinedTextField(
                                    value = udpConfigJson,
                                    onValueChange = { applyImportedUdpJson(it) },
                                    label = { Text("UDP Config JSON (udpconfig.json • Optional)") },
                                    placeholder = { Text("Paste raw Hysteria JSON or leave blank to auto-build") },
                                    trailingIcon = {
                                        IconButton(onClick = {
                                            val pasted = clipboard.getText()?.text.orEmpty()
                                            if (pasted.isNotBlank()) applyImportedUdpJson(pasted)
                                        }) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentPaste,
                                                contentDescription = "Paste UDP Config JSON",
                                            )
                                        }
                                    },
                                    minLines = 2,
                                    maxLines = 4,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("udp_hysteria_json_input"),
                                )
                                if (udpJsonError != null) {
                                    Text(
                                        text = udpJsonError!!,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }

                            ProtocolType.V2RAY -> {
                                OutlinedTextField(
                                    value = v2rayUri,
                                    onValueChange = {
                                        v2rayUri = it
                                        v2rayParseError = null
                                    },
                                    label = { Text("vmess://, vless://, or trojan:// URI") },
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
                    }

                    Spacer(Modifier.size(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Exit", fontWeight = FontWeight.Medium)
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            modifier = Modifier.testTag("save_custom_server_button"),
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
                                val udp = when (selectedProtocol) {
                                    ProtocolType.HYSTERIA2 -> hysteriaPortText.toIntOrNull() ?: 443
                                    else -> udpPortText.toIntOrNull() ?: 53
                                }
                                val ssl = when (selectedProtocol) {
                                    ProtocolType.HYSTERIA2 -> hysteriaPortText.toIntOrNull() ?: 443
                                    else -> sslPortText.toIntOrNull() ?: 443
                                }
                                val primaryPort = when (selectedProtocol) {
                                    ProtocolType.HYSTERIA2, ProtocolType.V2RAY -> ssl
                                    ProtocolType.DNSTT -> udp
                                    ProtocolType.OPENVPN -> ovpnEndpoint?.port ?: tcp
                                    else -> tcp
                                }
                                val effectivePassword = if (selectedProtocol == ProtocolType.HYSTERIA2) {
                                    userPassCombined.trim().ifBlank { password }
                                } else {
                                    password
                                }
                                val effectiveUsername = if (selectedProtocol == ProtocolType.HYSTERIA2 &&
                                    userPassCombined.contains(":")
                                ) {
                                    userPassCombined.substringBefore(":").trim()
                                } else {
                                    username.trim()
                                }
                                onSave(
                                    ServerProfile(
                                        id = "custom_${UUID.randomUUID()}",
                                        name = serverName.ifBlank { "Custom ${selectedProtocol.badgeLabel} Server" },
                                        countryCode = selectedFlag?.second ?: "UN",
                                        isCustom = true,
                                        protocol = selectedProtocol,
                                        serverType = serverType,
                                        host = parsedHost,
                                        port = primaryPort,
                                        tcpPort = tcp,
                                        udpPort = udp,
                                        sslPort = ssl,
                                        username = effectiveUsername,
                                        password = effectivePassword,
                                        ovpnRawContent = normalizedOvpn,
                                        dnsResolver = dnsResolver.trim(),
                                        dohUrl = dohUrl.trim(),
                                        nameserverDomain = nameserverDomain.trim(),
                                        publicKey = dnsttPubKey.trim(),
                                        portHoppingRange = portHopping.trim(),
                                        hopIntervalSeconds = (hopIntervalText.toIntOrNull() ?: 30).coerceIn(5, 3600),
                                        obfsPassword = obfsPass,
                                        upMbps = upMbps.toIntOrNull() ?: 50,
                                        downMbps = downMbps.toIntOrNull() ?: 100,
                                        allowInsecure = allowInsecure,
                                        fastOpen = fastOpen,
                                        udpConfigJson = if (selectedProtocol == ProtocolType.HYSTERIA2) udpConfigJson.trim() else "",
                                        v2rayRawUri = v2rayUri.trim(),
                                        v2rayFullJson = finalJson,
                                    ),
                                )
                            },
                        ) {
                            Text("Save", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
                }
            }
        }
    }
}

@Composable
fun CustomTweakEditorDialog(
    onSave: (TweakProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val clipboard = LocalClipboardManager.current

    var tweakName by remember { mutableStateOf("") }
    var tweakInfo by remember { mutableStateOf("") }
    var tunnelType by remember { mutableStateOf(TunnelType.HTTP_WS_PROXY) }
    var serverNeed by remember { mutableStateOf(ServerNeedType.NORMAL) }
    var targetProto by remember { mutableStateOf(ProtocolType.OPENVPN) }

    // Proxy & Payload & SSL
    var proxyPort by remember { mutableStateOf("80") }
    var useDefaultProxy by remember { mutableStateOf(false) }
    var customProxy by remember { mutableStateOf("") }
    var payload by remember { mutableStateOf(DEFAULT_HTTP_WS_PAYLOAD) }
    var autoReplaceHeader by remember { mutableStateOf(true) }
    var sniHost by remember { mutableStateOf("") }
    var tlsVersion by remember { mutableStateOf(TlsVersionOption.TLS_V1_2) }

    // V2ray Tweak
    var v2rayUseUri by remember { mutableStateOf(false) }
    var v2rayUri by remember { mutableStateOf("") }
    var v2rayProtocol by remember { mutableStateOf(V2rayProtocolOption.VLESS) }
    var v2rayUuid by remember { mutableStateOf("") }
    var v2rayNetwork by remember { mutableStateOf(V2rayNetworkType.WEBSOCKET) }
    var v2rayTlsEnabled by remember { mutableStateOf(true) }
    var v2rayAddress by remember { mutableStateOf("") }
    var v2rayPort by remember { mutableStateOf("443") }
    var v2rayHost by remember { mutableStateOf("") }
    var v2rayPath by remember { mutableStateOf("/") }
    var v2raySni by remember { mutableStateOf("") }

    // Slow DNS Tweak
    var bugDns by remember { mutableStateOf("") }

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
                        .padding(horizontal = 22.dp, vertical = 20.dp),
                ) {
                    Text(
                        text = "Create Own Tweak",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Spacer(Modifier.size(14.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = tweakName,
                            onValueChange = { tweakName = it },
                            label = { Text("Tweak Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_tweak_name_input"),
                        )

                        OutlinedTextField(
                            value = tweakInfo,
                            onValueChange = { tweakInfo = it },
                            label = { Text("Tweak Info") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_tweak_info_input"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AtNetDropdownField(
                                label = "Tunnel Type",
                                selectedLabel = tunnelType.displayName,
                                options = TunnelType.entries.map { it.displayName to it },
                                onSelect = { selected ->
                                    tunnelType = selected
                                    when (selected) {
                                        TunnelType.HTTP_WS_PROXY -> {
                                            proxyPort = "80"
                                            if (payload == DEFAULT_SSL_WS_PAYLOAD || payload.isBlank()) {
                                                payload = DEFAULT_HTTP_WS_PAYLOAD
                                            }
                                        }
                                        TunnelType.SSL_PAYLOAD -> {
                                            if (payload == DEFAULT_HTTP_WS_PAYLOAD || payload.isBlank()) {
                                                payload = DEFAULT_SSL_WS_PAYLOAD
                                            }
                                            if (sniHost.isBlank()) sniHost = "[host]"
                                        }
                                        TunnelType.SSL_PAYLOAD_WS -> {
                                            proxyPort = "443"
                                            if (payload == DEFAULT_HTTP_WS_PAYLOAD || payload.isBlank()) {
                                                payload = DEFAULT_SSL_WS_PAYLOAD
                                            }
                                            if (sniHost.isBlank()) sniHost = "[host]"
                                        }
                                        else -> Unit
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (tunnelType == TunnelType.V2RAY) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { v2rayUseUri = !v2rayUseUri },
                                ) {
                                    Checkbox(
                                        checked = v2rayUseUri,
                                        onCheckedChange = { v2rayUseUri = it },
                                    )
                                    Text("uri", fontSize = 14.sp)
                                }
                            }
                        }

                        AtNetDropdownField(
                            label = "Server Need",
                            selectedLabel = serverNeed.displayName,
                            options = ServerNeedType.entries
                                .filter { it != ServerNeedType.WS_SERVER }
                                .map { it.displayName to it },
                            onSelect = { serverNeed = it },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        if (tunnelType in setOf(
                                TunnelType.HTTP_WS_PROXY,
                                TunnelType.SSL_DIRECT,
                                TunnelType.SSL_PAYLOAD,
                                TunnelType.SSL_PAYLOAD_WS,
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { targetProto = ProtocolType.OPENVPN },
                                ) {
                                    RadioButton(
                                        selected = targetProto == ProtocolType.OPENVPN,
                                        onClick = { targetProto = ProtocolType.OPENVPN },
                                    )
                                    Text("OVPN", fontWeight = FontWeight.Medium)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { targetProto = ProtocolType.SSH },
                                ) {
                                    RadioButton(
                                        selected = targetProto == ProtocolType.SSH,
                                        onClick = { targetProto = ProtocolType.SSH },
                                    )
                                    Text("SSH", fontWeight = FontWeight.Medium)
                                }
                            }
                        }

                        when (tunnelType) {
                            TunnelType.HTTP_WS_PROXY -> {
                                ProxyPortRow(
                                    proxyPort = proxyPort,
                                    onProxyPortChange = { proxyPort = it },
                                    useDefaultProxy = useDefaultProxy,
                                    onToggleDefaultProxy = { useDefaultProxy = it },
                                    customProxy = customProxy,
                                    onCustomProxyChange = { customProxy = it },
                                )
                                PayloadBoxWithTokens(
                                    payload = payload,
                                    onPayloadChange = { payload = it },
                                )
                                AutoReplaceHeaderRow(
                                    enabled = autoReplaceHeader,
                                    onToggle = { autoReplaceHeader = it },
                                )
                            }

                            TunnelType.SSL_DIRECT -> {
                                AtNetDropdownField(
                                    label = "TLS Version",
                                    selectedLabel = tlsVersion.displayName,
                                    options = TlsVersionOption.entries.map { it.displayName to it },
                                    onSelect = { tlsVersion = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("tls_version_spinner"),
                                )
                                OutlinedTextField(
                                    value = sniHost,
                                    onValueChange = { sniHost = it },
                                    label = { Text("SNI") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            TunnelType.SSL_PAYLOAD -> {
                                AtNetDropdownField(
                                    label = "TLS Version",
                                    selectedLabel = tlsVersion.displayName,
                                    options = TlsVersionOption.entries.map { it.displayName to it },
                                    onSelect = { tlsVersion = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("tls_version_spinner"),
                                )
                                PayloadBoxWithTokens(
                                    payload = payload,
                                    onPayloadChange = { payload = it },
                                )
                                AutoReplaceHeaderRow(
                                    enabled = autoReplaceHeader,
                                    onToggle = { autoReplaceHeader = it },
                                )
                                OutlinedTextField(
                                    value = sniHost,
                                    onValueChange = { sniHost = it },
                                    label = { Text("SNI") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            TunnelType.SSL_PAYLOAD_WS -> {
                                AtNetDropdownField(
                                    label = "TLS Version",
                                    selectedLabel = tlsVersion.displayName,
                                    options = TlsVersionOption.entries.map { it.displayName to it },
                                    onSelect = { tlsVersion = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("tls_version_spinner"),
                                )
                                ProxyPortRow(
                                    proxyPort = proxyPort,
                                    onProxyPortChange = { proxyPort = it },
                                    useDefaultProxy = useDefaultProxy,
                                    onToggleDefaultProxy = { useDefaultProxy = it },
                                    customProxy = customProxy,
                                    onCustomProxyChange = { customProxy = it },
                                )
                                PayloadBoxWithTokens(
                                    payload = payload,
                                    onPayloadChange = { payload = it },
                                )
                                AutoReplaceHeaderRow(
                                    enabled = autoReplaceHeader,
                                    onToggle = { autoReplaceHeader = it },
                                )
                                OutlinedTextField(
                                    value = sniHost,
                                    onValueChange = { sniHost = it },
                                    label = { Text("SNI") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            TunnelType.UDP_HYSTERIA -> {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFF101913),
                                    border = BorderStroke(1.dp, DarkDialogBorder),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "Uses your selected UDP Hysteria server (udpconfig.json, OBFS, Auth & Port Hopping). Optionally override TLS SNI below.",
                                        fontSize = 11.sp,
                                        color = DarkInkSecondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    )
                                }
                                OutlinedTextField(
                                    value = sniHost,
                                    onValueChange = { sniHost = it },
                                    label = { Text("SNI Override (Optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            TunnelType.V2RAY -> {
                                if (v2rayUseUri) {
                                    OutlinedTextField(
                                        value = v2rayUri,
                                        onValueChange = { v2rayUri = it },
                                        label = { Text("V2ray URI (vmess://, vless://, trojan://)") },
                                        minLines = 3,
                                        maxLines = 5,
                                        trailingIcon = {
                                            IconButton(onClick = {
                                                val pasted = clipboard.getText()?.text.orEmpty()
                                                if (pasted.isNotBlank()) v2rayUri = pasted
                                            }) {
                                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste URI")
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    AtNetDropdownField(
                                        label = "TLS Version",
                                        selectedLabel = tlsVersion.displayName,
                                        options = TlsVersionOption.entries.map { it.displayName to it },
                                        onSelect = { tlsVersion = it },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("tls_version_spinner"),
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
                                            onSelect = { v2rayProtocol = it },
                                            modifier = Modifier.weight(1f),
                                        )
                                        AtNetDropdownField(
                                            label = "V2ray Network",
                                            selectedLabel = v2rayNetwork.displayName,
                                            options = V2rayNetworkType.entries.map { it.displayName to it },
                                            onSelect = { v2rayNetwork = it },
                                            modifier = Modifier.weight(1.2f),
                                        )
                                    }

                                    OutlinedTextField(
                                        value = v2rayUuid,
                                        onValueChange = { v2rayUuid = it },
                                        label = {
                                            Text(
                                                if (v2rayProtocol == V2rayProtocolOption.TROJAN) {
                                                    "Trojan Password"
                                                } else {
                                                    "UUID"
                                                },
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = v2rayAddress,
                                            onValueChange = { v2rayAddress = it },
                                            label = { Text("Address") },
                                            placeholder = { Text("e.g. server1~server2") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1.7f),
                                        )
                                        OutlinedTextField(
                                            value = v2rayPort,
                                            onValueChange = { v2rayPort = it },
                                            label = { Text("Port") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = v2rayHost,
                                            onValueChange = { v2rayHost = it },
                                            label = { Text("Host") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1.3f),
                                        )
                                        OutlinedTextField(
                                            value = v2rayPath,
                                            onValueChange = { v2rayPath = it },
                                            label = { Text("Path / Service") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable { v2rayTlsEnabled = !v2rayTlsEnabled },
                                        ) {
                                            Checkbox(
                                                checked = v2rayTlsEnabled,
                                                onCheckedChange = { v2rayTlsEnabled = it },
                                            )
                                            Text("SNI/TLS", fontSize = 13.sp)
                                        }
                                        if (v2rayTlsEnabled) {
                                            AtNetDropdownField(
                                                label = "TLS Version",
                                                selectedLabel = tlsVersion.displayName,
                                                options = TlsVersionOption.entries.map { it.displayName to it },
                                                onSelect = { tlsVersion = it },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("tls_version_spinner"),
                                            )
                                        }
                                    }

                                    if (v2rayTlsEnabled) {
                                        OutlinedTextField(
                                            value = v2raySni,
                                            onValueChange = { v2raySni = it },
                                            label = { Text("SNI") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }

                            TunnelType.SLOW_DNS -> {
                                OutlinedTextField(
                                    value = bugDns,
                                    onValueChange = { bugDns = it },
                                    label = { Text("Bug DNS") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.size(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel", fontWeight = FontWeight.Medium)
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            modifier = Modifier.testTag("save_custom_tweak_button"),
                            onClick = {
                                val resolvedSetupMode = when (tunnelType) {
                                    TunnelType.SLOW_DNS -> {
                                        if (bugDns.trim().startsWith("https://", ignoreCase = true)) {
                                            SetupMode.DNSTT_DOH
                                        } else {
                                            SetupMode.DNSTT_UDP
                                        }
                                    }
                                    else -> tunnelType.setupMode
                                }
                                val resolvedProtocols = when (tunnelType) {
                                    TunnelType.UDP_HYSTERIA -> listOf(ProtocolType.HYSTERIA2)
                                    TunnelType.V2RAY -> listOf(ProtocolType.V2RAY)
                                    TunnelType.SLOW_DNS -> listOf(ProtocolType.DNSTT)
                                    else -> listOf(targetProto)
                                }
                                val resolvedTargetProtocol = if (tunnelType in setOf(
                                        TunnelType.HTTP_WS_PROXY,
                                        TunnelType.SSL_DIRECT,
                                        TunnelType.SSL_PAYLOAD,
                                        TunnelType.SSL_PAYLOAD_WS,
                                    )
                                ) {
                                    targetProto
                                } else {
                                    resolvedProtocols.first()
                                }
                                val hasPayload = tunnelType in setOf(
                                    TunnelType.HTTP_WS_PROXY,
                                    TunnelType.SSL_PAYLOAD,
                                    TunnelType.SSL_PAYLOAD_WS,
                                )
                                val hasProxy = tunnelType == TunnelType.HTTP_WS_PROXY ||
                                    tunnelType == TunnelType.SSL_PAYLOAD_WS
                                val finalSni = when (tunnelType) {
                                    TunnelType.V2RAY -> if (v2rayTlsEnabled) v2raySni.trim() else ""
                                    else -> sniHost.trim()
                                }
                                val finalWsHost = when (tunnelType) {
                                    TunnelType.V2RAY -> v2rayHost.trim()
                                    else -> ""
                                }

                                onSave(
                                    TweakProfile(
                                        id = "tweak_${UUID.randomUUID()}",
                                        name = tweakName.ifBlank { "${tunnelType.displayName} • ${serverNeed.displayName}" },
                                        networkTag = tweakInfo.ifBlank { serverNeed.displayName },
                                        tweakInfo = tweakInfo.trim(),
                                        tunnelType = tunnelType.displayName,
                                        serverNeed = serverNeed.displayName,
                                        useDefaultProxy = hasProxy && useDefaultProxy,
                                        targetProtocol = resolvedTargetProtocol,
                                        supportedProtocols = resolvedProtocols,
                                        isCustom = true,
                                        setupMode = resolvedSetupMode,
                                        autoReplaceHeader = !hasPayload || autoReplaceHeader,
                                        customPayload = if (hasPayload) payload else "",
                                        remoteProxyHost = if (hasProxy && !useDefaultProxy) customProxy.trim() else "",
                                        remoteProxyPort = if (hasProxy) (proxyPort.toIntOrNull() ?: 80) else 0,
                                        sniHost = finalSni,
                                        tlsVersion = tlsVersion.displayName,
                                        wsPath = if (tunnelType == TunnelType.V2RAY) v2rayPath.trim().ifBlank { "/" } else "/",
                                        wsHost = finalWsHost,
                                        v2rayUseUri = tunnelType == TunnelType.V2RAY && v2rayUseUri,
                                        v2rayUri = if (tunnelType == TunnelType.V2RAY && v2rayUseUri) v2rayUri.trim() else "",
                                        v2rayProtocol = v2rayProtocol.protocolKey,
                                        v2rayUuid = v2rayUuid.trim(),
                                        v2rayNetwork = v2rayNetwork.displayName,
                                        v2rayTlsEnabled = v2rayTlsEnabled,
                                        v2rayAddress = v2rayAddress.trim(),
                                        v2rayPort = v2rayPort.toIntOrNull() ?: 443,
                                        bugDns = if (tunnelType == TunnelType.SLOW_DNS) bugDns.trim() else "",
                                    ),
                                )
                            },
                        ) {
                            Text("OK", fontWeight = FontWeight.Bold)
                        }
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
            ) {
                Text(token, fontFamily = JetBrainsMono, fontSize = 11.sp)
            }
        }
    }
}
