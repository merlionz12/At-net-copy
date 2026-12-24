package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.ProtocolType
import com.example.ui.VpnDashboardUiState
import com.example.ui.VpnViewModel
import com.example.ui.components.AtNetEmblem
import com.example.ui.components.ClearAppDataDialog
import com.example.ui.components.CustomServerEditorDialog
import com.example.ui.components.CustomTweakEditorDialog
import com.example.ui.components.DarkDialogSurface
import com.example.ui.components.HwidDialog
import com.example.ui.components.IpHunterDialog
import com.example.ui.components.LogsAndDiagnosticsDialog
import com.example.ui.components.ServerSelectorSheet
import com.example.ui.components.ServerStatusDialog
import com.example.ui.components.SettingsAndSplitTunnelDialog
import com.example.ui.components.TetheringDialog
import com.example.ui.components.Traffic3DGraphBackdrop
import com.example.ui.components.TweakSelectorSheet
import com.example.ui.components.UpdateNotesDialog
import com.example.ui.components.V2raySettingsDialog
import com.example.ui.components.WorldMapBackdrop
import com.example.ui.theme.DarkInkPrimary
import com.example.ui.theme.DarkInkSecondary
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.EmeraldSoftContainer
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.StatusConnectedGreen
import com.example.ui.theme.StatusConnectingAmber
import com.example.ui.theme.StatusDisconnectedRed
import com.example.vpn.ConnectionStatus
import com.example.vpn.VpnLogEntry
import com.example.vpn.VpnTelemetryState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun AtNetVpnDashboard(
    uiState: VpnDashboardUiState,
    telemetry: VpnTelemetryState,
    logs: List<VpnLogEntry>,
    viewModel: VpnViewModel,
    connectCancelledTick: Int = 0,
    onRequestConnect: () -> Unit,
    onRequestDisconnect: () -> Unit,
    onExitApp: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val logsSnackbarHostState = remember { SnackbarHostState() }

    val tetheringState by viewModel.tetheringState.collectAsStateWithLifecycle()
    val connectionNotice by viewModel.connectionNotice.collectAsStateWithLifecycle()

    var showServerSheet by remember { mutableStateOf(false) }
    var serverSheetStartOnAdd by remember { mutableStateOf(false) }
    var serverSheetInitialFilter by remember { mutableStateOf<ProtocolType?>(null) }
    var showTweakSheet by remember { mutableStateOf(false) }
    var tweakSheetStartOnCustom by remember { mutableStateOf(false) }
    var showCustomServerEditor by remember { mutableStateOf(false) }
    var customServerInitialProtocol by remember { mutableStateOf(ProtocolType.OPENVPN) }
    var showCustomTweakEditor by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showTelegramDialog by remember { mutableStateOf(false) }
    var showUpdateNotesDialog by remember { mutableStateOf(false) }
    var showServerStatusDialog by remember { mutableStateOf(false) }
    var showV2raySettingsDialog by remember { mutableStateOf(false) }
    var showIpHunterDialog by remember { mutableStateOf(false) }
    var showTetheringDialog by remember { mutableStateOf(false) }
    var showHwidDialog by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var showAddingTimeDialog by remember { mutableStateOf(false) }
    var showPublicIpInsteadOfTunnel by remember { mutableStateOf(false) }
    var hideLogoOnConnect by remember { mutableStateOf(false) }
    var downHistory by remember { mutableStateOf(List(14) { 0L }) }
    var upHistory by remember { mutableStateOf(List(14) { 0L }) }

    LaunchedEffect(connectCancelledTick) {
        if (connectCancelledTick > 0) {
            hideLogoOnConnect = false
        }
    }

    val areSelectorsLocked = hideLogoOnConnect ||
        telemetry.status == ConnectionStatus.CONNECTING ||
        telemetry.status == ConnectionStatus.RECONNECTING ||
        telemetry.status == ConnectionStatus.CONNECTED ||
        telemetry.status == ConnectionStatus.DISCONNECTING

    LaunchedEffect(areSelectorsLocked) {
        if (areSelectorsLocked) {
            showServerSheet = false
            showTweakSheet = false
        }
    }

    LaunchedEffect(telemetry.status) {
        when (telemetry.status) {
            ConnectionStatus.DISCONNECTED, ConnectionStatus.ERROR -> {
                hideLogoOnConnect = false
                downHistory = List(14) { 0L }
                upHistory = List(14) { 0L }
            }
            ConnectionStatus.CONNECTING,
            ConnectionStatus.RECONNECTING,
            ConnectionStatus.CONNECTED,
            ConnectionStatus.DISCONNECTING,
            -> {
                hideLogoOnConnect = true
            }
        }
    }

    LaunchedEffect(telemetry.durationSeconds, telemetry.downSpeedBps, telemetry.upSpeedBps, telemetry.status) {
        if (telemetry.status == ConnectionStatus.CONNECTED) {
            downHistory = (downHistory.drop(1) + telemetry.downSpeedBps)
            upHistory = (upHistory.drop(1) + telemetry.upSpeedBps)
        }
    }

    LaunchedEffect(uiState.bannerMessage) {
        val msg = uiState.bannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissBanner()
    }

    LaunchedEffect(connectionNotice) {
        val notice = connectionNotice ?: return@LaunchedEffect
        viewModel.consumeConnectionNotice(notice.id)
        if (notice.protocol == ProtocolType.V2RAY) {
            val delaySuffix = "${notice.latencyMs ?: 0L}ms"
            val msg = "V2RAY Connected Success!! $delaySuffix"
            if (showLogsDialog) {
                logsSnackbarHostState.showSnackbar(msg)
            } else {
                snackbarHostState.showSnackbar(msg)
            }
        } else {
            Toast.makeText(context, "Connected Successfully \uD83D\uDE0D!!", Toast.LENGTH_SHORT).show()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                windowInsets = WindowInsets(0, 0, 0, 0),
                modifier = Modifier.width(304.dp),
            ) {
                val headerShape = RoundedCornerShape(bottomStart = 42.dp, bottomEnd = 42.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(headerShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xFFE4F6E7), Color(0xFFB3E5BC)),
                            ),
                        )
                        .border(1.5.dp, Color(0xFF1CA82C), headerShape)
                        .statusBarsPadding()
                        .padding(top = 12.dp, bottom = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WorldMapBackdrop(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(106.dp),
                    )
                    AtNetEmblem(
                        size = 86.dp,
                        isConnected = telemetry.status == ConnectionStatus.CONNECTED,
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(vertical = 10.dp),
                ) {
                    AtNetDrawerRow(
                        icon = Icons.Rounded.Description,
                        label = "Update Notes",
                        testTag = "drawer_update_notes",
                        onClick = {
                            scope.launch { drawerState.close() }
                            viewModel.inspectNativeLibs()
                            showUpdateNotesDialog = true
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.AutoMirrored.Rounded.Send,
                        label = "Join Telegram",
                        testTag = "drawer_join_telegram",
                        onClick = {
                            scope.launch { drawerState.close() }
                            showTelegramDialog = true
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.Rounded.AccountTree,
                        label = "Server Status",
                        testTag = "drawer_server_status",
                        onClick = {
                            scope.launch { drawerState.close() }
                            showServerStatusDialog = true
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.Rounded.Tune,
                        label = "V2ray Settings",
                        testTag = "drawer_v2ray_settings",
                        onClick = {
                            scope.launch { drawerState.close() }
                            showV2raySettingsDialog = true
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.Rounded.Check,
                        label = "Ip Hunter",
                        testTag = "drawer_ip_hunter",
                        onClick = {
                            scope.launch { drawerState.close() }
                            showIpHunterDialog = true
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.Rounded.Wifi,
                        label = "Tethering",
                        testTag = "drawer_tethering",
                        onClick = {
                            scope.launch { drawerState.close() }
                            showTetheringDialog = true
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.Rounded.AddLocationAlt,
                        label = "Add Own Server",
                        testTag = "drawer_add_own_server",
                        onClick = {
                            scope.launch { drawerState.close() }
                            if (!uiState.isV2rayMode) {
                                serverSheetInitialFilter = uiState.compatibleProtocols.singleOrNull()
                                serverSheetStartOnAdd = true
                                showServerSheet = true
                            } else {
                                customServerInitialProtocol = uiState.compatibleProtocols.singleOrNull() ?: ProtocolType.OPENVPN
                                showCustomServerEditor = true
                            }
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.Rounded.CloudUpload,
                        label = "Add Own Tweaks",
                        testTag = "drawer_add_own_tweaks",
                        onClick = {
                            scope.launch { drawerState.close() }
                            tweakSheetStartOnCustom = true
                            showTweakSheet = true
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.Rounded.Settings,
                        label = "Optimize Battery",
                        testTag = "drawer_optimize_battery",
                        onClick = {
                            scope.launch { drawerState.close() }
                            val opened = runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                                )
                            }.isSuccess
                            if (!opened) {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null),
                                        ),
                                    )
                                }
                            }
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.Rounded.QrCode2,
                        label = "HWID",
                        testTag = "drawer_hwid",
                        onClick = {
                            scope.launch { drawerState.close() }
                            showHwidDialog = true
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.Rounded.FileCopy,
                        label = "Clear App Data",
                        testTag = "drawer_clear_app_data",
                        onClick = {
                            scope.launch { drawerState.close() }
                            showClearDataDialog = true
                        },
                    )
                    AtNetDrawerRow(
                        icon = Icons.AutoMirrored.Rounded.ExitToApp,
                        label = "Exit App",
                        testTag = "drawer_exit_app",
                        onClick = {
                            scope.launch { drawerState.close() }
                            onExitApp()
                        },
                    )
                }
            }
        },
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                AtNetBottomBar(
                    isUpdating = uiState.isUpdatingConfig,
                    onUpdateClick = { viewModel.updateConfigs() },
                    onTelegramClick = { showTelegramDialog = true },
                    onExitClick = onExitApp,
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .statusBarsPadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Top App Bar matching AT NET VPN screenshot
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.testTag("menu_drawer_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = "Open Navigation Drawer",
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "AT NET VPN",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                                letterSpacing = 0.5.sp,
                            )
                        }
                        IconButton(
                            onClick = {
                                viewModel.inspectNativeLibs()
                                showLogsDialog = true
                            },
                            modifier = Modifier.testTag("open_logs_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = "Open Tunnel Logs",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    // World Map + 3D Telemetry Graph (active on connect) + Emblem + Build 1.4 Pill
                    val isGraphActive = hideLogoOnConnect ||
                        telemetry.status == ConnectionStatus.CONNECTING ||
                        telemetry.status == ConnectionStatus.RECONNECTING ||
                        telemetry.status == ConnectionStatus.CONNECTED ||
                        telemetry.status == ConnectionStatus.DISCONNECTING
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(156.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WorldMapBackdrop(
                            modifier = Modifier.fillMaxSize(),
                            dotColor = Color(0xFFE0E8E2).copy(alpha = 0.45f),
                        )

                        androidx.compose.animation.AnimatedVisibility(
                            visible = isGraphActive,
                            enter = fadeIn(tween(240)),
                            exit = fadeOut(tween(180)),
                        ) {
                            Traffic3DGraphBackdrop(
                                downSamples = downHistory,
                                upSamples = upHistory,
                                isConnected = telemetry.status == ConnectionStatus.CONNECTED,
                                isConnecting = telemetry.status == ConnectionStatus.CONNECTING ||
                                    telemetry.status == ConnectionStatus.RECONNECTING,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("hero_3d_graph"),
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(top = 4.dp),
                        ) {
                            Text(
                                text = "Build 1.4",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }

                        if (isGraphActive) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 4.dp),
                            ) {
                                Text(
                                    text = "↓ ${formatSpeed(telemetry.downSpeedBps)} • ↑ ${formatSpeed(telemetry.upSpeedBps)}",
                                    fontFamily = JetBrainsMono,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldDeep,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = !isGraphActive,
                            enter = fadeIn(tween(240)) + scaleIn(initialScale = 0.88f, animationSpec = tween(240)),
                            exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.86f, animationSpec = tween(180)),
                        ) {
                            Box(modifier = Modifier.testTag("atnet_logo_emblem")) {
                                AtNetEmblem(
                                    size = 114.dp,
                                    isConnected = telemetry.status == ConnectionStatus.CONNECTED,
                                )
                            }
                        }
                    }

                    // Upload Counter | Protocol Pill | Download Counter
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = "Uploaded Traffic",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = formatBytes(telemetry.bytesUp),
                                fontFamily = JetBrainsMono,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = !uiState.isV2rayMode) {
                                    serverSheetInitialFilter = telemetry.activeProtocol
                                    serverSheetStartOnAdd = false
                                    showServerSheet = true
                                }
                                .testTag("protocol_badge_button"),
                        ) {
                            Text(
                                text = telemetry.activeProtocol.badgeLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = formatBytes(telemetry.bytesDown),
                                fontFamily = JetBrainsMono,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = "Downloaded Traffic",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    // Connection Status Dot + Label
                    val statusColor by animateColorAsState(
                        targetValue = when (telemetry.status) {
                            ConnectionStatus.CONNECTED -> StatusConnectedGreen
                            ConnectionStatus.CONNECTING,
                            ConnectionStatus.RECONNECTING,
                            ConnectionStatus.DISCONNECTING,
                            -> StatusConnectingAmber
                            ConnectionStatus.DISCONNECTED, ConnectionStatus.ERROR -> StatusDisconnectedRed
                        },
                        label = "statusColor",
                    )
                    val statusLabel = telemetry.status.displayLabel

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(statusColor),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = statusLabel,
                            color = statusColor,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("connection_status_text"),
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // Config Version | Tunnel/Public IP | Duration
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        Text(
                            text = "Config Version: ${uiState.preferences.configVersion}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Box(
                            modifier = Modifier
                                .width(1.5.dp)
                                .height(12.dp)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        Text(
                            text = if (showPublicIpInsteadOfTunnel) telemetry.publicIp else telemetry.tunnelIp,
                            fontFamily = JetBrainsMono,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clickable { showPublicIpInsteadOfTunnel = !showPublicIpInsteadOfTunnel }
                                .testTag("ip_display_toggle"),
                        )
                        Box(
                            modifier = Modifier
                                .width(1.5.dp)
                                .height(12.dp)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        Text(
                            text = "Duration: ${formatHms(telemetry.durationSeconds)}",
                            fontFamily = JetBrainsMono,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Spinner 1: Server Selection Card (hidden & disabled when V2RAY tweak is active)
                    if (!uiState.isV2rayMode) {
                        val selectedServer = uiState.selectedServer
                        val requiredProto = uiState.compatibleProtocols.singleOrNull()
                        val hostCount = selectedServer?.parseHostCandidates()?.size ?: 0
                        SelectorCard(
                            testTag = "server_selector_card",
                            title = selectedServer?.name ?: "Select ${requiredProto?.badgeLabel ?: ""} Server".replace("  ", " "),
                            subtitle = when {
                                selectedServer == null && requiredProto != null && uiState.requiredServerType != null ->
                                    "Tap to add ${requiredProto.badgeLabel} (${uiState.requiredServerType}) Server"
                                selectedServer == null && requiredProto != null ->
                                    "Tap to add ${requiredProto.badgeLabel} Server"
                                selectedServer == null -> "Tap to add Custom Server"
                                selectedServer.isAutoSelect -> "Auto probes fastest server"
                                else -> buildString {
                                    append(selectedServer.protocol.badgeLabel)
                                    if (selectedServer.serverType.isNotBlank()) {
                                        append(" • ${selectedServer.serverType}")
                                    }
                                    if (selectedServer.countryCode.isNotBlank() && selectedServer.countryCode != "UN") {
                                        append(" • ${selectedServer.countryCode}")
                                    }
                                    if (hostCount > 1) {
                                        append(" • $hostCount Hosts")
                                    }
                                }
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(EmeraldSoftContainer)
                                        .border(1.dp, EmeraldPrimary.copy(alpha = 0.25f), RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Storage,
                                        contentDescription = null,
                                        tint = EmeraldPrimary,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            },
                            enabled = !areSelectorsLocked,
                            onClick = {
                                if (!areSelectorsLocked) {
                                    serverSheetInitialFilter = null
                                    serverSheetStartOnAdd = false
                                    showServerSheet = true
                                }
                            },
                        )

                        Spacer(Modifier.height(10.dp))
                    }

                    // Spinner 2: Tweak / Payload Selection Card
                    val selectedTweak = uiState.selectedTweak
                    SelectorCard(
                        testTag = "tweak_selector_card",
                        title = selectedTweak?.name ?: "Select Payload / Tweak",
                        subtitle = when {
                            selectedTweak == null -> "Tap to add Custom Tweak"
                            selectedTweak.isV2rayProxyPayloadMode() ->
                                "V2ray • Proxy Payload"
                            selectedTweak.isV2rayTweak() -> buildString {
                                append("V2ray • ")
                                append(if (selectedTweak.v2rayUseUri) "URI" else selectedTweak.v2rayNetwork)
                                if (selectedTweak.v2rayTlsEnabled) append(" • TLS")
                            }
                            selectedTweak.isSslMode() && selectedTweak.tlsVersion.isNotBlank() ->
                                buildString {
                                    append(selectedTweak.networkTag)
                                    if (selectedTweak.requiresServerTypeMatch()) {
                                        append(" • ${selectedTweak.effectivePayloadType()}")
                                    }
                                    append(" • ${selectedTweak.setupMode.displayName} • ${selectedTweak.tlsVersion}")
                                }
                            else -> buildString {
                                append(selectedTweak.networkTag)
                                if (selectedTweak.requiresServerTypeMatch()) {
                                    append(" • ${selectedTweak.effectivePayloadType()}")
                                }
                                append(" • ${selectedTweak.setupMode.displayName}")
                            }
                        },
                        leadingIcon = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFFE7F3FA)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Language,
                                        contentDescription = null,
                                        tint = Color(0xFF1F9CE6),
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(EmeraldPrimary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "AT",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                    )
                                }
                            }
                        },
                        enabled = !areSelectorsLocked,
                        onClick = {
                            if (!areSelectorsLocked) {
                                tweakSheetStartOnCustom = false
                                showTweakSheet = true
                            }
                        },
                    )

                    Spacer(Modifier.height(10.dp))

                    // Remaining Time +2 HRS Card
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = null,
                                tint = EmeraldPrimary,
                                modifier = Modifier.size(34.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Remaining Time",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val displayedRemainingMillis =
                                    telemetry.remainingTimeMillis ?: uiState.preferences.remainingMillis
                                Text(
                                    text = formatDdHhMmSs(displayedRemainingMillis),
                                    fontFamily = JetBrainsMono,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("remaining_time_text"),
                                )
                            }
                            OutlinedButton(
                                onClick = { showAddingTimeDialog = true },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.5.dp, EmeraldPrimary),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("extend_time_button"),
                            ) {
                                Text(
                                    text = "WATCH AD: +2 HRS",
                                    color = EmeraldDeep,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    // Big Circular Power Start / Stop Button
                    PowerStartStopButton(
                        status = telemetry.status,
                        onClick = {
                            if (telemetry.status == ConnectionStatus.DISCONNECTED ||
                                telemetry.status == ConnectionStatus.ERROR
                            ) {
                                when {
                                    !uiState.isV2rayMode && uiState.selectedServer == null -> {
                                        val requiredProto = uiState.compatibleProtocols.singleOrNull()
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                if (requiredProto != null) {
                                                    "Add a ${requiredProto.badgeLabel} Server first"
                                                } else {
                                                    "Add a Custom Server first"
                                                },
                                            )
                                        }
                                        serverSheetInitialFilter = requiredProto
                                        serverSheetStartOnAdd = true
                                        showServerSheet = true
                                    }
                                    uiState.isV2rayMode && uiState.selectedTweak == null -> {
                                        tweakSheetStartOnCustom = true
                                        showTweakSheet = true
                                    }
                                    else -> {
                                        hideLogoOnConnect = true
                                        viewModel.showTimerNotificationOnConnect()
                                        onRequestConnect()
                                    }
                                }
                            } else {
                                hideLogoOnConnect = false
                                onRequestDisconnect()
                            }
                        },
                    )

                    Spacer(Modifier.height(12.dp))

                    // Subtle Live Public IP & Latency Pill
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { viewModel.refreshPublicIp() }
                            .testTag("public_ip_chip"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Dns,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            val pingText = telemetry.latencyMs?.let { " • ${it}ms" }.orEmpty()
                            Text(
                                text = "Public IP: ${telemetry.publicIp}$pingText",
                                fontFamily = JetBrainsMono,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    if (showServerSheet && !uiState.isV2rayMode && !areSelectorsLocked) {
        ServerSelectorSheet(
            servers = uiState.servers,
            selectedServerId = uiState.preferences.selectedServerId,
            latencies = uiState.serverLatenciesMs,
            isProbing = uiState.isProbingLatencies,
            initialProtocolFilter = serverSheetInitialFilter,
            allowedProtocols = uiState.compatibleProtocols,
            requiredServerType = uiState.requiredServerType,
            initialStartOnAddTab = serverSheetStartOnAdd,
            onSelect = { srv ->
                viewModel.selectServer(srv)
                showServerSheet = false
                serverSheetStartOnAdd = false
            },
            onSaveServer = { srv ->
                viewModel.saveCustomServer(srv)
                serverSheetStartOnAdd = false
            },
            onPreviewXray = { uri -> viewModel.previewXrayJson(uri) },
            onDeleteCustom = { id -> viewModel.deleteCustomServer(id) },
            onProbeAll = { viewModel.probeAllServerLatencies() },
            onDismiss = {
                showServerSheet = false
                serverSheetStartOnAdd = false
            },
        )
    }

    if (showTweakSheet && !areSelectorsLocked) {
        TweakSelectorSheet(
            tweaks = uiState.tweaks,
            selectedTweakId = uiState.preferences.selectedTweakId,
            activeProtocol = telemetry.activeProtocol,
            initialStartOnCustomSetup = tweakSheetStartOnCustom,
            onSelect = { twk ->
                viewModel.selectTweak(twk)
                showTweakSheet = false
                tweakSheetStartOnCustom = false
            },
            onSaveTweak = { twk ->
                viewModel.saveCustomTweak(twk)
                tweakSheetStartOnCustom = false
            },
            onDeleteCustom = { id -> viewModel.deleteCustomTweak(id) },
            onDismiss = {
                showTweakSheet = false
                tweakSheetStartOnCustom = false
            },
        )
    }

    if (showCustomServerEditor) {
        CustomServerEditorDialog(
            initialProtocol = customServerInitialProtocol,
            onPreviewXray = { uri -> viewModel.previewXrayJson(uri) },
            onSave = { srv ->
                viewModel.saveCustomServer(srv)
                showCustomServerEditor = false
            },
            onDismiss = { showCustomServerEditor = false },
        )
    }

    if (showCustomTweakEditor) {
        CustomTweakEditorDialog(
            onSave = { twk ->
                viewModel.saveCustomTweak(twk)
                showCustomTweakEditor = false
            },
            onDismiss = { showCustomTweakEditor = false },
        )
    }

    if (showLogsDialog) {
        LogsAndDiagnosticsDialog(
            logs = logs,
            nativeCaps = telemetry.nativeCapabilities,
            publicIp = telemetry.publicIp,
            publicLocation = telemetry.publicLocation,
            onRefreshIp = { viewModel.refreshPublicIp() },
            onClearLogs = { viewModel.clearLogs() },
            onDismiss = { showLogsDialog = false },
            snackbarHostState = logsSnackbarHostState,
        )
    }

    if (showSettingsDialog) {
        SettingsAndSplitTunnelDialog(
            preferences = uiState.preferences,
            installedApps = uiState.installedApps,
            onSaveDns = { p, s, udp, wake -> viewModel.updateDnsAndFlags(p, s, udp, wake) },
            onToggleSplitApp = { pkg -> viewModel.toggleSplitTunnelApp(pkg) },
            onDismiss = { showSettingsDialog = false },
        )
    }

    if (showUpdateNotesDialog) {
        UpdateNotesDialog(
            configVersion = uiState.preferences.configVersion,
            nativeCaps = telemetry.nativeCapabilities,
            isUpdating = uiState.isUpdatingConfig,
            statusMessage = uiState.updateStatusMessage,
            remoteNotes = uiState.remoteUpdateNotes,
            onSyncConfigs = { viewModel.updateConfigs() },
            onDismiss = { showUpdateNotesDialog = false },
        )
    }

    if (showServerStatusDialog) {
        ServerStatusDialog(
            servers = uiState.servers,
            latencies = uiState.serverLatenciesMs,
            isProbing = uiState.isProbingLatencies,
            reachability = uiState.reachability,
            isCheckingReachability = uiState.isCheckingReachability,
            onProbeAll = { viewModel.probeAllServerLatencies() },
            onCheckReachability = { viewModel.checkWebAndTelegram() },
            onDismiss = { showServerStatusDialog = false },
        )
    }

    if (showV2raySettingsDialog) {
        V2raySettingsDialog(
            preferences = uiState.preferences,
            onSave = { port, mux, conc, sniff, insecure, routing, strategy ->
                viewModel.updateV2raySettings(
                    localPort = port,
                    muxEnabled = mux,
                    muxConcurrency = conc,
                    sniffingEnabled = sniff,
                    allowInsecure = insecure,
                    routingMode = routing,
                    domainStrategy = strategy,
                )
            },
            onOpenImportServer = { showCustomServerEditor = true },
            onOpenDnsSettings = {
                viewModel.loadInstalledApps()
                showSettingsDialog = true
            },
            onDismiss = { showV2raySettingsDialog = false },
        )
    }

    if (showIpHunterDialog) {
        IpHunterDialog(
            snapshot = uiState.ipHunter,
            onScan = { prefixes -> viewModel.scanIpHunter(prefixes) },
            onDismiss = { showIpHunterDialog = false },
        )
    }

    if (showTetheringDialog) {
        TetheringDialog(
            state = tetheringState,
            onToggle = { enable, port -> viewModel.toggleTethering(enable, port) },
            onDismiss = { showTetheringDialog = false },
        )
    }

    if (showHwidDialog) {
        HwidDialog(
            hwid = viewModel.getDeviceHwid(),
            onDismiss = { showHwidDialog = false },
        )
    }

    if (showClearDataDialog) {
        ClearAppDataDialog(
            onConfirmClear = { viewModel.clearAllAppData() },
            onDismiss = { showClearDataDialog = false },
        )
    }

    if (showAddingTimeDialog) {
        var isWatchingAd by remember { mutableStateOf(false) }
        var secondsLeft by remember { mutableStateOf(3) }

        LaunchedEffect(isWatchingAd) {
            if (isWatchingAd) {
                for (sec in 3 downTo 1) {
                    secondsLeft = sec
                    delay(1000L)
                }
                viewModel.extendSessionTwoHours()
                isWatchingAd = false
                showAddingTimeDialog = false
            }
        }

        MyApplicationTheme(darkTheme = true) {
            AlertDialog(
                onDismissRequest = {
                    if (!isWatchingAd) {
                        showAddingTimeDialog = false
                    }
                },
                containerColor = DarkDialogSurface,
                titleContentColor = DarkInkPrimary,
                textContentColor = DarkInkSecondary,
                tonalElevation = 0.dp,
                title = { Text("Adding Time") },
                text = {
                    if (!isWatchingAd) {
                        Text(
                            "Watch advertisement to receive:\n\n• 2 additional hours.\n\nYou must watch the advertisement to completion to receive the reward.",
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Advertisement in progress... ${secondsLeft}s remaining before reward is granted.")
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                },
                confirmButton = {
                    if (!isWatchingAd) {
                        TextButton(
                            onClick = { isWatchingAd = true },
                            modifier = Modifier.testTag("watch_ad_confirm_button"),
                        ) {
                            Text("Watch")
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            isWatchingAd = false
                            showAddingTimeDialog = false
                        },
                        modifier = Modifier.testTag("watch_ad_cancel_button"),
                    ) {
                        Text("Cancel")
                    }
                },
            )
        }
    }

    if (showTelegramDialog) {
        MyApplicationTheme(darkTheme = true) {
            AlertDialog(
                onDismissRequest = { showTelegramDialog = false },
                containerColor = DarkDialogSurface,
                titleContentColor = DarkInkPrimary,
                textContentColor = DarkInkSecondary,
                tonalElevation = 0.dp,
                title = { Text("AT NET VPN Community") },
                text = {
                    Text(
                        "Join our Telegram channel for updated server nodes, DNSTT keys, Hysteria 2 configs, and network payload tweaks.",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showTelegramDialog = false
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/telegram")),
                                )
                            }
                        },
                    ) {
                        Text("Open Telegram")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showTelegramDialog = false }) {
                        Text("Close")
                    }
                },
            )
        }
    }
}

@Composable
private fun AtNetDrawerRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = EmeraldPrimary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(22.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SelectorCard(
    testTag: String,
    title: String,
    subtitle: String,
    leadingIcon: @Composable () -> Unit,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.6f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = if (enabled) 3.dp else 1.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leadingIcon()
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (enabled) Icons.Rounded.ExpandMore else Icons.Rounded.Lock,
                contentDescription = if (enabled) "Expand Selector" else "Locked while connected",
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(if (enabled) 28.dp else 20.dp),
            )
        }
    }
}

@Composable
private fun PowerStartStopButton(
    status: ConnectionStatus,
    onClick: () -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "powerRing")
    val sweepRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweep",
    )

    val isConnected = status == ConnectionStatus.CONNECTED
    val isConnecting = status == ConnectionStatus.CONNECTING ||
        status == ConnectionStatus.RECONNECTING ||
        status == ConnectionStatus.DISCONNECTING
    val iconColor = when {
        isConnected -> StatusConnectedGreen
        isConnecting -> StatusConnectingAmber
        else -> StatusDisconnectedRed
    }
    val label = when {
        isConnected -> "Stop"
        isConnecting -> "Wait"
        else -> "Start"
    }

    Box(
        modifier = Modifier
            .size(164.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("vpn_power_button"),
        contentAlignment = Alignment.Center,
    ) {
        // Outer glowing halo
        Box(
            modifier = Modifier
                .size(162.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            EmeraldPrimary.copy(alpha = if (isConnected) 0.28f else 0.16f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        // Emerald ring
        Canvas(modifier = Modifier.size(138.dp)) {
            drawCircle(
                color = EmeraldPrimary.copy(alpha = 0.25f),
                style = Stroke(width = 10.dp.toPx()),
            )
            if (isConnecting) {
                drawArc(
                    color = StatusConnectingAmber,
                    startAngle = sweepRotation,
                    sweepAngle = 110f,
                    useCenter = false,
                    style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round),
                )
            } else {
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = if (isConnected) {
                            listOf(EmeraldBright, EmeraldPrimary)
                        } else {
                            listOf(EmeraldPrimary, EmeraldBright)
                        },
                    ),
                    style = Stroke(width = 10.dp.toPx()),
                )
            }
        }

        // Inner circular touch disc
        Surface(
            modifier = Modifier
                .size(116.dp)
                .shadow(8.dp, CircleShape),
            shape = CircleShape,
            color = if (isConnected) EmeraldSoftContainer else Color.White,
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = "$label VPN",
                    tint = iconColor,
                    modifier = Modifier.size(36.dp),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF152019),
                )
            }
        }
    }
}

