package com.pkpranav.pkaudiorouter.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pkpranav.pkaudiorouter.audio.AppMode
import com.pkpranav.pkaudiorouter.audio.OutputDevice
import com.pkpranav.pkaudiorouter.audio.RoutingTier
import com.pkpranav.pkaudiorouter.audio.ShizukuStatus

@Composable
fun HomeScreen(
    state: MainUiState,
    onChooseMode: (AppMode) -> Unit,
    onSwitchMode: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onToggleListenTogether: () -> Unit,
    onRestoreNormalAudio: () -> Unit,
    onToggleDevice: (String) -> Unit,
    onSetMasterVolume: (Int) -> Unit,
    onPlayTestTone: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onOpenOutputSwitcher: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onRefresh: () -> Unit,
    onDismissBanner: () -> Unit,
    buildDiagnosticsReport: () -> String,
) {
    if (!state.modeLoaded) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PkColors.Bg),
        )
        return
    }

    var showDiagnostics by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Scaffold(
        containerColor = PkColors.Bg,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (state.appMode) {
                AppMode.UNSET -> ModeChooserContent(
                    state = state,
                    onChooseMode = onChooseMode,
                    onRestoreNormalAudio = onRestoreNormalAudio,
                )
                AppMode.NORMAL -> NormalModeContent(
                    state = state,
                    onSwitchMode = onSwitchMode,
                    onOpenDiagnostics = { showDiagnostics = true },
                    onSwitchToShizuku = { onChooseMode(AppMode.SHIZUKU) },
                    onRequestBluetoothPermission = onRequestBluetoothPermission,
                    onRestoreNormalAudio = onRestoreNormalAudio,
                    onSetMasterVolume = onSetMasterVolume,
                    onPlayTestTone = onPlayTestTone,
                    onOpenOutputSwitcher = onOpenOutputSwitcher,
                    onOpenBluetoothSettings = onOpenBluetoothSettings,
                    onRefresh = onRefresh,
                    onDismissBanner = onDismissBanner,
                )
                AppMode.SHIZUKU -> ShizukuModeContent(
                    state = state,
                    onSwitchMode = onSwitchMode,
                    onOpenDiagnostics = { showDiagnostics = true },
                    onSwitchToNormal = { onChooseMode(AppMode.NORMAL) },
                    onRequestBluetoothPermission = onRequestBluetoothPermission,
                    onToggleListenTogether = onToggleListenTogether,
                    onRestoreNormalAudio = onRestoreNormalAudio,
                    onToggleDevice = onToggleDevice,
                    onSetMasterVolume = onSetMasterVolume,
                    onPlayTestTone = onPlayTestTone,
                    onRequestShizukuPermission = onRequestShizukuPermission,
                    onOpenShizukuApp = onOpenShizukuApp,
                    onOpenBluetoothSettings = onOpenBluetoothSettings,
                    onOpenDeveloperOptions = onOpenDeveloperOptions,
                    onRefresh = onRefresh,
                    onDismissBanner = onDismissBanner,
                )
            }

            FooterCredits()
        }
    }

    if (showDiagnostics) {
        val report = remember(state) { buildDiagnosticsReport() }
        AlertDialog(
            onDismissRequest = { showDiagnostics = false },
            containerColor = PkColors.Panel,
            title = { Text("Diagnostics Report", color = PkColors.Ink) },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(PkColors.Sidebar)
                        .border(1.dp, PkColors.Rule, RoundedCornerShape(6.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        text = report,
                        color = PkColors.Silver,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("PK AUDIO ROUTER Diagnostics", report))
                        showDiagnostics = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PkColors.On,
                        contentColor = PkColors.Sidebar,
                    ),
                ) {
                    Text("Copy")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiagnostics = false }) {
                    Text("Close", color = PkColors.Silver)
                }
            },
        )
    }
}

