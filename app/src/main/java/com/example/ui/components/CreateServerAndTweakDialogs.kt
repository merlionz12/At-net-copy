package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.converter.V2RayJsonConverter
import com.example.data.model.ProtocolType
import com.example.data.model.ServerNeedType
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TunnelType
import com.example.data.model.TweakProfile
import com.example.ui.theme.JetBrainsMono
import java.util.UUID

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

private const val DEFAULT_PAYLOAD_TEMPLATE =
    "GET / HTTP/1.1[crlf]Host: [host][crlf]Connection: Upgrade[crlf]User-Agent: [ua][crlf]Upgrade: websocket[crlf][crlf]"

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
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { (display, value) ->
                DropdownMenuItem(
                    text = { Text(display) },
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
    var selectedFlag by remember { mutableStateOf(FLAG_OPTIONS.first()) }
    var selectedProtocol by remember { mutableStateOf(ProtocolType.OPENVPN) }

    var tcpPortText by remember { mutableStateOf("110") }
    var udpPortText by remember { mutableStateOf("53") }
    var sslPortText by remember { mutableStateOf("443") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    // OpenVPN Certificate / Profile
    var ovpnRaw by remember { mutableStateOf("") }
    val ovpnPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            }.getOrNull()?.let { content ->
                ovpnRaw = content
                if (serverName.isBlank()) serverName = "Custom OpenVPN"
            }
        }
    }

    // V2Ray / Xray
    var v2rayUri by remember { mutableStateOf("") }
    var v2rayJsonPreview by remember { mutableStateOf("") }
    var v2rayParseError by remember { mutableStateOf<String?>(null) }

    // DNSTT Slow DNS
    var dnsResolver by remember { mutableStateOf("8.8.8.8") }
    var dohUrl by remember { mutableStateOf("https://dns.google/dns-query") }
    var nameserverDomain by remember { mutableStateOf("") }
    var dnsttPubKey by remember { mutableStateOf("") }

    // Hysteria 2
    var portHopping by remember { mutableStateOf("20000-50000") }
    var obfsPass by remember { mutableStateOf("") }
    var upMbps by remember { mutableStateOf("50") }
    var downMbps by remember { mutableStateOf("100") }
    var allowInsecure by remember { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .navigationBarsPadding()
                .imePadding(),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFFEDF2EC),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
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
                            selectedLabel = selectedFlag.first,
                            options = FLAG_OPTIONS.map { it.first to it },
                            onSelect = { selectedFlag = it },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    AtNetDropdownField(
                        label = "Server Protocol",
                        selectedLabel = selectedProtocol.badgeLabel,
                        options = ProtocolType.entries.map { it.badgeLabel to it },
                        onSelect = { proto ->
                            selectedProtocol = proto
                            tcpPortText = proto.defaultPort.toString()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    when (selectedProtocol) {
                        ProtocolType.OPENVPN, ProtocolType.SSH -> {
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
                            if (selectedProtocol == ProtocolType.OPENVPN) {
                                OutlinedTextField(
                                    value = ovpnRaw,
                                    onValueChange = { ovpnRaw = it },
                                    label = { Text("Openvpn Certificate") },
                                    trailingIcon = {
                                        IconButton(onClick = { ovpnPicker.launch(arrayOf("*/*")) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.FileOpen,
                                                contentDescription = "Import .ovpn file",
                                            )
                                        }
                                    },
                                    minLines = 2,
                                    maxLines = 5,
                                    modifier = Modifier.fillMaxWidth(),
                                )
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
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = v2rayJsonPreview,
                                        fontFamily = JetBrainsMono,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }
                        }

                        ProtocolType.HYSTERIA2 -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = sslPortText,
                                    onValueChange = { sslPortText = it },
                                    label = { Text("Port") },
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
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Auth Password") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = obfsPass,
                                    onValueChange = { obfsPass = it },
                                    label = { Text("Obfs Password") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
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
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Allow Insecure TLS")
                                Switch(checked = allowInsecure, onCheckedChange = { allowInsecure = it })
                            }
                        }

                        ProtocolType.DNSTT -> {
                            OutlinedTextField(
                                value = dnsResolver,
                                onValueChange = { dnsResolver = it },
                                label = { Text("UDP DNS Resolver (e.g., 8.8.8.8)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = dohUrl,
                                onValueChange = { dohUrl = it },
                                label = { Text("DoH URL (Optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = nameserverDomain,
                                onValueChange = { nameserverDomain = it },
                                label = { Text("Nameserver Domain (NS)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = dnsttPubKey,
                                onValueChange = { dnsttPubKey = it },
                                label = { Text("DNSTT Public Key (Hex)") },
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
                        Text("Exit", fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        modifier = Modifier.testTag("save_custom_server_button"),
                        onClick = {
                            val parsedHost = when {
                                host.isNotBlank() -> host.trim()
                                selectedProtocol == ProtocolType.V2RAY && v2rayUri.isNotBlank() ->
                                    runCatching { Uri.parse(v2rayUri.trim()).host.orEmpty() }
                                        .getOrDefault("xray-node")
                                        .ifBlank { "xray-node" }
                                else -> "custom.node.net"
                            }
                            val finalJson = if (selectedProtocol == ProtocolType.V2RAY && v2rayUri.isNotBlank()) {
                                runCatching { V2RayJsonConverter.convertUriToJson(v2rayUri.trim()) }
                                    .getOrDefault(v2rayJsonPreview)
                            } else {
                                v2rayJsonPreview
                            }
                            val tcp = tcpPortText.toIntOrNull() ?: selectedProtocol.defaultPort
                            val udp = udpPortText.toIntOrNull() ?: 53
                            val ssl = sslPortText.toIntOrNull() ?: 443
                            val primaryPort = when (selectedProtocol) {
                                ProtocolType.HYSTERIA2, ProtocolType.V2RAY -> ssl
                                ProtocolType.DNSTT -> udp
                                else -> tcp
                            }
                            onSave(
                                ServerProfile(
                                    id = "custom_${UUID.randomUUID()}",
                                    name = serverName.ifBlank { "${selectedProtocol.badgeLabel} ($parsedHost)" },
                                    countryCode = selectedFlag.second,
                                    isCustom = true,
                                    protocol = selectedProtocol,
                                    serverType = serverType,
                                    host = parsedHost,
                                    port = primaryPort,
                                    tcpPort = tcp,
                                    udpPort = udp,
                                    sslPort = ssl,
                                    username = username.trim(),
                                    password = password,
                                    ovpnRawContent = ovpnRaw,
                                    dnsResolver = dnsResolver.trim(),
                                    dohUrl = dohUrl.trim(),
                                    nameserverDomain = nameserverDomain.trim(),
                                    publicKey = dnsttPubKey.trim(),
                                    portHoppingRange = portHopping.trim(),
                                    obfsPassword = obfsPass,
                                    upMbps = upMbps.toIntOrNull() ?: 50,
                                    downMbps = downMbps.toIntOrNull() ?: 100,
                                    allowInsecure = allowInsecure,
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

@Composable
fun CustomTweakEditorDialog(
    onSave: (TweakProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    var tweakName by remember { mutableStateOf("") }
    var tweakInfo by remember { mutableStateOf("") }
    var tunnelType by remember { mutableStateOf(TunnelType.HTTP_WS_PROXY) }
    var serverNeed by remember { mutableStateOf(ServerNeedType.NORMAL) }
    var targetProto by remember { mutableStateOf(ProtocolType.OPENVPN) }
    var proxyPort by remember { mutableStateOf("80") }
    var useDefaultProxy by remember { mutableStateOf(false) }
    var customProxy by remember { mutableStateOf("") }
    var payload by remember { mutableStateOf(DEFAULT_PAYLOAD_TEMPLATE) }
    var sniHost by remember { mutableStateOf("") }
    var wsHost by remember { mutableStateOf("") }
    var wsPath by remember { mutableStateOf("/") }
    var dnsttDoH by remember { mutableStateOf(false) }

    val usesOvpnOrSsh = tunnelType in setOf(
        TunnelType.HTTP_WS_PROXY,
        TunnelType.SSL_DIRECT,
        TunnelType.SSL_PAYLOAD,
        TunnelType.SSL_PAYLOAD_WS,
    )
    val usesPayloadAndProxy = tunnelType in setOf(
        TunnelType.HTTP_WS_PROXY,
        TunnelType.SSL_PAYLOAD,
        TunnelType.SSL_PAYLOAD_WS,
    )
    val usesSni = tunnelType in setOf(
        TunnelType.SSL_DIRECT,
        TunnelType.SSL_PAYLOAD,
        TunnelType.SSL_PAYLOAD_WS,
        TunnelType.V2RAY,
        TunnelType.UDP_HYSTERIA,
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .navigationBarsPadding()
                .imePadding(),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFFEDF2EC),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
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

                    AtNetDropdownField(
                        label = "Tunnel Type",
                        selectedLabel = tunnelType.displayName,
                        options = TunnelType.entries.map { it.displayName to it },
                        onSelect = { tunnelType = it },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    AtNetDropdownField(
                        label = "Server Need",
                        selectedLabel = serverNeed.displayName,
                        options = ServerNeedType.entries
                            .filter { it != ServerNeedType.WS_SERVER }
                            .map { it.displayName to it },
                        onSelect = { serverNeed = it },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (usesOvpnOrSsh) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { targetProto = ProtocolType.OPENVPN },
                            ) {
                                RadioButton(
                                    selected = targetProto == ProtocolType.OPENVPN,
                                    onClick = { targetProto = ProtocolType.OPENVPN },
                                )
                                Text("OVPN", fontWeight = FontWeight.Medium)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { targetProto = ProtocolType.SSH },
                            ) {
                                RadioButton(
                                    selected = targetProto == ProtocolType.SSH,
                                    onClick = { targetProto = ProtocolType.SSH },
                                )
                                Text("SSH", fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (usesPayloadAndProxy) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedTextField(
                                value = proxyPort,
                                onValueChange = { proxyPort = it },
                                label = { Text("ProxyPort") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.width(126.dp),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { useDefaultProxy = !useDefaultProxy },
                            ) {
                                Checkbox(
                                    checked = useDefaultProxy,
                                    onCheckedChange = { useDefaultProxy = it },
                                )
                                Text("Use Default Proxy", fontSize = 14.sp)
                            }
                        }

                        OutlinedTextField(
                            value = customProxy,
                            onValueChange = { customProxy = it },
                            label = { Text("Custom Proxy") },
                            enabled = !useDefaultProxy,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = payload,
                            onValueChange = { payload = it },
                            label = { Text("Payload") },
                            minLines = 3,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf("[host]", "[port]", "[ua]", "[crlf]", "[split]").forEach { token ->
                                OutlinedButton(
                                    onClick = { payload += token },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(token, fontFamily = JetBrainsMono, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    if (usesSni) {
                        OutlinedTextField(
                            value = sniHost,
                            onValueChange = { sniHost = it },
                            label = { Text("SNI / Bug Host (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (tunnelType == TunnelType.V2RAY || tunnelType == TunnelType.SSL_PAYLOAD_WS) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = wsHost,
                                onValueChange = { wsHost = it },
                                label = { Text("WS / CDN Host") },
                                singleLine = true,
                                modifier = Modifier.weight(1.4f),
                            )
                            OutlinedTextField(
                                value = wsPath,
                                onValueChange = { wsPath = it },
                                label = { Text("Path") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (tunnelType == TunnelType.SLOW_DNS) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilterChip(
                                selected = !dnsttDoH,
                                onClick = { dnsttDoH = false },
                                label = { Text("UDP DNS 53") },
                            )
                            FilterChip(
                                selected = dnsttDoH,
                                onClick = { dnsttDoH = true },
                                label = { Text("DoH Tunnel") },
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
                                TunnelType.SLOW_DNS -> if (dnsttDoH) SetupMode.DNSTT_DOH else SetupMode.DNSTT_UDP
                                else -> tunnelType.setupMode
                            }
                            val resolvedProtocols = when (tunnelType) {
                                TunnelType.UDP_HYSTERIA -> listOf(ProtocolType.HYSTERIA2)
                                TunnelType.V2RAY -> listOf(ProtocolType.V2RAY)
                                TunnelType.SLOW_DNS -> listOf(ProtocolType.DNSTT)
                                else -> listOf(targetProto)
                            }
                            val resolvedTargetProtocol = if (usesOvpnOrSsh) {
                                targetProto
                            } else {
                                resolvedProtocols.first()
                            }
                            onSave(
                                TweakProfile(
                                    id = "tweak_${UUID.randomUUID()}",
                                    name = tweakName.ifBlank { "${tunnelType.displayName} • ${serverNeed.displayName}" },
                                    networkTag = tweakInfo.ifBlank { serverNeed.displayName },
                                    tweakInfo = tweakInfo.trim(),
                                    tunnelType = tunnelType.displayName,
                                    serverNeed = serverNeed.displayName,
                                    useDefaultProxy = useDefaultProxy,
                                    targetProtocol = resolvedTargetProtocol,
                                    supportedProtocols = resolvedProtocols,
                                    isCustom = true,
                                    setupMode = resolvedSetupMode,
                                    customPayload = if (usesPayloadAndProxy) payload else "",
                                    remoteProxyHost = if (useDefaultProxy) "" else customProxy.trim(),
                                    remoteProxyPort = proxyPort.toIntOrNull() ?: 80,
                                    sniHost = sniHost.trim(),
                                    wsPath = wsPath.trim().ifBlank { "/" },
                                    wsHost = wsHost.trim(),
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
