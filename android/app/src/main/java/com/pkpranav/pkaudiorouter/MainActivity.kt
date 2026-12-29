package com.pkpranav.pkaudiorouter

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pkpranav.pkaudiorouter.audio.AppMode
import com.pkpranav.pkaudiorouter.ui.HomeScreen
import com.pkpranav.pkaudiorouter.ui.MainViewModel
import com.pkpranav.pkaudiorouter.ui.PkAudioRouterTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PkAudioRouterTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                val btPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) {
                    viewModel.refreshPermission()
                }
                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) {}

                LaunchedEffect(uiState.appMode) {
                    if (
                        uiState.appMode == AppMode.SHIZUKU &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                HomeScreen(
                    state = uiState,
                    onChooseMode = viewModel::chooseMode,
                    onSwitchMode = viewModel::switchMode,
                    onRequestBluetoothPermission = {
                        btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    },
                    onToggleListenTogether = viewModel::toggleListenTogether,
                    onRestoreNormalAudio = viewModel::restoreNormalAudio,
                    onToggleDevice = viewModel::toggleDeviceSelection,
                    onSetMasterVolume = viewModel::setMasterVolume,
                    onPlayTestTone = viewModel::playTestTone,
                    onRequestShizukuPermission = viewModel::requestShizukuPermission,
                    onOpenShizukuApp = viewModel::openShizukuApp,
                    onOpenOutputSwitcher = viewModel::openSystemOutputSwitcher,
                    onOpenBluetoothSettings = viewModel::openBluetoothSettings,
                    onOpenDeveloperOptions = viewModel::openDeveloperOptions,
                    onRefresh = viewModel::refresh,
                    onDismissBanner = viewModel::dismissBanner,
                    buildDiagnosticsReport = viewModel::buildDiagnosticsReport,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermission()
    }
}