@Composable
private fun ModeChooserContent(
    state: MainUiState,
    onChooseMode: (AppMode) -> Unit,
    onRestoreNormalAudio: () -> Unit,
) {
    Spacer(Modifier.height(12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "PK AUDIO ROUTER",
            color = PkColors.Ink,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
        Text(
            text = "Choose how to connect your 2 earphones",
            color = PkColors.Silver,
            fontSize = 14.sp,
        )
        Text(
            text = "100% offline · no internet permission · switch anytime",
            color = PkColors.Muted,
            fontSize = 12.sp,
        )
    }

    if (state.isActive) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = PkColors.On.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, PkColors.On),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Listen Together is currently ON",
                    color = PkColors.On,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = onRestoreNormalAudio) {
                    Text("Turn Off", color = PkColors.Ink, fontSize = 12.sp)
                }
            }
        }
    }

    Spacer(Modifier.height(4.dp))

    val normalHint = when (state.capabilities?.recommendedTier) {
        RoutingTier.NATIVE_AUDIO_SHARING -> "Detected: LE Audio / Auracast is supported on this phone."
        else -> "Best option if your phone supports Dual Audio or Auracast."
    }
    ModeChoiceCard(
        badge = "1 · START HERE · NO SETUP",
        badgeColor = PkColors.On,
        title = "Normal Way",
        description = "Uses your phone's built-in audio sharing (LE Audio / Auracast or brand Dual Audio like Samsung). Easiest setup and best audio sync.",
        hint = normalHint,
        buttonLabel = "Use Normal Way",
        buttonColor = PkColors.On,
        onClick = { onChooseMode(AppMode.NORMAL) },
    )

    val shizukuHint = when (state.shizukuStatus) {
        ShizukuStatus.READY -> "Status: Shizuku is ready — just tap Connect 2 Devices inside."
        ShizukuStatus.PERMISSION_REQUIRED -> "Status: Shizuku is running — tap Allow once inside."
        ShizukuStatus.NOT_RUNNING -> "Status: Shizuku is installed but stopped — start via ADB or Wireless Debugging."
        ShizukuStatus.NOT_INSTALLED -> "Status: Shizuku not installed yet (run install-android script or install from GitHub)."
    }
    ModeChoiceCard(
        badge = "2 · NO ROOT · SHIZUKU",
        badgeColor = PkColors.Teal,
        title = "Shizuku Way",
        description = "Uses Shizuku to ask Android to play media on 2 connected outputs at once. Try this if Normal Way only plays in 1 earphone.",
        hint = shizukuHint,
        buttonLabel = "Use Shizuku Way",
        buttonColor = PkColors.Teal,
        onClick = { onChooseMode(AppMode.SHIZUKU) },
    )
}

