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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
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
import com.example.data.model.ServerNeedType
import com.example.data.model.ServerProfile
import com.example.data.model.TweakProfile
import com.example.data.repository.AppPreferences
import com.example.data.repository.FormDraftPrefs
import com.example.ui.InstalledAppItem
import com.example.ui.theme.DarkInkPrimary
import com.example.ui.theme.DarkInkSecondary
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MyApplicationTheme
import com.example.vpn.LogStyle
import com.example.vpn.NativeCapabilities
import com.example.vpn.VpnLogEntry
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerSelectorSheet(
    servers: List<ServerProfile>,
    selectedServerId: String,
    latencies: Map<String, Long?>,
    isProbing: Boolean,
    initialProtocolFilter: ProtocolType?,
    allowedProtocols: Set<ProtocolType> = ProtocolType.entries.toSet(),
    requiredServerType: String? = null,
    initialStartOnAddTab: Boolean = false,
    onSelect: (ServerProfile) -> Unit,
    onSaveServer: (ServerProfile) -> Unit,
    onPreviewXray: (String) -> Result<String>,
    onDeleteCustom: (String) -> Unit,
    onProbeAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val draftPrefs = remember(context) { FormDraftPrefs(context) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lockedProtocol = remember(allowedProtocols) { allowedProtocols.singleOrNull() }
    var activeTab by remember(initialStartOnAddTab) {
        mutableStateOf(if (initialStartOnAddTab) 1 else 0)
    }
    var editingServer by remember { mutableStateOf<ServerProfile?>(null) }

    val activeProto = remember(lockedProtocol, initialProtocolFilter, allowedProtocols) {
        when {
            lockedProtocol != null -> lockedProtocol
            initialProtocolFilter != null && initialProtocolFilter in allowedProtocols -> initialProtocolFilter
            else -> null
        }
    }
    val lockedServerType = remember(requiredServerType) {
        requiredServerType?.takeIf { it.isNotBlank() }?.let { ServerNeedType.fromString(it) }
    }
    val selectedServerType = remember(lockedServerType) {
        lockedServerType ?: ServerNeedType.fromString(draftPrefs.loadActiveServerTypeFilter())
    }
    var searchQuery by remember { mutableStateOf("") }
    val showServerTypeSpinner = when {
        activeProto == ProtocolType.DNSTT || activeProto == ProtocolType.V2RAY || activeProto == ProtocolType.HYSTERIA2 -> false
        activeProto == ProtocolType.OPENVPN || activeProto == ProtocolType.SSH -> true
        else -> allowedProtocols.any { it == ProtocolType.OPENVPN || it == ProtocolType.SSH }
    }
    val activeServerType = lockedServerType ?: selectedServerType

    val compatibleServers = remember(servers, allowedProtocols, lockedServerType) {
        servers.filter { server ->
            server.isAutoSelect || (
                server.protocol in allowedProtocols &&
                    (lockedServerType == null || server.matchesPayloadType(lockedServerType.displayName))
                )
        }
    }

    val filtered = remember(compatibleServers, activeProto, searchQuery, showServerTypeSpinner, activeServerType) {
        compatibleServers.filter { server ->
            val matchesProto = server.isAutoSelect || activeProto == null || server.protocol == activeProto
            val matchesServerType = server.isAutoSelect || !showServerTypeSpinner || !server.supportsServerType() ||
                server.matchesPayloadType(activeServerType.displayName)
            val matchesQuery = searchQuery.isBlank() ||
                server.name.contains(searchQuery, ignoreCase = true) ||
                server.countryCode.contains(searchQuery, ignoreCase = true) ||
                server.serverType.contains(searchQuery, ignoreCase = true) ||
                server.protocol.badgeLabel.contains(searchQuery, ignoreCase = true)
            matchesProto && matchesServerType && matchesQuery
        }
    }

    if (activeTab == 1) {
        BackHandler {
            editingServer = null
            activeTab = 0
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
                    .imePadding()
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Servers & Protocol Profiles",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = DarkInkPrimary,
                    )
                    if (activeTab == 0) {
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
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 2-Tab Bar matching Screenshot 1: Saved (N) | Add/Edit Server
                Row(modifier = Modifier.fillMaxWidth()) {
                    val savedSelected = activeTab == 0
                    val formSelected = activeTab == 1
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .background(if (savedSelected) Color(0xFF1E2D22) else Color.Transparent)
                            .clickable {
                                editingServer = null
                                activeTab = 0
                            }
                            .testTag("servers_tab_saved"),
                    ) {
                        Text(
                            text = "Saved (${compatibleServers.size})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (savedSelected) EmeraldBright else DarkInkSecondary,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(vertical = 12.dp),
                        )
                        if (savedSelected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .background(EmeraldBright),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .background(if (formSelected) Color(0xFF1E2D22) else Color.Transparent)
                            .clickable {
                                activeTab = 1
                            }
                            .testTag("servers_tab_form"),
                    ) {
                        Text(
                            text = if (editingServer != null) "Edit Server" else "Add Server",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (formSelected) EmeraldBright else DarkInkSecondary,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(vertical = 12.dp),
                        )
                        if (formSelected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .background(EmeraldBright),
                            )
                        }
                    }
                }
                HorizontalDivider(color = DarkDialogBorder)

                Spacer(Modifier.height(10.dp))

                if (activeTab == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search server name or country...") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("server_search_input"),
                            shape = RoundedCornerShape(14.dp),
                        )
                        Button(
                            onClick = {
                                editingServer = null
                                activeTab = 1
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("add_custom_server_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add")
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    if (filtered.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(320.dp),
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
                                    text = when {
                                        compatibleServers.isEmpty() && lockedProtocol != null && lockedServerType != null ->
                                            "No ${lockedProtocol.badgeLabel} (${lockedServerType.displayName}) servers yet"
                                        compatibleServers.isEmpty() && lockedProtocol != null ->
                                            "No ${lockedProtocol.badgeLabel} servers added yet"
                                        compatibleServers.isEmpty() ->
                                            "No custom servers added yet"
                                        showServerTypeSpinner ->
                                            "No ${activeServerType.displayName} servers match the filter"
                                        else ->
                                            "No servers match the filter"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (compatibleServers.isEmpty() || showServerTypeSpinner) {
                                    Button(
                                        onClick = {
                                            editingServer = null
                                            activeTab = 1
                                        },
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (lockedProtocol != null) {
                                                "Add ${lockedProtocol.badgeLabel} Server"
                                            } else {
                                                "Add Custom Server"
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(390.dp),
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
                                    onEdit = if (server.isCustom && !server.isAutoSelect) {
                                        {
                                            editingServer = server
                                            activeTab = 1
                                        }
                                    } else {
                                        null
                                    },
                                    onDelete = if (server.isCustom && !server.isAutoSelect) {
                                        { onDeleteCustom(server.id) }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 520.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 20.dp),
                    ) {
                        ServerSetupForm(
                            editingServer = editingServer,
                            initialProtocol = editingServer?.protocol
                                ?: lockedProtocol
                                ?: initialProtocolFilter
                                ?: allowedProtocols.firstOrNull()
                                ?: ProtocolType.OPENVPN,
                            initialServerType = if (showServerTypeSpinner) activeServerType else null,
                            lockedProtocols = null,
                            onPreviewXray = onPreviewXray,
                            onSave = { saved ->
                                onSaveServer(saved)
                                editingServer = null
                                activeTab = 0
                            },
                        )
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
    onEdit: (() -> Unit)?,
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
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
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
                val hostCount = server.parseHostCandidates().size
                Text(
                    text = if (server.isAutoSelect) {
                        "Auto probes fastest node for active tweak"
                    } else {
                        buildString {
                            append("${server.protocol.badgeLabel} • ${server.serverType}")
                            if (hostCount > 1) append(" • $hostCount Hosts Failover")
                        }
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
                    modifier = Modifier.padding(end = 4.dp),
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
            if (onEdit != null) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("edit_server_${server.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit Custom Server",
                        tint = EmeraldBright,
                    )
                }
            }
            if (onDelete != null) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_server_${server.id}"),
                ) {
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
                    modifier = Modifier.padding(end = 8.dp),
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
    initialStartOnCustomSetup: Boolean = false,
    onSelect: (TweakProfile) -> Unit,
    onSaveTweak: (TweakProfile) -> Unit,
    onDeleteCustom: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isCustomSetupMode by remember(initialStartOnCustomSetup) {
        mutableStateOf(initialStartOnCustomSetup)
    }
    var editingTweak by remember { mutableStateOf<TweakProfile?>(null) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var protocolFilter by remember { mutableStateOf<ProtocolType?>(null) }

    val protocolFilterButtons = remember {
        listOf(
            ProtocolType.OPENVPN to "OVPN",
            ProtocolType.SSH to "SSH",
            ProtocolType.HYSTERIA2 to "UDP",
            ProtocolType.DNSTT to "DNSTT",
            ProtocolType.V2RAY to "V2RAY",
        )
    }

    val filteredTweaks = remember(tweaks, protocolFilter, searchQuery) {
        tweaks.filter { tweak ->
            val matchesProto = protocolFilter == null || protocolFilter in tweak.compatibleProtocols()
            val q = searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                tweak.name.contains(q, ignoreCase = true) ||
                tweak.networkTag.contains(q, ignoreCase = true) ||
                tweak.tweakInfo.contains(q, ignoreCase = true) ||
                tweak.tunnelType.contains(q, ignoreCase = true) ||
                tweak.effectivePayloadType().contains(q, ignoreCase = true)
            matchesProto && matchesQuery
        }
    }

    if (isCustomSetupMode) {
        BackHandler {
            editingTweak = null
            isCustomSetupMode = false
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
                    .imePadding()
                    .padding(horizontal = 16.dp),
            ) {
                if (isCustomSetupMode) {
                    Text(
                        text = "Custom Setup • Payload / Tweaks",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = DarkInkPrimary,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            editingTweak = null
                            isCustomSetupMode = false
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Color(0xFF3A4E41)),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("tweak_back_to_list_button"),
                    ) {
                        Text(
                            text = "Back to List",
                            color = EmeraldBright,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 520.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 20.dp),
                    ) {
                        TweakSetupForm(
                            editingTweak = editingTweak,
                            initialProtocol = editingTweak?.targetProtocol ?: protocolFilter ?: activeProtocol,
                            onSave = { saved ->
                                onSaveTweak(saved)
                                editingTweak = null
                                isCustomSetupMode = false
                            },
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Network Tweaks & Payloads",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Active protocol: ${activeProtocol.badgeLabel}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = {
                                showSearchBar = !showSearchBar
                                if (!showSearchBar) searchQuery = ""
                            },
                            modifier = Modifier.testTag("tweak_search_button"),
                        ) {
                            Icon(
                                imageVector = if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = if (showSearchBar) "Close Search" else "Search Payloads",
                                tint = EmeraldBright,
                            )
                        }
                        Button(
                            onClick = {
                                editingTweak = null
                                isCustomSetupMode = true
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("add_custom_tweak_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Payload")
                        }
                    }

                    if (showSearchBar) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search payload name, info, or type...") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                            },
                            trailingIcon = if (searchQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear Search")
                                    }
                                }
                            } else {
                                null
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tweak_search_input"),
                        )
                    }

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
                            modifier = Modifier.testTag("tweak_filter_proto_all"),
                        )
                        protocolFilterButtons.forEach { (proto, label) ->
                            FilterChip(
                                selected = protocolFilter == proto,
                                onClick = { protocolFilter = if (protocolFilter == proto) null else proto },
                                label = { Text(label) },
                                modifier = Modifier.testTag("tweak_filter_proto_${proto.name.lowercase()}"),
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    if (filteredTweaks.isEmpty()) {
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
                                    text = when {
                                        tweaks.isEmpty() -> "No custom payloads or tweaks added yet"
                                        protocolFilter != null -> {
                                            val label = protocolFilterButtons.firstOrNull { it.first == protocolFilter }?.second
                                                ?: protocolFilter!!.badgeLabel
                                            "No $label payloads match the filter"
                                        }
                                        else -> "No payloads match your search"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Button(
                                    onClick = {
                                        editingTweak = null
                                        isCustomSetupMode = true
                                    },
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Add Custom Payload")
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
                            items(filteredTweaks, key = { it.id }) { tweak ->
                                val isSelected = tweak.id == selectedTweakId
                                val compatible = activeProtocol in tweak.compatibleProtocols()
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
                                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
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
                                                    if (tweak.requiresServerTypeMatch()) {
                                                        append(" • ")
                                                        append(tweak.effectivePayloadType())
                                                    }
                                                    append(" • ")
                                                    append(tweak.tunnelType.ifBlank { tweak.setupMode.displayName })
                                                    if (tweak.udpUpMbps != null && tweak.udpDownMbps != null) {
                                                        append(" • ${tweak.udpUpMbps}/${tweak.udpDownMbps} Mbps")
                                                    } else if (tweak.isV2rayTweak() && tweak.v2rayTlsEnabled) {
                                                        append(" • TLS")
                                                    } else if (tweak.isSslMode() && tweak.tlsVersion.isNotBlank()) {
                                                        append(" • ${tweak.tlsVersion}")
                                                    }
                                                    if (!compatible && !tweak.isV2rayTweak()) append(" (Switches best node)")
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (tweak.isCustom) {
                                            IconButton(
                                                onClick = {
                                                    editingTweak = tweak
                                                    isCustomSetupMode = true
                                                },
                                                modifier = Modifier.testTag("edit_tweak_${tweak.id}"),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Edit,
                                                    contentDescription = "Edit Custom Tweak",
                                                    tint = EmeraldBright,
                                                )
                                            }
                                            IconButton(
                                                onClick = { onDeleteCustom(tweak.id) },
                                                modifier = Modifier.testTag("delete_tweak_${tweak.id}"),
                                            ) {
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
                                                modifier = Modifier.padding(end = 8.dp),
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
    @Suppress("UNUSED_VARIABLE")
    val unusedCaps = nativeCaps
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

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
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    if (logs.isNotEmpty()) {
                                        val exportText = formatLogsForClipboard(logs)
                                        clipboard.setText(AnnotatedString(exportText))
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Copied ${logs.size} log lines to clipboard")
                                        }
                                    }
                                },
                                enabled = logs.isNotEmpty(),
                                modifier = Modifier.testTag("copy_logs_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy Logs",
                                )
                            }
                            TextButton(
                                onClick = onClearLogs,
                                modifier = Modifier.testTag("clear_logs_button"),
                            ) {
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

internal fun formatLogsForClipboard(logs: List<VpnLogEntry>): String =
    logs.joinToString(separator = "\n") { log -> "[${log.timestamp}] ${log.message}" }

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