@Composable
private fun AtNetBottomBar(
    isUpdating: Boolean,
    onUpdateClick: () -> Unit,
    onTelegramClick: () -> Unit,
    onExitClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BottomBarItem(
                    icon = Icons.Rounded.GridView,
                    label = if (isUpdating) "Updating..." else "Update",
                    testTag = "bottom_update_button",
                    onClick = onUpdateClick,
                )
                BottomBarItem(
                    icon = Icons.AutoMirrored.Rounded.Send,
                    label = "Telegram",
                    testTag = "bottom_telegram_button",
                    onClick = onTelegramClick,
                )
                BottomBarItem(
                    icon = Icons.AutoMirrored.Rounded.ExitToApp,
                    label = "Exit",
                    testTag = "bottom_exit_button",
                    onClick = onExitClick,
                )
            }
        }
    }
}

@Composable
private fun BottomBarItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024L -> "0 KB"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }
}

private fun formatSpeed(bps: Long): String {
    return when {
        bps < 1024L -> "${bps.coerceAtLeast(0L)} B/s"
        bps < 1024L * 1024L -> String.format(Locale.US, "%.1f KB/s", bps / 1024.0)
        else -> String.format(Locale.US, "%.2f MB/s", bps / (1024.0 * 1024.0))
    }
}

private fun formatHms(totalSeconds: Long): String {
    val h = totalSeconds / 3600L
    val m = (totalSeconds % 3600L) / 60L
    val s = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

private fun formatDdHhMmSs(millis: Long): String {
    val totalSec = (millis / 1000L).coerceAtLeast(0L)
    val d = totalSec / 86400L
    val h = (totalSec % 86400L) / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d:%02d:%02d", d, h, m, s)
}
