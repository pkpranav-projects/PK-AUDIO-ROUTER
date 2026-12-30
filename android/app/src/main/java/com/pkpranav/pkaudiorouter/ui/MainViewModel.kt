package com.pkpranav.pkaudiorouter.ui

import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pkpranav.pkaudiorouter.audio.AppMode
import com.pkpranav.pkaudiorouter.audio.AudioDeviceScanner
import com.pkpranav.pkaudiorouter.audio.CapabilityChecker
import com.pkpranav.pkaudiorouter.audio.DeviceCapabilities
import com.pkpranav.pkaudiorouter.audio.MasterVolumeState
import com.pkpranav.pkaudiorouter.audio.OutputDevice
import com.pkpranav.pkaudiorouter.audio.OutputSwitcherLauncher
import com.pkpranav.pkaudiorouter.audio.RoutingResult
import com.pkpranav.pkaudiorouter.audio.ShizukuStatus
import com.pkpranav.pkaudiorouter.audio.TestTonePlayer
import com.pkpranav.pkaudiorouter.audio.VolumeBehavior
import com.pkpranav.pkaudiorouter.audio.VolumeSyncController
import com.pkpranav.pkaudiorouter.data.AppPreferences
import com.pkpranav.pkaudiorouter.routing.AudioServiceBridge
import com.pkpranav.pkaudiorouter.routing.RoutingWatcherService
import com.pkpranav.pkaudiorouter.routing.SelectionRules
import com.pkpranav.pkaudiorouter.routing.ShizukuController
import com.pkpranav.pkaudiorouter.routing.StrategyResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val modeLoaded: Boolean = false,
    val appMode: AppMode = AppMode.UNSET,
    val hasBluetoothPermission: Boolean = false,
    val outputs: List<OutputDevice> = emptyList(),
    val btA2dpConnectedNames: List<String> = emptyList(),
    val selectedKeys: Set<String> = emptySet(),
    val capabilities: DeviceCapabilities? = null,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_INSTALLED,
    val masterVolume: MasterVolumeState = MasterVolumeState(0, 15, 0),
    val strategyId: Int? = null,
    val isActive: Boolean = false,
    val isBusy: Boolean = false,
    val isTestingTone: Boolean = false,
    val bannerMessage: String? = null,
    val bannerIsError: Boolean = false,
    val lastError: String? = null,
    val hasVolumeBehaviorMismatch: Boolean = false,
) {
    val selectedDevices: List<OutputDevice>
        get() = outputs.filter { it.key in selectedKeys }

    val audioBluetoothCount: Int
        get() = outputs.count { it.isBluetooth }

    /** True when Bluetooth shows 2+ A2DP headsets connected, yet Android exposes only 1 to audio. */
    val hasStandbyDualA2dpLimit: Boolean
        get() = btA2dpConnectedNames.size >= 2 && audioBluetoothCount < 2

    val canToggleListenTogether: Boolean
        get() = !isBusy && (isActive || (shizukuStatus == ShizukuStatus.READY && selectedDevices.size >= 2))
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val scanner = AudioDeviceScanner(appContext)
    private val volumeController = VolumeSyncController(appContext)
    private val shizukuController = ShizukuController(appContext)
    private val prefs = AppPreferences(appContext)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var toneJob: Job? = null

    init {
        shizukuController.startListening()
        refreshPermission()

        viewModelScope.launch {
            val savedMode = runCatching { prefs.selectedMode.first() }.getOrDefault(AppMode.UNSET)
            val savedKeys = runCatching { prefs.lastSelectedKeys.first() }.getOrDefault(emptySet())
            _uiState.update {
                it.copy(
                    modeLoaded = true,
                    appMode = savedMode,
                    selectedKeys = savedKeys,
                )
            }

            combine(
                scanner.observeOutputs(),
                shizukuController.status,
                volumeController.observe(),
                RoutingWatcherService.activeState,
            ) { outputs, shizuku, vol, watcher ->
                Quadruple(outputs, shizuku, vol, watcher)
            }.collect { (outputs, shizuku, vol, watcher) ->
                val btA2dpNames = withContext(Dispatchers.IO) {
                    scanner.connectedBluetoothA2dpNames()
                }
                val enriched = if (shizuku == ShizukuStatus.READY) {
                    withContext(Dispatchers.IO) {
                        AudioServiceBridge.ensureUserService(appContext)
                        outputs.map { dev ->
                            dev.copy(volumeBehavior = AudioServiceBridge.queryVolumeBehavior(dev))
                        }
                    }
                } else {
                    outputs
                }

                val caps = CapabilityChecker.evaluate(appContext, enriched, shizuku)
                val strategy = _uiState.value.strategyId ?: if (shizuku == ShizukuStatus.READY) {
                    withContext(Dispatchers.IO) {
                        AudioServiceBridge.resolveMediaStrategyId(appContext).getOrNull()
                    }
                } else {
                    StrategyResolver.resolveMediaStrategyId().getOrNull()
                }

                val updatedSelection = SelectionRules.autoSelectPair(
                    current = _uiState.value.selectedKeys,
                    available = enriched,
                )
                val selectedBehaviors = enriched
                    .filter { it.key in updatedSelection && it.volumeBehavior != VolumeBehavior.UNKNOWN }
                    .map { it.volumeBehavior }
                    .toSet()

                _uiState.update { current ->
                    val statusMsg = if (!watcher.active && current.isActive && watcher.statusMessage != null) {
                        watcher.statusMessage
                    } else {
                        current.bannerMessage
                    }
                    current.copy(
                        outputs = enriched,
                        btA2dpConnectedNames = btA2dpNames,
                        selectedKeys = updatedSelection,
                        capabilities = caps,
                        shizukuStatus = shizuku,
                        masterVolume = vol,
                        strategyId = strategy,
                        isActive = watcher.active,
                        bannerMessage = statusMsg,
                        hasVolumeBehaviorMismatch = selectedBehaviors.size >= 2,
                    )
                }
            }
        }
    }

    override fun onCleared() {
        toneJob?.cancel()
        shizukuController.stopListening()
        if (!_uiState.value.isActive) {
            AudioServiceBridge.unbindUserService()
        }
        super.onCleared()
    }

    fun refreshPermission() {
        val granted = ContextCompat.checkSelfPermission(
            appContext,
            android.Manifest.permission.BLUETOOTH_CONNECT,
        ) == PackageManager.PERMISSION_GRANTED
        _uiState.update { it.copy(hasBluetoothPermission = granted) }
        shizukuController.refresh()
    }

    fun chooseMode(mode: AppMode) {
        _uiState.update {
            it.copy(
                modeLoaded = true,
                appMode = mode,
                bannerMessage = null,
                bannerIsError = false,
            )
        }
        viewModelScope.launch {
            runCatching { prefs.saveMode(mode) }
        }
        refreshPermission()
    }

    fun switchMode() {
        _uiState.update { it.copy(appMode = AppMode.UNSET, bannerMessage = null, bannerIsError = false) }
        viewModelScope.launch {
            runCatching { prefs.saveMode(AppMode.UNSET) }
        }
        refreshPermission()
    }

    fun refresh() {
        refreshPermission()
        viewModelScope.launch {
            val btA2dpNames = withContext(Dispatchers.IO) { scanner.connectedBluetoothA2dpNames() }
            val strategy = withContext(Dispatchers.IO) {
                AudioServiceBridge.resolveMediaStrategyId(appContext).getOrNull()
            }
            _uiState.update {
                it.copy(
                    btA2dpConnectedNames = btA2dpNames,
                    strategyId = strategy,
                    bannerMessage = null,
                    bannerIsError = false,
                )
            }
        }
    }

    fun toggleDeviceSelection(key: String) {
        val next = SelectionRules.toggleSelection(_uiState.value.selectedKeys, key)
        _uiState.update { it.copy(selectedKeys = next) }
        viewModelScope.launch {
            runCatching { prefs.saveSelectedKeys(next) }
        }
    }

    fun setMasterVolume(percent: Int) {
        volumeController.setPercent(percent)
        _uiState.update { it.copy(masterVolume = volumeController.current()) }
    }

    fun toggleListenTogether() {
        val state = _uiState.value
        if (state.isBusy) return
        if (state.isActive) {
            restoreNormalAudio()
            return
        }
        val selected = state.selectedDevices
        if (selected.size < 2) {
            showError("Select 2 connected output devices first.")
            return
        }
        if (state.shizukuStatus != ShizukuStatus.READY) {
            showError("Shizuku must be running and authorized for Tier 2 combined routing.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, bannerMessage = null, bannerIsError = false) }
            val strategyId = state.strategyId ?: withContext(Dispatchers.IO) {
                AudioServiceBridge.resolveMediaStrategyId(appContext)
            }.getOrElse { err ->
                val root = StrategyResolver.unwrap(err)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        bannerMessage = "Could not resolve USAGE_MEDIA strategy: ${root.javaClass.simpleName}: ${root.message.orEmpty()}",
                        bannerIsError = true,
                        lastError = "${root.javaClass.simpleName}: ${root.message.orEmpty()}",
                    )
                }
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                AudioServiceBridge.applyCombinedOutputs(appContext, strategyId, selected)
            }
            when (result) {
                is RoutingResult.Success -> {
                    val labels = selected.joinToString(" + ") { it.displayName }
                    RoutingWatcherService.start(
                        context = appContext,
                        strategyId = strategyId,
                        keys = selected.map { it.key },
                        labels = labels,
                    )
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            strategyId = strategyId,
                            bannerMessage = result.message,
                            bannerIsError = false,
                            lastError = null,
                        )
                    }
                }
                is RoutingResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            strategyId = strategyId,
                            bannerMessage = result.reason,
                            bannerIsError = true,
                            lastError = result.reason,
                        )
                    }
                }
            }
        }
    }

    fun restoreNormalAudio() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            RoutingWatcherService.stop(appContext)
            val sid = _uiState.value.strategyId ?: StrategyResolver.resolveMediaStrategyId().getOrNull()
            if (sid != null && _uiState.value.shizukuStatus == ShizukuStatus.READY) {
                val res = withContext(Dispatchers.IO) { AudioServiceBridge.restoreDefaultRouting(sid) }
                when (res) {
                    is RoutingResult.Success -> _uiState.update {
                        it.copy(isBusy = false, bannerMessage = res.message, bannerIsError = false)
                    }
                    is RoutingResult.Failure -> _uiState.update {
                        it.copy(
                            isBusy = false,
                            bannerMessage = res.reason,
                            bannerIsError = true,
                            lastError = res.reason,
                        )
                    }
                }
            } else {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        bannerMessage = "Stopped Listen Together.",
                        bannerIsError = false,
                    )
                }
            }
        }
    }

    fun playTestTone() {
        if (toneJob?.isActive == true) {
            toneJob?.cancel()
            _uiState.update { it.copy(isTestingTone = false) }
            return
        }
        toneJob = viewModelScope.launch {
            _uiState.update { it.copy(isTestingTone = true) }
            try {
                TestTonePlayer.playPulse()
            } finally {
                _uiState.update { it.copy(isTestingTone = false) }
            }
        }
    }

    fun requestShizukuPermission() = shizukuController.requestPermission()

    fun openShizukuApp() {
        if (!shizukuController.openShizukuApp()) {
            showError("Shizuku is not installed. Install it from GitHub or Play Store (RikkaApps/Shizuku).")
        }
    }

    fun openSystemOutputSwitcher() {
        if (!OutputSwitcherLauncher.openSystemOutputSwitcher(appContext)) {
            showError("Could not open system audio output switcher.")
        }
    }

    fun openBluetoothSettings() {
        OutputSwitcherLauncher.openBluetoothSettings(appContext)
    }

    fun openDeveloperOptions() {
        OutputSwitcherLauncher.openDeveloperOptions(appContext)
    }

    fun dismissBanner() {
        _uiState.update { it.copy(bannerMessage = null, bannerIsError = false) }
    }

    fun buildDiagnosticsReport(): String {
        val state = _uiState.value
        val caps = state.capabilities ?: CapabilityChecker.evaluate(
            appContext,
            state.outputs,
            state.shizukuStatus,
        )
        return caps.toDiagnosticsReport(
            devices = state.outputs,
            strategyId = state.strategyId,
            activeRouting = state.isActive,
            lastError = state.lastError,
        )
    }

    private fun showError(msg: String) {
        _uiState.update { it.copy(bannerMessage = msg, bannerIsError = true, lastError = msg) }
    }

    private data class Quadruple<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
