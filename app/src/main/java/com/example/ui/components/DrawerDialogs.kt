package com.example.ui.components

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.ServerProfile
import com.example.data.repository.AppPreferences
import com.example.data.repository.V2rayRoutingMode
import com.example.ui.IpHunterSnapshot
import com.example.ui.theme.DarkInkPrimary
import com.example.ui.theme.DarkInkSecondary
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.StatusConnectedGreen
import com.example.ui.theme.StatusDisconnectedRed
import com.example.vpn.NativeCapabilities
import com.example.vpn.ReachabilityResult
import com.example.vpn.TetheringState

@Composable
fun UpdateNotesDialog(
    configVersion: String,
    nativeCaps: NativeCapabilities,
    isUpdating: Boolean = false,
    statusMessage: String = "",
    remoteNotes: String = "",
    onSyncConfigs: () -> Unit,
    onDismiss: () -> Unit,
) {
    MyApplicationTheme(darkTheme = true) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = DarkDialogSurface,
            titleContentColor = DarkInkPrimary,
            textContentColor = DarkInkSecondary,
            tonalElevation = 0.dp,
            title = { Text("Server Update • Build 1.4") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Config Version $configVersion",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (statusMessage.isNotBlank()) {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = EmeraldBright,
                        )
                    }
                    if (remoteNotes.isNotBlank()) {
                        Text(
                            text = remoteNotes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = DarkInkPrimary,
                        )
                    }
                    Text("• Checks GitHub automatically for newer Server & Payload versions.")
                    Text("• Multi-protocol support: OpenVPN, SSH, DNSTT SlowDNS, UDP Hysteria, and V2Ray.")
                    Text("• Preserves your custom servers and payloads during updates.")
                }
            },
            confirmButton = {
                Button(
                    onClick = onSyncConfigs,
                    enabled = !isUpdating,
                ) {
                    if (isUpdating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = DarkInkPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Checking...")
                    } else {
                        Text("Update Servers")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Close") }
            },
        )
    }
}

