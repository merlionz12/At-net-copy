package com.example.ui

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.converter.V2RayJsonConverter
import com.example.data.model.ProtocolType
import com.example.data.model.ServerProfile
import com.example.data.model.TweakProfile
import com.example.data.repository.AppPreferences
import com.example.data.repository.ConfigRepository
import com.example.data.repository.V2rayRoutingMode
import com.example.vpn.AtNetVpnService
import com.example.vpn.ConnectionNotice
import com.example.vpn.ConnectionStatus
import com.example.vpn.HwidHelper
import com.example.vpn.InterfaceIpInfo
import com.example.vpn.IpHunterTool
import com.example.vpn.LogLevel
import com.example.vpn.NativeBinaryLocator
import com.example.vpn.PublicIpChecker
import com.example.vpn.ReachabilityResult
import com.example.vpn.TetheringState
import com.example.vpn.VpnLogEntry
import com.example.vpn.VpnRuntimeState
import com.example.vpn.VpnTelemetryState
import com.example.vpn.VpnTetheringProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isExcluded: Boolean,
)

data class IpHunterSnapshot(
    val interfaces: List<InterfaceIpInfo> = emptyList(),
    val publicIp: String = "",
    val matchedResult: String? = null,
    val history: List<String> = emptyList(),
    val isScanning: Boolean = false,
)

data class VpnDashboardUiState(
    val servers: List<ServerProfile> = emptyList(),
    val tweaks: List<TweakProfile> = emptyList(),
    val preferences: AppPreferences = AppPreferences(),
    val serverLatenciesMs: Map<String, Long?> = emptyMap(),
    val isProbingLatencies: Boolean = false,
    val isUpdatingConfig: Boolean = false,
    val updateStatusMessage: String = "",
    val remoteUpdateNotes: String = "",
    val installedApps: List<InstalledAppItem> = emptyList(),
    val ipHunter: IpHunterSnapshot = IpHunterSnapshot(),
    val reachability: ReachabilityResult? = null,
    val isCheckingReachability: Boolean = false,
    val bannerMessage: String? = null,
) {
    val selectedTweak: TweakProfile?
        get() = tweaks.firstOrNull { it.id == preferences.selectedTweakId } ?: tweaks.firstOrNull()

    val isV2rayMode: Boolean
        get() = selectedTweak?.isV2rayTweak() == true

    val compatibleProtocols: Set<ProtocolType>
        get() = selectedTweak?.compatibleProtocols() ?: ProtocolType.entries.toSet()

    val requiredServerType: String?
        get() = selectedTweak
            ?.takeIf { it.requiresServerTypeMatch() }
            ?.effectivePayloadType()

    val compatibleServers: List<ServerProfile>
        get() {
            val allowed = compatibleProtocols
            val reqType = requiredServerType
            return servers.filter { srv ->
                srv.isAutoSelect || (
                    srv.protocol in allowed &&
                        (reqType == null || srv.matchesPayloadType(reqType))
                    )
            }
        }

    val selectedServer: ServerProfile?
        get() {
            val pool = compatibleServers
            return pool.firstOrNull { it.id == preferences.selectedServerId } ?: pool.firstOrNull()
        }
}

class VpnViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ConfigRepository(application)
    private val draftPrefs = com.example.data.repository.FormDraftPrefs(application)
    @Volatile
    private var activeServiceClass: Class<out AtNetVpnService>? = null

    private val _uiState = MutableStateFlow(VpnDashboardUiState())
    val uiState: StateFlow<VpnDashboardUiState> = _uiState.asStateFlow()

    val telemetry: StateFlow<VpnTelemetryState> = VpnRuntimeState.telemetry
    val logs: StateFlow<List<VpnLogEntry>> = VpnRuntimeState.logs
    val tetheringState: StateFlow<TetheringState> = VpnTetheringProxy.state
    val connectionNotice: StateFlow<ConnectionNotice?> = VpnRuntimeState.connectionNotice

    fun consumeConnectionNotice(id: Long) = VpnRuntimeState.consumeConnectionNotice(id)

    init {
        loadAll()
        observeLiveRemainingTime()
        observeStatusForTimerNotification()
        inspectNativeLibs()
        refreshPublicIp()
    }

    private fun observeStatusForTimerNotification() {
        viewModelScope.launch {
            VpnRuntimeState.telemetry
                .map { it.status }
                .distinctUntilChanged()
                .collect { status ->
                    if (!com.example.vpn.AdsTimerNotificationHelper.shouldShowTimerNotification(status)) {
                        com.example.vpn.AdsTimerNotificationHelper.cancelTimerNotification(getApplication())
                    }
                }
        }
    }

    private fun observeLiveRemainingTime() {
        viewModelScope.launch {
            VpnRuntimeState.telemetry
                .map { it.remainingTimeMillis }
                .distinctUntilChanged()
                .collect { liveRemaining ->
                    if (liveRemaining != null) {
                        _uiState.update { state ->
                            if (state.preferences.remainingMillis == liveRemaining) {
                                state
                            } else {
                                state.copy(preferences = state.preferences.copy(remainingMillis = liveRemaining))
                            }
                        }
                    }
                }
        }
    }

    private fun loadAll() {
        viewModelScope.launch {
            val servers = repository.loadServers()
            val tweaks = repository.loadTweaks()
            val prefs = repository.loadPreferences()
            val selectedTwk = tweaks.firstOrNull { it.id == prefs.selectedTweakId } ?: tweaks.firstOrNull()
            val compat = selectedTwk?.compatibleProtocols() ?: ProtocolType.entries.toSet()
            val reqType = selectedTwk?.takeIf { it.requiresServerTypeMatch() }?.effectivePayloadType()
            if (reqType != null) {
                draftPrefs.saveActiveServerTypeFilter(reqType)
            }
            val compatiblePool = servers.filter { srv ->
                srv.isAutoSelect || (srv.protocol in compat && (reqType == null || srv.matchesPayloadType(reqType)))
            }
            val selectedSrv = compatiblePool.firstOrNull { it.id == prefs.selectedServerId }
                ?: compatiblePool.firstOrNull()
            val syncedPrefs = if (selectedSrv != null && selectedSrv.id != prefs.selectedServerId) {
                prefs.copy(selectedServerId = selectedSrv.id).also { repository.savePreferences(it) }
            } else if (selectedSrv == null && prefs.selectedServerId.isNotEmpty()) {
                prefs.copy(selectedServerId = "").also { repository.savePreferences(it) }
            } else {
                prefs
            }

            _uiState.update {
                it.copy(
                    servers = servers,
                    tweaks = tweaks,
                    preferences = syncedPrefs,
                    remoteUpdateNotes = repository.getRemoteUpdateNotes(),
                )
            }
            if (VpnRuntimeState.telemetry.value.remainingTimeMillis == null) {
                VpnRuntimeState.updateTelemetry {
                    it.copy(remainingTimeMillis = syncedPrefs.remainingMillis)
                }
            }
            if (VpnRuntimeState.telemetry.value.status == ConnectionStatus.DISCONNECTED) {
                syncDisconnectedTelemetry(selectedSrv, selectedTwk)
            }
            checkForServerUpdates(manual = false)
        }
    }

    private fun syncDisconnectedTelemetry(
        selectedSrv: ServerProfile?,
        selectedTwk: TweakProfile?,
    ) {
        val isV2ray = selectedTwk?.isV2rayTweak() == true
        val activeProto = when {
            isV2ray -> ProtocolType.V2RAY
            selectedSrv != null -> selectedSrv.protocol
            selectedTwk?.targetProtocol != null -> selectedTwk.targetProtocol
            else -> ProtocolType.OPENVPN
        }
        val activeSrvName = when {
            isV2ray -> selectedTwk.name.ifBlank { "V2Ray Config" }
            selectedSrv != null -> selectedSrv.name
            else -> "No Server Selected"
        }
        val activeTwkName = selectedTwk?.name ?: "No Tweak Selected"
        VpnRuntimeState.updateTelemetry {
            it.copy(
                activeProtocol = activeProto,
                activeServerName = activeSrvName,
                activeTweakName = activeTwkName,
            )
        }
    }

    fun inspectNativeLibs() {
        viewModelScope.launch {
            val caps = withContext(Dispatchers.IO) {
                NativeBinaryLocator.inspect(getApplication())
            }
            VpnRuntimeState.updateTelemetry { it.copy(nativeCapabilities = caps) }
        }
    }

    fun refreshPublicIp() {
        viewModelScope.launch {
            VpnRuntimeState.updateTelemetry { it.copy(publicIp = "Checking...") }
            val result = PublicIpChecker.fetchPublicIp()
            VpnRuntimeState.updateTelemetry {
                it.copy(
                    publicIp = result?.ip ?: "Offline / Unavailable",
                    publicLocation = result?.country.orEmpty(),
                )
            }
        }
    }

    fun selectServer(server: ServerProfile) {
        viewModelScope.launch {
            val updated = _uiState.value.preferences.copy(selectedServerId = server.id)
            repository.savePreferences(updated)
            _uiState.update { it.copy(preferences = updated) }
            if (VpnRuntimeState.telemetry.value.status == ConnectionStatus.DISCONNECTED) {
                syncDisconnectedTelemetry(server, _uiState.value.selectedTweak)
            }
        }
    }

    fun selectTweak(tweak: TweakProfile) {
        viewModelScope.launch {
            val compat = tweak.compatibleProtocols()
            val reqType = tweak.takeIf { it.requiresServerTypeMatch() }?.effectivePayloadType()
            if (reqType != null) {
                draftPrefs.saveActiveServerTypeFilter(reqType)
            }
            val pool = _uiState.value.servers.filter { srv ->
                srv.isAutoSelect || (srv.protocol in compat && (reqType == null || srv.matchesPayloadType(reqType)))
            }
            val currentSrv = pool.firstOrNull { it.id == _uiState.value.preferences.selectedServerId }
                ?: pool.firstOrNull()
            val updated = _uiState.value.preferences.copy(
                selectedTweakId = tweak.id,
                selectedServerId = currentSrv?.id.orEmpty(),
            )
            repository.savePreferences(updated)
            _uiState.update { it.copy(preferences = updated) }
            if (VpnRuntimeState.telemetry.value.status == ConnectionStatus.DISCONNECTED) {
                syncDisconnectedTelemetry(currentSrv, tweak)
            }
        }
    }

    fun saveCustomServer(server: ServerProfile) {
        viewModelScope.launch {
            val isUpdate = _uiState.value.servers.any { it.id == server.id }
            val list = repository.upsertServer(server.copy(isCustom = true))
            val currentTweak = _uiState.value.selectedTweak
            val reqType = currentTweak?.takeIf { it.requiresServerTypeMatch() }?.effectivePayloadType()
            val isCompat = currentTweak == null || (
                server.protocol in currentTweak.compatibleProtocols() &&
                    (reqType == null || server.matchesPayloadType(reqType))
                )
            val updatedPrefs = if (isCompat) {
                _uiState.value.preferences.copy(selectedServerId = server.id)
            } else {
                _uiState.value.preferences
            }
            repository.savePreferences(updatedPrefs)
            val verb = if (isUpdate) "Updated" else "Saved"
            val msg = if (isCompat) {
                "$verb '${server.name}'"
            } else {
                "$verb '${server.name}' (${server.protocol.badgeLabel})"
            }
            _uiState.update {
                it.copy(
                    servers = list,
                    preferences = updatedPrefs,
                    bannerMessage = msg,
                )
            }
            if (VpnRuntimeState.telemetry.value.status == ConnectionStatus.DISCONNECTED && isCompat) {
                syncDisconnectedTelemetry(server, currentTweak)
            }
        }
    }

    fun deleteCustomServer(serverId: String) {
        viewModelScope.launch {
            val list = repository.deleteServer(serverId)
            val compat = _uiState.value.compatibleProtocols
            val reqType = _uiState.value.requiredServerType
            val compatPool = list.filter { srv ->
                srv.isAutoSelect || (srv.protocol in compat && (reqType == null || srv.matchesPayloadType(reqType)))
            }
            val fallbackId = if (_uiState.value.preferences.selectedServerId == serverId) {
                compatPool.firstOrNull()?.id.orEmpty()
            } else {
                _uiState.value.preferences.selectedServerId
            }
            val prefs = _uiState.value.preferences.copy(selectedServerId = fallbackId)
            repository.savePreferences(prefs)
            _uiState.update { it.copy(servers = list, preferences = prefs) }
            if (VpnRuntimeState.telemetry.value.status == ConnectionStatus.DISCONNECTED) {
                val nextSrv = compatPool.firstOrNull { it.id == fallbackId } ?: compatPool.firstOrNull()
                syncDisconnectedTelemetry(nextSrv, _uiState.value.selectedTweak)
            }
        }
    }

    fun saveCustomTweak(tweak: TweakProfile) {
        viewModelScope.launch {
            val isUpdate = _uiState.value.tweaks.any { it.id == tweak.id }
            val list = repository.upsertTweak(tweak.copy(isCustom = true))
            val compat = tweak.compatibleProtocols()
            val reqType = tweak.takeIf { it.requiresServerTypeMatch() }?.effectivePayloadType()
            if (reqType != null) {
                draftPrefs.saveActiveServerTypeFilter(reqType)
            }
            val pool = _uiState.value.servers.filter { srv ->
                srv.isAutoSelect || (srv.protocol in compat && (reqType == null || srv.matchesPayloadType(reqType)))
            }
            val nextSrv = pool.firstOrNull { it.id == _uiState.value.preferences.selectedServerId }
                ?: pool.firstOrNull()
            val prefs = _uiState.value.preferences.copy(
                selectedTweakId = tweak.id,
                selectedServerId = nextSrv?.id.orEmpty(),
            )
            repository.savePreferences(prefs)
            val verb = if (isUpdate) "Updated" else "Saved"
            _uiState.update {
                it.copy(
                    tweaks = list,
                    preferences = prefs,
                    bannerMessage = "$verb tweak '${tweak.name}'",
                )
            }
            if (VpnRuntimeState.telemetry.value.status == ConnectionStatus.DISCONNECTED) {
                syncDisconnectedTelemetry(nextSrv, tweak)
            }
        }
    }

    fun deleteCustomTweak(tweakId: String) {
        viewModelScope.launch {
            val list = repository.deleteTweak(tweakId)
            val fallbackTweakId = if (_uiState.value.preferences.selectedTweakId == tweakId) {
                list.firstOrNull()?.id.orEmpty()
            } else {
                _uiState.value.preferences.selectedTweakId
            }
            val nextTwk = list.firstOrNull { it.id == fallbackTweakId } ?: list.firstOrNull()
            val compat = nextTwk?.compatibleProtocols() ?: ProtocolType.entries.toSet()
            val reqType = nextTwk?.takeIf { it.requiresServerTypeMatch() }?.effectivePayloadType()
            if (reqType != null) {
                draftPrefs.saveActiveServerTypeFilter(reqType)
            }
            val pool = _uiState.value.servers.filter { srv ->
                srv.isAutoSelect || (srv.protocol in compat && (reqType == null || srv.matchesPayloadType(reqType)))
            }
            val nextSrv = pool.firstOrNull { it.id == _uiState.value.preferences.selectedServerId }
                ?: pool.firstOrNull()
            val prefs = _uiState.value.preferences.copy(
                selectedTweakId = fallbackTweakId,
                selectedServerId = nextSrv?.id.orEmpty(),
            )
            repository.savePreferences(prefs)
            _uiState.update { it.copy(tweaks = list, preferences = prefs) }
            if (VpnRuntimeState.telemetry.value.status == ConnectionStatus.DISCONNECTED) {
                syncDisconnectedTelemetry(nextSrv, nextTwk)
            }
        }
    }

    fun extendSessionTwoHours() {
        viewModelScope.launch {
            val current = repository.loadPreferences()
            val status = telemetry.value.status
            val baseMillis = if (status == ConnectionStatus.CONNECTED) {
                telemetry.value.remainingTimeMillis ?: current.remainingMillis
            } else {
                current.remainingMillis
            }
            val added = baseMillis + 7_200_000L
            val updated = current.copy(remainingMillis = added)
            repository.savePreferences(updated)
            if (status == ConnectionStatus.CONNECTED ||
                status == ConnectionStatus.CONNECTING ||
                status == ConnectionStatus.RECONNECTING
            ) {
                com.example.vpn.VpnRuntimeState.addPendingTimeMillis(7_200_000L)
            }
            VpnRuntimeState.updateTelemetry { it.copy(remainingTimeMillis = added) }
            if (com.example.vpn.AdsTimerNotificationHelper.shouldShowTimerNotification(status)) {
                com.example.vpn.AdsTimerNotificationHelper.showTimerNotification(
                    context = getApplication(),
                    remainingMillis = added,
                    isCountingDown = status == ConnectionStatus.CONNECTED,
                )
            } else {
                com.example.vpn.AdsTimerNotificationHelper.cancelTimerNotification(getApplication())
            }
            _uiState.update {
                it.copy(
                    preferences = updated,
                    bannerMessage = "Added +2 hours to VPN session timer",
                )
            }
            VpnRuntimeState.log(LogLevel.INFO, "Session time extended by +2 hours")
        }
    }

    fun updateConfigs() {
        checkForServerUpdates(manual = true)
    }

    private fun checkForServerUpdates(manual: Boolean) {
        if (_uiState.value.isUpdatingConfig) return
        viewModelScope.launch {
            if (manual) {
                _uiState.update {
                    it.copy(
                        isUpdatingConfig = true,
                        updateStatusMessage = "Checking GitHub for Server & Payload updates...",
                    )
                }
            } else {
                _uiState.update { it.copy(isUpdatingConfig = true) }
            }
            val currentPrefs = repository.loadPreferences()
            val result = com.example.data.repository.RemoteConfigUpdater.checkAndFetchUpdate(
                currentVersion = currentPrefs.configVersion,
                hasCachedRemoteConfig = repository.hasCachedRemoteConfig(),
                forceCheckBundle = manual,
            )
            when (result) {
                is com.example.data.repository.RemoteUpdateResult.Updated -> {
                    val (servers, tweaks) = repository.saveRemoteConfigBundle(
                        rawJson = result.rawJson,
                        configVersion = result.newVersion,
                        notes = result.notes,
                    )
                    val updatedPrefs = repository.loadPreferences()
                    val selectedTwk = tweaks.firstOrNull { it.id == updatedPrefs.selectedTweakId } ?: tweaks.firstOrNull()
                    val reqType = selectedTwk?.takeIf { it.requiresServerTypeMatch() }?.effectivePayloadType()
                    if (reqType != null) {
                        draftPrefs.saveActiveServerTypeFilter(reqType)
                    }
                    val compat = selectedTwk?.compatibleProtocols() ?: ProtocolType.entries.toSet()
                    val pool = servers.filter { srv ->
                        srv.isAutoSelect || (srv.protocol in compat && (reqType == null || srv.matchesPayloadType(reqType)))
                    }
                    val selectedSrv = pool.firstOrNull { it.id == updatedPrefs.selectedServerId } ?: pool.firstOrNull()
                    val syncedPrefs = if (selectedSrv?.id.orEmpty() != updatedPrefs.selectedServerId) {
                        updatedPrefs.copy(selectedServerId = selectedSrv?.id.orEmpty()).also {
                            repository.savePreferences(it)
                        }
                    } else {
                        updatedPrefs
                    }
                    val msg = "Updated to v${syncedPrefs.configVersion} • ${servers.size} servers, ${tweaks.size} payloads"
                    _uiState.update {
                        it.copy(
                            servers = servers,
                            tweaks = tweaks,
                            preferences = syncedPrefs,
                            isUpdatingConfig = false,
                            remoteUpdateNotes = result.notes,
                            updateStatusMessage = msg,
                            bannerMessage = msg,
                        )
                    }
                    if (VpnRuntimeState.telemetry.value.status == ConnectionStatus.DISCONNECTED) {
                        syncDisconnectedTelemetry(selectedSrv, selectedTwk)
                    }
                    VpnRuntimeState.log(LogLevel.INFO, "Server & Payload updated: v${result.previousVersion} → v${syncedPrefs.configVersion}")
                    if (manual) refreshPublicIp()
                }
                is com.example.data.repository.RemoteUpdateResult.UpToDate -> {
                    val msg = "Already up to date (v${result.currentVersion})"
                    _uiState.update {
                        it.copy(
                            isUpdatingConfig = false,
                            updateStatusMessage = msg,
                            bannerMessage = if (manual) msg else it.bannerMessage,
                        )
                    }
                    if (manual) {
                        VpnRuntimeState.log(LogLevel.INFO, msg)
                        refreshPublicIp()
                    }
                }
                is com.example.data.repository.RemoteUpdateResult.Failed -> {
                    val msg = "Update check failed: ${result.reason}"
                    _uiState.update {
                        it.copy(
                            isUpdatingConfig = false,
                            updateStatusMessage = if (manual) msg else it.updateStatusMessage,
                            bannerMessage = if (manual) msg else it.bannerMessage,
                        )
                    }
                    if (manual) {
                        VpnRuntimeState.log(LogLevel.WARN, msg)
                    }
                }
            }
        }
    }

    fun probeAllServerLatencies() {
        viewModelScope.launch {
            _uiState.update { it.copy(isProbingLatencies = true) }
            val results = mutableMapOf<String, Long?>()
            for (srv in _uiState.value.servers) {
                if (!srv.isAutoSelect && srv.host.isNotBlank()) {
                    val candidates = srv.parseHostCandidates()
                    var measured: Long? = null
                    for (idx in candidates.indices) {
                        val target = srv.withSelectedHostCandidate(idx)
                        measured = PublicIpChecker.measureTcpLatency(target.host, target.port, 1800)
                        if (measured != null) break
                    }
                    results[srv.id] = measured
                }
            }
            _uiState.update {
                it.copy(
                    serverLatenciesMs = results,
                    isProbingLatencies = false,
                )
            }
        }
    }

    fun updateDnsAndFlags(
        primaryDns: String,
        secondaryDns: String,
        udpForwarding: Boolean,
        wakeLock: Boolean,
    ) {
        viewModelScope.launch {
            val updated = _uiState.value.preferences.copy(
                customDnsPrimary = primaryDns.ifBlank { "1.1.1.1" },
                customDnsSecondary = secondaryDns.ifBlank { "8.8.8.8" },
                udpForwardingEnabled = udpForwarding,
                wakeLockEnabled = wakeLock,
            )
            repository.savePreferences(updated)
            _uiState.update {
                it.copy(
                    preferences = updated,
                    bannerMessage = "Network & DNS settings updated",
                )
            }
        }
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val excluded = _uiState.value.preferences.splitTunnelDisallowedPackages
            val apps = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstalledApplications(0)
                }
                list
                    .filter { it.packageName != context.packageName }
                    .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                    .map { info ->
                        InstalledAppItem(
                            packageName = info.packageName,
                            label = pm.getApplicationLabel(info).toString(),
                            isExcluded = info.packageName in excluded,
                        )
                    }
                    .sortedBy { it.label.lowercase() }
            }
            _uiState.update { it.copy(installedApps = apps) }
        }
    }

    fun toggleSplitTunnelApp(packageName: String) {
        viewModelScope.launch {
            val currentSet = _uiState.value.preferences.splitTunnelDisallowedPackages.toMutableSet()
            if (!currentSet.add(packageName)) {
                currentSet.remove(packageName)
            }
            val updatedPrefs = _uiState.value.preferences.copy(splitTunnelDisallowedPackages = currentSet)
            repository.savePreferences(updatedPrefs)
            val updatedApps = _uiState.value.installedApps.map {
                if (it.packageName == packageName) it.copy(isExcluded = packageName in currentSet) else it
            }
            _uiState.update {
                it.copy(
                    preferences = updatedPrefs,
                    installedApps = updatedApps,
                )
            }
        }
    }

    fun previewXrayJson(rawUri: String): Result<String> {
        return runCatching {
            val baseJson = V2RayJsonConverter.convertUriToJson(rawUri)
            val tweak = _uiState.value.selectedTweak
            val host = _uiState.value.selectedServer?.host.orEmpty()
            if (tweak != null) V2RayJsonConverter.applyTweakToXrayJson(baseJson, tweak, host) else baseJson
        }
    }

    private fun resolveActiveProtocolForService(): ProtocolType {
        val state = _uiState.value
        val tweak = state.selectedTweak
        return when {
            tweak?.isV2rayTweak() == true -> ProtocolType.V2RAY
            else -> state.selectedServer?.protocol
                ?: tweak?.targetProtocol
                ?: tweak?.compatibleProtocols()?.firstOrNull()
                ?: ProtocolType.OPENVPN
        }
    }

    fun showTimerNotificationOnConnect() {
        val ctx = getApplication<Application>()
        val remaining = telemetry.value.remainingTimeMillis ?: _uiState.value.preferences.remainingMillis
        com.example.vpn.AdsTimerNotificationHelper.showTimerNotification(
            context = ctx,
            remainingMillis = remaining,
            isCountingDown = false,
        )
    }

    fun dismissTimerNotification() {
        com.example.vpn.AdsTimerNotificationHelper.cancelTimerNotification(getApplication())
    }

    fun startVpnService() {
        val ctx = getApplication<Application>()
        val remaining = telemetry.value.remainingTimeMillis ?: _uiState.value.preferences.remainingMillis
        com.example.vpn.AdsTimerNotificationHelper.showTimerNotification(
            context = ctx,
            remainingMillis = remaining,
            isCountingDown = false,
        )
        val targetProtocol = resolveActiveProtocolForService()
        val serviceClass = AtNetVpnService.serviceClassFor(targetProtocol)
        activeServiceClass = serviceClass
        val intent = Intent(ctx, serviceClass).apply {
            action = AtNetVpnService.ACTION_CONNECT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent)
        } else {
            ctx.startService(intent)
        }
    }

    fun stopVpnService() {
        val ctx = getApplication<Application>()
        com.example.vpn.AdsTimerNotificationHelper.cancelTimerNotification(ctx)
        val serviceClass = activeServiceClass
            ?: AtNetVpnService.serviceClassFor(telemetry.value.activeProtocol)
        val intent = Intent(ctx, serviceClass).apply {
            action = AtNetVpnService.ACTION_DISCONNECT
        }
        runCatching { ctx.startService(intent) }
        activeServiceClass = null
    }

    fun clearLogs() = VpnRuntimeState.clearLogs()

    fun updateV2raySettings(
        localPort: Int,
        muxEnabled: Boolean,
        muxConcurrency: Int,
        sniffingEnabled: Boolean,
        allowInsecure: Boolean,
        routingMode: V2rayRoutingMode,
        domainStrategy: String,
    ) {
        viewModelScope.launch {
            val updated = _uiState.value.preferences.copy(
                v2rayLocalSocksPort = localPort.coerceIn(1025, 65530),
                v2rayMuxEnabled = muxEnabled,
                v2rayMuxConcurrency = muxConcurrency.coerceIn(1, 128),
                v2raySniffingEnabled = sniffingEnabled,
                v2rayAllowInsecure = allowInsecure,
                v2rayRoutingMode = routingMode,
                v2rayDomainStrategy = domainStrategy.ifBlank { "IPIfNonMatch" },
            )
            repository.savePreferences(updated)
            _uiState.update {
                it.copy(
                    preferences = updated,
                    bannerMessage = "V2Ray / Xray settings saved",
                )
            }
        }
    }

    fun scanIpHunter(prefixesCsv: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(ipHunter = it.ipHunter.copy(isScanning = true)) }
            val ifaces = withContext(Dispatchers.IO) { IpHunterTool.scanLocalInterfaces() }
            val pub = PublicIpChecker.fetchPublicIp()?.ip.orEmpty()
            val match = IpHunterTool.findMatchingPrefix(ifaces, pub, prefixesCsv)
            val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            val summary = if (match != null) {
                "[$stamp] MATCHED: $match"
            } else {
                val firstIface = ifaces.firstOrNull()?.let { "${it.ipAddress} (${it.interfaceName})" } ?: "No LAN/Cell IP"
                "[$stamp] No match for '$prefixesCsv' • Current: $firstIface"
            }
            _uiState.update { state ->
                state.copy(
                    ipHunter = IpHunterSnapshot(
                        interfaces = ifaces,
                        publicIp = pub.ifBlank { "Unavailable" },
                        matchedResult = match,
                        history = (listOf(summary) + state.ipHunter.history).take(25),
                        isScanning = false,
                    ),
                )
            }
        }
    }

    fun checkWebAndTelegram() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingReachability = true) }
            val res = IpHunterTool.checkWebAndTelegramReachability()
            _uiState.update {
                it.copy(
                    reachability = res,
                    isCheckingReachability = false,
                )
            }
        }
    }

    fun toggleTethering(enable: Boolean, httpPort: Int = 8088) {
        if (enable) {
            VpnTetheringProxy.start(httpPort)
        } else {
            VpnTetheringProxy.stop()
        }
    }

    fun getDeviceHwid(): String = HwidHelper.getDeviceHwid(getApplication())

    fun clearAllAppData() {
        viewModelScope.launch {
            stopVpnService()
            VpnTetheringProxy.stop()
            VpnRuntimeState.clearLogs()
            val (servers, tweaks, prefs) = repository.clearAllAppData()
            _uiState.update {
                it.copy(
                    servers = servers,
                    tweaks = tweaks,
                    preferences = prefs,
                    serverLatenciesMs = emptyMap(),
                    ipHunter = IpHunterSnapshot(),
                    reachability = null,
                    bannerMessage = "App data cleared",
                )
            }
            syncDisconnectedTelemetry(null, null)
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }
}
