package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.converter.V2RayJsonConverter
import com.example.data.model.ProtocolType
import com.example.data.model.ServerProfile
import com.example.data.model.SetupMode
import com.example.data.model.TweakProfile
import com.example.data.repository.AppPreferences
import com.example.ui.InstalledAppItem
import com.example.ui.theme.JetBrainsMono
import com.example.vpn.LogLevel
import com.example.vpn.NativeCapabilities
import com.example.vpn.VpnLogEntry
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerSelectorSheet(
    servers: List<ServerProfile>,
    selectedServerId: String,
    latencies: Map<String, Long?>,
    isProbing: Boolean,
    initialProtocolFilter: ProtocolType?,
    onSelect: (ServerProfile) -> Unit,
    onDeleteCustom: (String) -> Unit,
    onProbeAll: () -> Unit,
    onOpenCustomEditor: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var protocolFilter by remember(initialProtocolFilter) { mutableStateOf(initialProtocolFilter) }
    var searchQuery by remember { mutableStateOf("") }

    val filtered = remember(servers, protocolFilter, searchQuery) {
        servers.filter { server ->
            val matchesProto = server.isAutoSelect || protocolFilter == null || server.protocol == protocolFilter
            val matchesQuery = searchQuery.isBlank() ||
                server.name.contains(searchQuery, ignoreCase = true) ||
                server.host.contains(searchQuery, ignoreCase = true) ||
                server.countryCode.contains(searchQuery, ignoreCase = true)
            matchesProto && matchesQuery
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Select VPN Server",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${servers.size} nodes across 5 protocols",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = onProbeAll,
                        modifier = Modifier.testTag("probe_latencies_button"),
                    ) {
                        if (isProbing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Speed, contentDescription = "Test Server Latency")
                        }
                    }
                    Button(
                        onClick = onOpenCustomEditor,
                        modifier = Modifier.testTag("add_custom_server_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Custom")
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search server, country, or host...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_search_input"),
                shape = RoundedCornerShape(14.dp),
            )

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = protocolFilter == null,
                    onClick = { protocolFilter = null },
                    label = { Text("All") },
                    modifier = Modifier.testTag("filter_proto_all"),
                )
                ProtocolType.entries.forEach { proto ->
                    FilterChip(
                        selected = protocolFilter == proto,
                        onClick = { protocolFilter = if (protocolFilter == proto) null else proto },
                        label = { Text(proto.badgeLabel) },
                        modifier = Modifier.testTag("filter_proto_${proto.name.lowercase()}"),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(filtered, key = { it.id }) { server ->
                    val isSelected = server.id == selectedServerId
                    val ping = latencies[server.id]
                    ServerRowCard(
                        server = server,
                        isSelected = isSelected,
                        pingMs = ping,
                        onClick = { onSelect(server) },
                        onDelete = if (server.isCustom && !server.isAutoSelect) {
                            { onDeleteCustom(server.id) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerRowCard(
    server: ServerProfile,
    isSelected: Boolean,
    pingMs: Long?,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("server_item_${server.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            },
        ),
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                if (server.isAutoSelect) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text(
                        text = server.countryCode.ifBlank { "UN" },
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (server.isAutoSelect) {
                        "Auto probes fastest node for active tweak"
                    } else {
                        "${server.protocol.badgeLabel} • ${server.host}:${server.port}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (pingMs != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    Text(
                        text = "${pingMs}ms",
                        fontFamily = JetBrainsMono,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Delete Custom Server",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            } else if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected Server",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TweakSelectorSheet(
    tweaks: List<TweakProfile>,
    selectedTweakId: String,
    activeProtocol: ProtocolType,
    onSelect: (TweakProfile) -> Unit,
    onDeleteCustom: (String) -> Unit,
    onOpenCustomTweak: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var networkFilter by remember { mutableStateOf<String?>(null) }
    val tags = remember(tweaks) { tweaks.map { it.networkTag }.distinct() }

    val filtered = remember(tweaks, networkFilter) {
        tweaks.filter { networkFilter == null || it.networkTag == networkFilter }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Network Tweaks & Payloads",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Active protocol: ${activeProtocol.badgeLabel}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = onOpenCustomTweak,
                    modifier = Modifier.testTag("add_custom_tweak_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Payload")
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = networkFilter == null,
                    onClick = { networkFilter = null },
                    label = { Text("All Networks") },
                )
                tags.forEach { tag ->
                    FilterChip(
                        selected = networkFilter == tag,
                        onClick = { networkFilter = if (networkFilter == tag) null else tag },
                        label = { Text(tag) },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(400.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(filtered, key = { it.id }) { tweak ->
                    val isSelected = tweak.id == selectedTweakId
                    val compatible = activeProtocol in tweak.supportedProtocols
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelect(tweak) }
                            .testTag("tweak_item_${tweak.id}"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            },
                        ),
                        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tweak.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${tweak.networkTag} • ${tweak.setupMode.displayName}" +
                                        if (tweak.sniHost.isNotBlank()) " • SNI ${tweak.sniHost}" else "" +
                                        if (!compatible) " (Switches best node)" else "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (tweak.isCustom) {
                                IconButton(onClick = { onDeleteCustom(tweak.id) }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Delete Custom Tweak",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            } else if (isSelected) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected Tweak",
                                    tint = MaterialTheme.colorScheme.primary,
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
fun CustomServerEditorDialog(
    onPreviewXray: (String) -> Result<String>,
    onSave: (ServerProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var selectedProtocol by remember { mutableStateOf(ProtocolType.V2RAY) }
    var name by remember { mutableStateOf("") }
    var countryCode by remember { mutableStateOf("SG") }
    var host by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("443") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    // V2Ray
    var v2rayUri by remember { mutableStateOf("") }
    var v2rayJsonPreview by remember { mutableStateOf("") }
    var v2rayParseError by remember { mutableStateOf<String?>(null) }

    // OpenVPN
    var ovpnRaw by remember { mutableStateOf("") }
    val ovpnPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            }.getOrNull()?.let { content ->
                ovpnRaw = content
                if (name.isBlank()) name = "Custom OpenVPN"
            }
        }
    }

    // DNSTT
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
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        text = "Import / Add Server Config",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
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
                            onSave(
                                ServerProfile(
                                    id = "custom_${UUID.randomUUID()}",
                                    name = name.ifBlank { "${selectedProtocol.badgeLabel} ($parsedHost)" },
                                    countryCode = countryCode.ifBlank { "UN" }.uppercase().take(2),
                                    isCustom = true,
                                    protocol = selectedProtocol,
                                    host = parsedHost,
                                    port = portText.toIntOrNull() ?: selectedProtocol.defaultPort,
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
                        Text("SAVE", fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Protocol", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ProtocolType.entries.forEach { proto ->
                            FilterChip(
                                selected = selectedProtocol == proto,
                                onClick = {
                                    selectedProtocol = proto
                                    portText = proto.defaultPort.toString()
                                },
                                label = { Text(proto.badgeLabel) },
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Profile Name") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = countryCode,
                            onValueChange = { countryCode = it.take(2) },
                            label = { Text("CC") },
                            modifier = Modifier.width(80.dp),
                            singleLine = true,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text("Server Host / IP") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { portText = it },
                            label = { Text("Port") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(100.dp),
                            singleLine = true,
                        )
                    }

                    if (selectedProtocol == ProtocolType.SSH ||
                        selectedProtocol == ProtocolType.OPENVPN ||
                        selectedProtocol == ProtocolType.HYSTERIA2
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (selectedProtocol != ProtocolType.HYSTERIA2) {
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text("Username") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                )
                            }
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = {
                                    Text(
                                        if (selectedProtocol == ProtocolType.HYSTERIA2) "Auth Password" else "Password",
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                            )
                        }
                    }

                    when (selectedProtocol) {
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
                                    Spacer(Modifier.width(6.dp))
                                    Text("Paste URI")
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
                                    Text("Convert to Xray JSON")
                                }
                            }
                            if (v2rayParseError != null) {
                                Text(
                                    text = v2rayParseError!!,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (v2rayJsonPreview.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = v2rayJsonPreview,
                                        fontFamily = JetBrainsMono,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }
                        }

                        ProtocolType.OPENVPN -> {
                            OutlinedButton(
                                onClick = { ovpnPicker.launch(arrayOf("*/*")) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.FileOpen, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Import .ovpn File")
                            }
                            OutlinedTextField(
                                value = ovpnRaw,
                                onValueChange = { ovpnRaw = it },
                                label = { Text(".ovpn Profile Content") },
                                minLines = 6,
                                maxLines = 10,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        ProtocolType.DNSTT -> {
                            OutlinedTextField(
                                value = dnsResolver,
                                onValueChange = { dnsResolver = it },
                                label = { Text("UDP DNS Resolver (e.g., 8.8.8.8)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = dohUrl,
                                onValueChange = { dohUrl = it },
                                label = { Text("DoH URL (e.g., https://dns.google/dns-query)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = nameserverDomain,
                                onValueChange = { nameserverDomain = it },
                                label = { Text("Nameserver Domain (NS)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = dnsttPubKey,
                                onValueChange = { dnsttPubKey = it },
                                label = { Text("DNSTT Public Key (Hex)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                        }

                        ProtocolType.HYSTERIA2 -> {
                            OutlinedTextField(
                                value = portHopping,
                                onValueChange = { portHopping = it },
                                label = { Text("Port Hopping Range (e.g., 20000-50000)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = obfsPass,
                                onValueChange = { obfsPass = it },
                                label = { Text("Salamander Obfs Password (Optional)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = upMbps,
                                    onValueChange = { upMbps = it },
                                    label = { Text("Up Mbps") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = downMbps,
                                    onValueChange = { downMbps = it },
                                    label = { Text("Down Mbps") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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

                        ProtocolType.SSH -> {
                            Text(
                                text = "Tip: Pair this SSH node with an HTTP Payload or SSL/SNI Tweak from Spinner 2.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
    var name by remember { mutableStateOf("") }
    var networkTag by remember { mutableStateOf("Universal") }
    var setupMode by remember { mutableStateOf(SetupMode.HTTP_PAYLOAD) }
    var payload by remember {
        mutableStateOf("CONNECT [host_port] [protocol][crlf]Host: [sni][crlf][crlf]")
    }
    var proxyHost by remember { mutableStateOf("") }
    var proxyPort by remember { mutableStateOf("8080") }
    var sniHost by remember { mutableStateOf("") }
    var wsHost by remember { mutableStateOf("") }
    var wsPath by remember { mutableStateOf("/") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        text = "Payload & Tweak Builder",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        modifier = Modifier.testTag("save_custom_tweak_button"),
                        onClick = {
                            onSave(
                                TweakProfile(
                                    id = "tweak_${UUID.randomUUID()}",
                                    name = name.ifBlank { "$networkTag — ${setupMode.displayName}" },
                                    networkTag = networkTag.ifBlank { "Universal" },
                                    supportedProtocols = ProtocolType.entries,
                                    isCustom = true,
                                    setupMode = setupMode,
                                    customPayload = payload,
                                    remoteProxyHost = proxyHost.trim(),
                                    remoteProxyPort = proxyPort.toIntOrNull() ?: 8080,
                                    sniHost = sniHost.trim(),
                                    wsPath = wsPath.trim().ifBlank { "/" },
                                    wsHost = wsHost.trim(),
                                ),
                            )
                        },
                    ) {
                        Text("SAVE", fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Tweak Name") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = networkTag,
                            onValueChange = { networkTag = it },
                            label = { Text("Network Tag") },
                            modifier = Modifier.width(130.dp),
                            singleLine = true,
                        )
                    }

                    Text("Setup Mode", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SetupMode.entries.forEach { mode ->
                            FilterChip(
                                selected = setupMode == mode,
                                onClick = { setupMode = mode },
                                label = { Text(mode.displayName) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = sniHost,
                        onValueChange = { sniHost = it },
                        label = { Text("SNI / Bug Host (e.g., cdn.cloudflare.net)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = proxyHost,
                            onValueChange = { proxyHost = it },
                            label = { Text("Remote Proxy Host") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = proxyPort,
                            onValueChange = { proxyPort = it },
                            label = { Text("Port") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(96.dp),
                            singleLine = true,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = wsHost,
                            onValueChange = { wsHost = it },
                            label = { Text("WS Host Header") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = wsPath,
                            onValueChange = { wsPath = it },
                            label = { Text("WS Path") },
                            modifier = Modifier.width(110.dp),
                            singleLine = true,
                        )
                    }

                    OutlinedTextField(
                        value = payload,
                        onValueChange = { payload = it },
                        label = { Text("Custom Payload Template") },
                        minLines = 4,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text("Insert Token", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("[host]", "[port]", "[host_port]", "[protocol]", "[crlf]", "[split]").forEach { token ->
                            OutlinedButton(
                                onClick = { payload += token },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(token, fontFamily = JetBrainsMono, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LogsAndDiagnosticsDialog(
    logs: List<VpnLogEntry>,
    nativeCaps: NativeCapabilities,
    publicIp: String,
    publicLocation: String,
    onRefreshIp: () -> Unit,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        text = "Tunnel Logs & Protocol Engines",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClearLogs) {
                        Text("CLEAR")
                    }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Public,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Public IP Check", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    text = if (publicLocation.isNotBlank()) "$publicIp ($publicLocation)" else publicIp,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            IconButton(onClick = onRefreshIp) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Public IP")
                            }
                        }
                    }

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Native Engine Validation (ELF / ABI / AAR)",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            EngineBadgeRow("SSH2 (mwiede/JSch)", true, "Built-in • Active")
                            if (nativeCaps.validations.isNotEmpty()) {
                                nativeCaps.validations.forEach { info ->
                                    EngineBadgeRow(
                                        label = info.name,
                                        ready = info.isValid,
                                        fallbackNote = info.detail,
                                    )
                                }
                            } else {
                                EngineBadgeRow("libhev-socks5-tunnel.so", nativeCaps.hasHevSocks5Tunnel, "Validating...")
                                EngineBadgeRow("libv2ray.aar (Xray)", nativeCaps.hasXrayAar, "Validating...")
                                EngineBadgeRow("libhysteria.so (Hysteria 2)", nativeCaps.hasHysteria2, "Validating...")
                                EngineBadgeRow("libdnstt.so (DNSTT)", nativeCaps.hasDnstt, "Validating...")
                                EngineBadgeRow("libovpnexec.so (OpenVPN)", nativeCaps.hasOpenVpn, "Validating...")
                            }
                        }
                    }

                    Text("Live Tunnel Logs", style = MaterialTheme.typography.titleMedium)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF0E1712),
                    ) {
                        if (logs.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Rounded.Terminal,
                                        contentDescription = null,
                                        tint = Color(0xFF7CA388),
                                        modifier = Modifier.size(32.dp),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "Tap Start to stream live protocol logs",
                                        color = Color(0xFF7CA388),
                                        fontFamily = JetBrainsMono,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                items(logs, key = { it.id }) { log ->
                                    val color = when (log.level) {
                                        LogLevel.ERROR -> Color(0xFFFF7A7A)
                                        LogLevel.WARN -> Color(0xFFFFCF66)
                                        LogLevel.PROTOCOL -> Color(0xFF6EF397)
                                        LogLevel.INFO -> Color(0xFFD5E6DA)
                                    }
                                    Text(
                                        text = "[${log.timestamp}] ${log.message}",
                                        fontFamily = JetBrainsMono,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        color = color,
                                    )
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
private fun EngineBadgeRow(label: String, ready: Boolean, fallbackNote: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, fontFamily = JetBrainsMono, fontSize = 11.sp)
        Text(
            text = if (ready) "READY" else fallbackNote,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (ready) Color(0xFF009E1B) else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SettingsAndSplitTunnelDialog(
    preferences: AppPreferences,
    installedApps: List<InstalledAppItem>,
    onSaveDns: (primary: String, secondary: String, udp: Boolean, wakeLock: Boolean) -> Unit,
    onToggleSplitApp: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    var primaryDns by remember(preferences) { mutableStateOf(preferences.customDnsPrimary) }
    var secondaryDns by remember(preferences) { mutableStateOf(preferences.customDnsSecondary) }
    var udpEnabled by remember(preferences) { mutableStateOf(preferences.udpForwardingEnabled) }
    var wakeLockEnabled by remember(preferences) { mutableStateOf(preferences.wakeLockEnabled) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        text = "VPN Settings & Split Tunneling",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            onSaveDns(primaryDns, secondaryDns, udpEnabled, wakeLockEnabled)
                            onDismiss()
                        },
                    ) {
                        Text("APPLY", fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider()

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Custom DNS Resolvers", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = primaryDns,
                                onValueChange = { primaryDns = it },
                                label = { Text("Primary DNS") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = secondaryDns,
                                onValueChange = { secondaryDns = it },
                                label = { Text("Secondary DNS") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("UDP Forwarding (QUIC / VoIP)")
                            Switch(checked = udpEnabled, onCheckedChange = { udpEnabled = it })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Keep Tunnel Awake (WakeLock)")
                            Switch(checked = wakeLockEnabled, onCheckedChange = { wakeLockEnabled = it })
                        }
                    }
                    item {
                        HorizontalDivider()
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("Split Tunneling (Bypass VPN)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Checked apps bypass the VPN tunnel directly",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    items(installedApps, key = { it.packageName }) { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onToggleSplitApp(app.packageName) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = app.isExcluded,
                                onCheckedChange = { onToggleSplitApp(app.packageName) },
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