@Composable
private fun ModeChoiceCard(
    badge: String,
    badgeColor: Color,
    title: String,
    description: String,
    hint: String,
    buttonLabel: String,
    buttonColor: Color,
    onClick: () -> Unit,
) {
    PkCard(title = badge, accent = badgeColor) {
        Text(
            text = title,
            color = PkColors.Ink,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = description,
            color = PkColors.Silver,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = hint,
            color = PkColors.Muted,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = buttonColor,
                contentColor = PkColors.Sidebar,
            ),
        ) {
            Text(
                text = buttonLabel,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun NormalModeContent(
    state: MainUiState,
    onSwitchMode: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSwitchToShizuku: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onRestoreNormalAudio: () -> Unit,
    onSetMasterVolume: (Int) -> Unit,
    onPlayTestTone: () -> Unit,
    onOpenOutputSwitcher: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onRefresh: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    ModeHeader(
        subtitle = "Normal Way · built-in audio sharing",
        onSwitchMode = onSwitchMode,
        onOpenDiagnostics = onOpenDiagnostics,
    )
    StatusBanner(state, onDismissBanner)

    if (state.isActive) {
        PkCard(title = "SHIZUKU ROUTING ACTIVE", accent = PkColors.On) {
            Text(
                text = "A previous Shizuku Way session is still active.",
                color = PkColors.Silver,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onRestoreNormalAudio,
                border = BorderStroke(1.dp, PkColors.On),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.On),
            ) {
                Text("Restore Normal Audio", fontSize = 12.sp)
            }
        }
    }

    if (!state.hasBluetoothPermission) {
        BluetoothPermissionCard(onRequestBluetoothPermission)
    }

    if (state.hasStandbyDualA2dpLimit) {
        StandbyDualA2dpWarningCard(state)
    }

    val caps = state.capabilities
    val primaryLabel = if (caps?.hasSystemOutputSwitcher == true) {
        "Open Audio Output Switcher"
    } else {
        "Open Bluetooth Settings"
    }
    PkCard(
        title = caps?.recommendedTier?.badge ?: "NORMAL WAY",
        accent = if (caps?.recommendedTier == RoutingTier.NATIVE_AUDIO_SHARING) PkColors.On else PkColors.Silver,
    ) {
        Text(
            text = if (caps?.leAudioBroadcastSupported == true) {
                "Built-in Audio Sharing Supported"
            } else {
                "Use Your Phone's Built-In Switcher"
            },
            color = PkColors.Ink,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = caps?.summary
                ?: "Pair both earphones in Bluetooth Settings, then open the Audio Output Switcher to select both if your phone supports Dual Audio or Auracast.",
            color = PkColors.Silver,
            fontSize = 13.sp,
        )
        if (caps != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${caps.manufacturer} ${caps.model} · Android ${caps.androidRelease} · ${caps.connectedBluetoothSinks} BT connected",
                color = PkColors.Muted,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onOpenOutputSwitcher,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = PkColors.On,
                contentColor = PkColors.Sidebar,
            ),
        ) {
            Text(
                text = primaryLabel,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onOpenBluetoothSettings,
                border = BorderStroke(1.dp, PkColors.Rule),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Silver),
            ) {
                Text("Pair / Manage BT", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onPlayTestTone,
                border = BorderStroke(1.dp, if (state.isTestingTone) PkColors.On else PkColors.Rule),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (state.isTestingTone) PkColors.On else PkColors.Ink,
                ),
            ) {
                Text(if (state.isTestingTone) "Stop Tone" else "Test Tone", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onRefresh,
                border = BorderStroke(1.dp, PkColors.Rule),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Silver),
            ) {
                Text("Refresh", fontSize = 12.sp)
            }
        }
    }

    MasterVolumeCard(state, onSetMasterVolume)

    PkCard(title = "CONNECTED OUTPUTS") {
        if (state.outputs.isEmpty()) {
            Text("No audio outputs detected.", color = PkColors.Muted, fontSize = 13.sp)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.outputs.forEach { dev ->
                    Text(
                        text = "• ${dev.displayName} (${dev.category.label})",
                        color = PkColors.Silver,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }

    PkCard(title = "ONLY HEARING 1 EARPHONE?", accent = PkColors.Teal) {
        Text(
            text = "If your phone disconnects the first earphone when you connect the second, try Shizuku Way (no root).",
            color = PkColors.Silver,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onSwitchToShizuku,
            border = BorderStroke(1.dp, PkColors.Teal),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Teal),
        ) {
            Text("Switch to Shizuku Way", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ShizukuModeContent(
    state: MainUiState,
    onSwitchMode: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSwitchToNormal: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onToggleListenTogether: () -> Unit,
    onRestoreNormalAudio: () -> Unit,
    onToggleDevice: (String) -> Unit,
    onSetMasterVolume: (Int) -> Unit,
    onPlayTestTone: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onRefresh: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    ModeHeader(
        subtitle = "Shizuku Way · no-root combined routing",
        onSwitchMode = onSwitchMode,
        onOpenDiagnostics = onOpenDiagnostics,
    )
    StatusBanner(state, onDismissBanner)

    if (!state.hasBluetoothPermission) {
        BluetoothPermissionCard(onRequestBluetoothPermission)
    }

    if (state.hasStandbyDualA2dpLimit) {
        StandbyDualA2dpWarningCard(state)
    }

    // One-tap main action card
    PkCard(
        title = "CONNECT 2 DEVICES",
        accent = if (state.isActive || state.canToggleListenTogether) PkColors.On else PkColors.Teal,
    ) {
        val statusLine = when {
            state.isActive -> "Active: ${state.selectedDevices.joinToString(" + ") { it.displayName }}"
            state.shizukuStatus != ShizukuStatus.READY -> state.shizukuStatus.label
            state.selectedDevices.size >= 2 -> "Ready: ${state.selectedDevices.joinToString(" + ") { it.displayName }}"
            else -> "Connect 2 earphones in Bluetooth Settings (auto-selected when ready)."
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(if (state.isActive) PkColors.On else PkColors.Muted),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (state.isActive) "ON · ${state.selectedDevices.size} outputs" else "OFF",
                color = if (state.isActive) PkColors.On else PkColors.Silver,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(text = statusLine, color = PkColors.Ink, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onToggleListenTogether,
            enabled = state.canToggleListenTogether,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isActive) PkColors.Error else PkColors.On,
                contentColor = PkColors.Sidebar,
                disabledContainerColor = PkColors.Rule,
                disabledContentColor = PkColors.Muted,
            ),
        ) {
            Text(
                text = when {
                    state.isBusy -> "Working…"
                    state.isActive -> "Disconnect (Normal Audio)"
                    else -> "Connect 2 Devices"
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onPlayTestTone,
                border = BorderStroke(1.dp, if (state.isTestingTone) PkColors.On else PkColors.Rule),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (state.isTestingTone) PkColors.On else PkColors.Ink,
                ),
            ) {
                Text(if (state.isTestingTone) "Stop Tone" else "Test Tone", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onRestoreNormalAudio,
                border = BorderStroke(1.dp, PkColors.Rule),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Silver),
            ) {
                Text("Restore Normal", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onRefresh,
                border = BorderStroke(1.dp, PkColors.Rule),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Silver),
            ) {
                Text("Refresh", fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Uses Android's built-in DuplicatingThread. No per-device delay slider — Bluetooth lags USB/wired by ~150–300 ms.",
            color = PkColors.Muted,
            fontSize = 11.sp,
        )
    }

    // Guided Shizuku setup card when not ready
    if (state.shizukuStatus != ShizukuStatus.READY) {
        PkCard(title = "SHIZUKU SETUP", accent = PkColors.Teal) {
            Text(
                text = when (state.shizukuStatus) {
                    ShizukuStatus.NOT_INSTALLED -> "1. Run scripts\\install-android.bat --with-shizuku (or install Shizuku from GitHub: RikkaApps/Shizuku)."
                    ShizukuStatus.NOT_RUNNING -> "1. Start Shizuku by re-running scripts\\install-android.bat, or open Shizuku → Start via Wireless Debugging."
                    ShizukuStatus.PERMISSION_REQUIRED -> "Almost done! Tap Grant Shizuku Permission and choose Allow once."
                    ShizukuStatus.READY -> ""
                },
                color = PkColors.Silver,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Note: Android stops Shizuku on reboot, so restart it after rebooting your phone.",
                color = PkColors.Muted,
                fontSize = 11.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state.shizukuStatus) {
                    ShizukuStatus.PERMISSION_REQUIRED -> Button(
                        onClick = onRequestShizukuPermission,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PkColors.On,
                            contentColor = PkColors.Sidebar,
                        ),
                    ) {
                        Text("Grant Shizuku Permission", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    ShizukuStatus.NOT_RUNNING -> Button(
                        onClick = onOpenShizukuApp,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PkColors.Teal,
                            contentColor = PkColors.Sidebar,
                        ),
                    ) {
                        Text("Open Shizuku", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    else -> Unit
                }
                OutlinedButton(
                    onClick = onOpenDeveloperOptions,
                    border = BorderStroke(1.dp, PkColors.Rule),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Silver),
                ) {
                    Text("Developer Options", fontSize = 12.sp)
                }
            }
        }
    }

    MasterVolumeCard(state, onSetMasterVolume)

    PkCard(title = "OUTPUTS (AUTO-PICKS 2 BLUETOOTH)") {
        if (state.outputs.isEmpty()) {
            Text(
                text = "No selectable audio outputs detected.",
                color = PkColors.Muted,
                fontSize = 13.sp,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.outputs.forEach { device ->
                    OutputDeviceRow(
                        device = device,
                        selected = device.key in state.selectedKeys,
                        enabled = !state.isActive,
                        onClick = { onToggleDevice(device.key) },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onOpenBluetoothSettings,
            border = BorderStroke(1.dp, PkColors.Rule),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Silver),
        ) {
            Text("Pair / Manage Bluetooth Devices", fontSize = 12.sp)
        }
    }

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(onClick = onSwitchToNormal) {
            Text("Switch to Normal Way", color = PkColors.Silver, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ModeHeader(
    subtitle: String,
    onSwitchMode: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "PK AUDIO ROUTER",
                color = PkColors.Ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Text(text = subtitle, color = PkColors.Muted, fontSize = 11.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = onSwitchMode,
                border = BorderStroke(1.dp, PkColors.Rule),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Silver),
            ) {
                Text("Mode", fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = onOpenDiagnostics,
                border = BorderStroke(1.dp, PkColors.Rule),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Silver),
            ) {
                Text("Diag", fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun StatusBanner(
    state: MainUiState,
    onDismissBanner: () -> Unit,
) {
    state.bannerMessage?.let { msg ->
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (state.bannerIsError) PkColors.Error.copy(alpha = 0.14f) else PkColors.On.copy(alpha = 0.14f),
            border = BorderStroke(
                1.dp,
                if (state.bannerIsError) PkColors.Error else PkColors.On,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = msg,
                    color = PkColors.Ink,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismissBanner) {
                    Text("OK", color = PkColors.Silver, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun StandbyDualA2dpWarningCard(state: MainUiState) {
    val activeBt = state.outputs.filter { it.isBluetooth }.joinToString(", ") { it.displayName }
        .ifBlank { "none" }
    PkCard(title = "PHONE DUAL-A2DP LIMIT DETECTED", accent = PkColors.Error) {
        Text(
            text = "${state.btA2dpConnectedNames.size} Bluetooth headsets are connected (${state.btA2dpConnectedNames.joinToString(", ")}), but Android only exposes 1 to audio ($activeBt).",
            color = PkColors.Ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "This phone keeps the second classic Bluetooth headset on standby for fast switching and does not stream to 2 classic A2DP headsets at once (even with Shizuku).",
            color = PkColors.Silver,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "What works right now: Bluetooth + Phone Speaker, Bluetooth + USB-C/wired headphones, a dual-BT USB-C transmitter dongle, or PK AUDIO ROUTER on Windows/Linux.",
            color = PkColors.Muted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun BluetoothPermissionCard(onRequestBluetoothPermission: () -> Unit) {
    PkCard(title = "BLUETOOTH PERMISSION") {
        Text(
            text = "Allow Nearby Devices (BLUETOOTH_CONNECT) so PK AUDIO ROUTER can see your paired earphones and check LE Audio support.",
            color = PkColors.Silver,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onRequestBluetoothPermission,
            colors = ButtonDefaults.buttonColors(
                containerColor = PkColors.On,
                contentColor = PkColors.Sidebar,
            ),
        ) {
            Text("Allow Bluetooth", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun MasterVolumeCard(
    state: MainUiState,
    onSetMasterVolume: (Int) -> Unit,
) {
    PkCard(title = "MASTER VOLUME SYNC") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Media Stream (STREAM_MUSIC)",
                color = PkColors.Silver,
                fontSize = 13.sp,
            )
            Text(
                text = "${state.masterVolume.percent}%",
                color = PkColors.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = state.masterVolume.percent.toFloat(),
            onValueChange = { onSetMasterVolume(it.toInt()) },
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(
                thumbColor = PkColors.Ink,
                activeTrackColor = PkColors.On,
                inactiveTrackColor = PkColors.Sidebar,
            ),
        )
        Text(
            text = "Follows your phone volume keys. Loudness may still differ across different earphone models.",
            color = PkColors.Muted,
            fontSize = 12.sp,
        )
        if (state.hasVolumeBehaviorMismatch) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Warning: selected outputs use different volume behaviors (e.g. AVRCP Absolute vs Variable), so loudness steps may not match.",
                color = PkColors.Error,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun FooterCredits() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "v1.0.0 · GPL-3.0 · 100% offline (no INTERNET permission)",
            color = PkColors.Muted,
            fontSize = 11.sp,
        )
        Text(
            text = "Credits: xTudoS/dual-audio · CocoCopi/dualaudio · Shizuku",
            color = PkColors.Muted,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun PkCard(
    title: String,
    accent: Color = PkColors.Silver,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = PkColors.Panel),
        border = BorderStroke(1.dp, PkColors.Rule),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.4.sp,
            )
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun OutputDeviceRow(
    device: OutputDevice,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = if (selected) PkColors.On else PkColors.Rule
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (selected) PkColors.Panel2 else PkColors.Sidebar,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = if (enabled) { _ -> onClick() } else null,
                enabled = enabled,
                colors = CheckboxDefaults.colors(
                    checkedColor = PkColors.On,
                    checkmarkColor = PkColors.Sidebar,
                    uncheckedColor = PkColors.Rule,
                ),
            )
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.displayName,
                    color = PkColors.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                val details = buildString {
                    append(device.category.label)
                    if (device.address.isNotBlank() && device.address != "0") {
                        append(" · ")
                        append(device.maskedAddress())
                    }
                    if (device.volumeBehavior.code >= 0) {
                        append(" · ")
                        append(device.volumeBehavior.label)
                    }
                }
                Text(text = details, color = PkColors.Muted, fontSize = 11.sp)
            }
        }
    }
}
