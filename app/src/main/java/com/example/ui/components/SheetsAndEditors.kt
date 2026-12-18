package com.example.ui.components

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.ProtocolType
import com.example.data.model.ServerProfile
import com.example.data.model.TweakProfile
import com.example.data.repository.AppPreferences
import com.example.ui.InstalledAppItem
import com.example.ui.theme.DarkInkPrimary
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MyApplicationTheme
import com.example.vpn.LogStyle
import com.example.vpn.NativeCapabilities
import com.example.vpn.VpnLogEntry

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

    MyApplicationTheme(darkTheme = true) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = DarkDialogSurface,
            contentColor = DarkInkPrimary,
            tonalElevation = 0.dp,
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
                        text = if (servers.isEmpty()) {
                            "No custom servers configured"
                        } else {
                            "${servers.size} custom server${if (servers.size == 1) "" else "s"}"
                        },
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
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = if (servers.isEmpty()) {
                                "No custom servers added yet"
                            } else {
                                "No servers match the filter"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (servers.isEmpty()) {
                            Button(onClick = onOpenCustomEditor) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Custom Server")
                            }
                        }
                    }
                }
            } else {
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
                        "${server.protocol.badgeLabel} • ${server.serverType} • ${server.host}:${server.port}"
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

    MyApplicationTheme(darkTheme = true) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = DarkDialogSurface,
            contentColor = DarkInkPrimary,
            tonalElevation = 0.dp,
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
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = if (tweaks.isEmpty()) {
                                "No custom payloads or tweaks added yet"
                            } else {
                                "No tweaks match the filter"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (tweaks.isEmpty()) {
                            Button(onClick = onOpenCustomTweak) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Custom Payload")
                            }
                        }
                    }
                }
            } else {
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
                                        text = buildString {
                                            append(tweak.tweakInfo.ifBlank { tweak.networkTag })
                                            append(" • ")
                                            append(tweak.tunnelType.ifBlank { tweak.setupMode.displayName })
                                            if (tweak.isSslMode()) append(" • ${tweak.tlsVersion}")
                                            if (tweak.sniHost.isNotBlank()) append(" • SNI ${tweak.sniHost}")
                                            if (!compatible && !tweak.isV2rayTweak()) append(" (Switches best node)")
                                        },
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
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    BackHandler(onBack = onDismiss)
    var showEngineDetails by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.lastIndex)
        }
    }

    MyApplicationTheme(darkTheme = true) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            EnsureTransparentDarkDialogWindow()
            MyApplicationTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    color = DarkDialogSurface,
                    contentColor = DarkInkPrimary,
                    tonalElevation = 0.dp,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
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
                                text = "AT NET VPN • Logs",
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
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Rounded.Public,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Public IP Check", style = MaterialTheme.typography.labelMedium)
                                        Text(
                                            text = if (publicLocation.isNotBlank()) "$publicIp ($publicLocation)" else publicIp,
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                        )
                                    }
                                    IconButton(onClick = onRefreshIp) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Public IP")
                                    }
                                }
                            }

                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { showEngineDetails = !showEngineDetails },
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    val readyCount = nativeCaps.validations.count { it.isValid }
                                    val totalCount = nativeCaps.validations.size
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Built-in Protocol Libraries (jniLibs)",
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            Text(
                                                text = if (totalCount > 0) {
                                                    "SSH2 + $readyCount/$totalCount built-in .so engines ready"
                                                } else {
                                                    "Verifying jniLibs/*.so engines..."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color(0xFF8AA895),
                                            )
                                        }
                                        Icon(
                                            imageVector = if (showEngineDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = "Toggle Engine Details",
                                        )
                                    }
                                    if (showEngineDetails) {
                                        HorizontalDivider(color = Color(0xFF233228))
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
                                            EngineBadgeRow("libhev-socks5-tunnel.so", nativeCaps.hasHevSocks5Tunnel, "Checking...")
                                            EngineBadgeRow("libgojni.so (V2Ray / Xray)", nativeCaps.hasXrayAar, "Checking...")
                                            EngineBadgeRow("libhysteria.so (Hysteria 2)", nativeCaps.hasHysteria2, "Checking...")
                                            EngineBadgeRow("libdnstt.so (DNSTT)", nativeCaps.hasDnstt, "Checking...")
                                            EngineBadgeRow("libovpnexec.so (OpenVPN)", nativeCaps.hasOpenVpn, "Checking...")
                                        }
                                    }
                                }
                            }

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                shape = RoundedCornerShape(14.dp),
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
                                        state = listState,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(vertical = 4.dp),
                                    ) {
                                        items(logs, key = { it.id }) { log ->
                                            val (textColor, weight) = when (log.style) {
                                                LogStyle.BOLD -> Color(0xFFF0F7F2) to FontWeight.Bold
                                                LogStyle.SUCCESS_GREEN -> Color(0xFF2EE65E) to FontWeight.Bold
                                                LogStyle.READY_ORANGE -> Color(0xFFFF9E2C) to FontWeight.Bold
                                                LogStyle.WARNING -> Color(0xFFFFCF66) to FontWeight.Normal
                                                LogStyle.ERROR -> Color(0xFFFF7A7A) to FontWeight.Medium
                                                LogStyle.DEFAULT -> Color(0xFFD5E6DA) to FontWeight.Normal
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                            ) {
                                                val formattedLog = remember(log.timestamp, log.message) {
                                                    buildFormattedLogText(log.timestamp, log.message)
                                                }
                                                Text(
                                                    text = formattedLog,
                                                    fontFamily = JetBrainsMono,
                                                    fontSize = 12.sp,
                                                    fontWeight = weight,
                                                    lineHeight = 16.sp,
                                                    color = textColor,
                                                )
                                            }
                                            HorizontalDivider(
                                                thickness = 0.6.dp,
                                                color = Color(0xFF1F2D24),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp),
                    )
                    }
                }
            }
        }
    }
}

internal fun buildFormattedLogText(timestamp: String, message: String): AnnotatedString {
    return buildAnnotatedString {
        append("[")
        append(timestamp)
        append("]: ")
        var cursor = 0
        while (cursor < message.length) {
            val openIdx = message.indexOf("<b>", startIndex = cursor, ignoreCase = true)
            if (openIdx < 0) {
                append(message.substring(cursor).replace("</b>", "", ignoreCase = true))
                break
            }
            if (openIdx > cursor) {
                append(message.substring(cursor, openIdx).replace("</b>", "", ignoreCase = true))
            }
            val contentStart = openIdx + 3
            val closeIdx = message.indexOf("</b>", startIndex = contentStart, ignoreCase = true)
            if (closeIdx < 0) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(message.substring(contentStart))
                }
                break
            }
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append(message.substring(contentStart, closeIdx))
            }
            cursor = closeIdx + 4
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

    MyApplicationTheme(darkTheme = true) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            EnsureTransparentDarkDialogWindow()
            MyApplicationTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    color = DarkDialogSurface,
                    contentColor = DarkInkPrimary,
                    tonalElevation = 0.dp,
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
}
}