@Composable
fun ServerStatusDialog(
    servers: List<ServerProfile>,
    latencies: Map<String, Long?>,
    isProbing: Boolean,
    reachability: ReachabilityResult?,
    isCheckingReachability: Boolean,
    onProbeAll: () -> Unit,
    onCheckReachability: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    LaunchedEffect(Unit) {
        onProbeAll()
        onCheckReachability()
    }

    MyApplicationTheme(darkTheme = true) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                color = DarkDialogSurface,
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
                        text = "Server Status",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        onProbeAll()
                        onCheckReachability()
                    }) {
                        if (isProbing || isCheckingReachability) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Server Status")
                        }
                    }
                }
                HorizontalDivider()

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.NetworkCheck, contentDescription = null, tint = EmeraldPrimary)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Live Web & Telegram Connectivity", style = MaterialTheme.typography.titleMedium)
                                }
                                if (reachability != null) {
                                    ReachabilityRow("Websites (HTTPS)", reachability.webOk, reachability.webDetail)
                                    ReachabilityRow("Telegram (MTProto DC2)", reachability.telegramOk, reachability.telegramDetail)
                                } else {
                                    Text(
                                        text = if (isCheckingReachability) "Testing Web & Telegram..." else "Tap refresh to verify connectivity",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    items(servers.filter { !it.isAutoSelect }, key = { it.id }) { srv ->
                        val ping = latencies[srv.id]
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (ping != null) StatusConnectedGreen else StatusDisconnectedRed),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = srv.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val hostCount = srv.parseHostCandidates().size
                                    Text(
                                        text = buildString {
                                            append("${srv.protocol.badgeLabel} • ${srv.serverType}")
                                            if (srv.countryCode.isNotBlank() && srv.countryCode != "UN") {
                                                append(" • ${srv.countryCode}")
                                            }
                                            if (hostCount > 1) append(" • $hostCount Hosts")
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = ping?.let { "${it}ms" } ?: "Unreachable",
                                    fontFamily = JetBrainsMono,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (ping != null) StatusConnectedGreen else StatusDisconnectedRed,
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
private fun ReachabilityRow(label: String, ok: Boolean, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = if (ok) StatusConnectedGreen else StatusDisconnectedRed,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            text = detail,
            fontFamily = JetBrainsMono,
            fontSize = 11.sp,
            color = if (ok) StatusConnectedGreen else StatusDisconnectedRed,
        )
    }
}

@Composable
fun V2raySettingsDialog(
    preferences: AppPreferences,
    onSave: (
        localPort: Int,
        muxEnabled: Boolean,
        muxConcurrency: Int,
        sniffingEnabled: Boolean,
        allowInsecure: Boolean,
        routingMode: V2rayRoutingMode,
        domainStrategy: String,
    ) -> Unit,
    onOpenImportServer: () -> Unit,
    onOpenDnsSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    var localPortText by remember(preferences) { mutableStateOf(preferences.v2rayLocalSocksPort.toString()) }
    var muxEnabled by remember(preferences) { mutableStateOf(preferences.v2rayMuxEnabled) }
    var muxConcurrencyText by remember(preferences) { mutableStateOf(preferences.v2rayMuxConcurrency.toString()) }
    var sniffingEnabled by remember(preferences) { mutableStateOf(preferences.v2raySniffingEnabled) }
    var allowInsecure by remember(preferences) { mutableStateOf(preferences.v2rayAllowInsecure) }
    var routingMode by remember(preferences) { mutableStateOf(preferences.v2rayRoutingMode) }
    var domainStrategy by remember(preferences) { mutableStateOf(preferences.v2rayDomainStrategy) }

    MyApplicationTheme(darkTheme = true) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                color = DarkDialogSurface,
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
                        text = "V2ray Settings",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        modifier = Modifier.testTag("save_v2ray_settings_button"),
                        onClick = {
                            onSave(
                                localPortText.toIntOrNull() ?: 10808,
                                muxEnabled,
                                muxConcurrencyText.toIntOrNull() ?: 8,
                                sniffingEnabled,
                                allowInsecure,
                                routingMode,
                                domainStrategy,
                            )
                            onDismiss()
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
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    OutlinedTextField(
                        value = localPortText,
                        onValueChange = { localPortText = it },
                        label = { Text("Local SOCKS5 Inbound Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Traffic Sniffing", style = MaterialTheme.typography.titleMedium)
                            Text("Sniff HTTP, TLS, and QUIC for domain routing", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = sniffingEnabled, onCheckedChange = { sniffingEnabled = it })
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Mux.Cool", style = MaterialTheme.typography.titleMedium)
                            Text("Multiplex TCP streams over single connection", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = muxEnabled, onCheckedChange = { muxEnabled = it })
                    }

                    if (muxEnabled) {
                        OutlinedTextField(
                            value = muxConcurrencyText,
                            onValueChange = { muxConcurrencyText = it },
                            label = { Text("Mux Concurrency (1–128)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Allow Insecure TLS", style = MaterialTheme.typography.titleMedium)
                            Text("Accept self-signed certificates on custom nodes", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = allowInsecure, onCheckedChange = { allowInsecure = it })
                    }

                    Text("Routing Mode", style = MaterialTheme.typography.titleMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        V2rayRoutingMode.entries.forEach { mode ->
                            FilterChip(
                                selected = routingMode == mode,
                                onClick = { routingMode = mode },
                                label = { Text(mode.displayName) },
                            )
                        }
                    }

                    Text("Domain Strategy", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("IPIfNonMatch", "AsIs", "IPOnDemand").forEach { strategy ->
                            FilterChip(
                                selected = domainStrategy == strategy,
                                onClick = { domainStrategy = strategy },
                                label = { Text(strategy) },
                            )
                        }
                    }

                    HorizontalDivider()
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onOpenImportServer()
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Import URI")
                        }
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onOpenDnsSettings()
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("DNS & Split")
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
fun IpHunterDialog(
    snapshot: IpHunterSnapshot,
    onScan: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    var targetPrefixes by remember { mutableStateOf("10., 100.64., 10.245.") }

    LaunchedEffect(Unit) {
        onScan(targetPrefixes)
    }

    MyApplicationTheme(darkTheme = true) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                color = DarkDialogSurface,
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
                        text = "IP Hunter",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = targetPrefixes,
                        onValueChange = { targetPrefixes = it },
                        label = { Text("Target IP Prefixes (comma separated)") },
                        placeholder = { Text("10., 100.64., 192.168.") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onScan(targetPrefixes) },
                            enabled = !snapshot.isScanning,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Radar, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (snapshot.isScanning) "Scanning..." else "Hunt IP")
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Airplane / Data")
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
                                text = snapshot.matchedResult?.let { "SUCCESS MATCH: $it" }
                                    ?: "No target prefix matched yet",
                                fontWeight = FontWeight.Bold,
                                color = if (snapshot.matchedResult != null) StatusConnectedGreen else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Public IP: ${snapshot.publicIp.ifBlank { "Checking..." }}",
                                fontFamily = JetBrainsMono,
                                fontSize = 12.sp,
                            )
                            snapshot.interfaces.forEach { iface ->
                                Text(
                                    text = "${iface.interfaceName}: ${iface.ipAddress}",
                                    fontFamily = JetBrainsMono,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Text("Hunt Log", style = MaterialTheme.typography.titleMedium)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF0E1712),
                    ) {
                        LazyColumn(
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(snapshot.history) { line ->
                                Text(
                                    text = line,
                                    fontFamily = JetBrainsMono,
                                    fontSize = 11.sp,
                                    color = if (line.contains("MATCHED")) Color(0xFF6EF397) else Color(0xFFD5E6DA),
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
fun TetheringDialog(
    state: TetheringState,
    onToggle: (Boolean, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var portText by remember(state.httpProxyPort) { mutableStateOf(state.httpProxyPort.toString()) }

    MyApplicationTheme(darkTheme = true) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = DarkDialogSurface,
            titleContentColor = DarkInkPrimary,
            textContentColor = DarkInkSecondary,
            tonalElevation = 0.dp,
            icon = { Icon(Icons.Rounded.WifiTethering, contentDescription = null, tint = EmeraldPrimary) },
        title = { Text("VPN Tethering (Hotspot Share)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Share your active VPN connection with other devices on your Wi-Fi Hotspot using an HTTP/HTTPS proxy.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it },
                    label = { Text("Proxy Port") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    enabled = !state.isRunning,
                )
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Proxy Host: ${state.lanIp}", fontFamily = JetBrainsMono, fontSize = 12.sp)
                        Text("HTTP Proxy Port: ${state.httpProxyPort}", fontFamily = JetBrainsMono, fontSize = 12.sp)
                        Text("Clients: ${state.activeClients} • Relayed: ${state.relayedBytes / 1024} KB", fontFamily = JetBrainsMono, fontSize = 11.sp)
                    }
                }
                if (state.error != null) {
                    Text(state.error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val port = portText.toIntOrNull() ?: 8088
                    onToggle(!state.isRunning, port)
                },
            ) {
                Text(if (state.isRunning) "Stop Tethering" else "Start Proxy")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        )
    }
}

@Composable
fun HwidDialog(
    hwid: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    MyApplicationTheme(darkTheme = true) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = DarkDialogSurface,
            titleContentColor = DarkInkPrimary,
            textContentColor = DarkInkSecondary,
            tonalElevation = 0.dp,
            icon = { Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = EmeraldPrimary) },
        title = { Text("Device HWID") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Use this unique device identifier to authorize private/VIP server accounts:")
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = hwid,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(hwid))
                    onDismiss()
                },
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy HWID")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, hwid)
                    }
                    context.startActivity(Intent.createChooser(share, "Share HWID"))
                },
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Share")
            }
        },
        )
    }
}

@Composable
fun ClearAppDataDialog(
    onConfirmClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    MyApplicationTheme(darkTheme = true) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = DarkDialogSurface,
            titleContentColor = DarkInkPrimary,
            textContentColor = DarkInkSecondary,
            tonalElevation = 0.dp,
            icon = { Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = StatusDisconnectedRed) },
            title = { Text("Clear App Data?") },
            text = {
                Text("This will stop any active VPN session, clear custom servers, tweaks, logs, and reset AT NET VPN to default settings.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusDisconnectedRed),
                    onClick = {
                        onConfirmClear()
                        onDismiss()
                    },
                ) {
                    Text("Clear & Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            },
        )
    }
}
