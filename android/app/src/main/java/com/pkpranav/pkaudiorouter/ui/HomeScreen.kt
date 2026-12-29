package com.pkpranav.pkaudiorouter.ui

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
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pkpranav.pkaudiorouter.audio.OutputDevice
import com.pkpranav.pkaudiorouter.audio.RoutingTier
import com.pkpranav.pkaudiorouter.audio.ShizukuStatus

@Composable
fun HomeScreen(
    state: MainUiState,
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
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "PK AUDIO ROUTER",
                        color = PkColors.Ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        text = "Android dual-output router · offline",
                        color = PkColors.Muted,
                        fontSize = 12.sp,
                    )
                }
                OutlinedButton(
                    onClick = { showDiagnostics = true },
                    border = BorderStroke(1.dp, PkColors.Rule),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Silver),
                ) {
                    Text("Diagnostics", fontSize = 12.sp)
                }
            }

            // Status banner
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

            // Runtime Bluetooth permission card
            if (!state.hasBluetoothPermission) {
                PkCard(title = "BLUETOOTH PERMISSION") {
                    Text(
                        text = "Allow Nearby Devices (BLUETOOTH_CONNECT) so PK AUDIO ROUTER can list your paired earphones and check LE Audio support.",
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

            // Capability Tier card (Tier 1 native / Auracast)
            state.capabilities?.let { caps ->
                val badgeColor = when (caps.recommendedTier) {
                    RoutingTier.NATIVE_AUDIO_SHARING -> PkColors.On
                    RoutingTier.SHIZUKU_COMBINED -> PkColors.Teal
                    RoutingTier.HARDWARE_LIMITED -> PkColors.Muted
                }
                PkCard(title = caps.recommendedTier.badge, accent = badgeColor) {
                    Text(
                        text = caps.recommendedTier.title,
                        color = PkColors.Ink,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(text = caps.summary, color = PkColors.Silver, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${caps.manufacturer} ${caps.model} · Android ${caps.androidRelease} (API ${caps.sdkInt}) · ${caps.connectedBluetoothSinks} BT connected",
                        color = PkColors.Muted,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenOutputSwitcher,
                            border = BorderStroke(1.dp, PkColors.Silver),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = PkColors.Ink),
                        ) {
                            Text(
                                if (caps.hasSystemOutputSwitcher) "System Audio Switcher" else "Bluetooth Settings",
                                fontSize = 12.sp,
                            )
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
            }

            // Listen Together Deck
            PkCard(title = "LISTEN TOGETHER") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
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
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Button(
                        onClick = onToggleListenTogether,
                        enabled = state.canToggleListenTogether,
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
                                state.isActive -> "Turn Off"
                                else -> "Turn On"
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Uses Tier 2 Shizuku combined routing (AudioFlinger DuplicatingThread). No built-in per-device delay slider — Bluetooth lags USB/wired by ~150–300 ms.",
                    color = PkColors.Muted,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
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
                        Text("Restore Normal Audio", fontSize = 12.sp)
                    }
                }
            }

            // Master Volume card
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

            // Connected Outputs card
            PkCard(title = "OUTPUTS (SELECT 2)") {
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

            // Shizuku status card
            PkCard(
                title = "TIER 2 · SHIZUKU (NO ROOT)",
                accent = if (state.shizukuStatus == ShizukuStatus.READY) PkColors.On else PkColors.Muted,
            ) {
                Text(
                    text = state.shizukuStatus.label,
                    color = if (state.shizukuStatus == ShizukuStatus.READY) PkColors.On else PkColors.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Shizuku grants shell-level MODIFY_AUDIO_ROUTING without root. After each reboot, restart Shizuku via Wireless Debugging in Developer Options.",
                    color = PkColors.Muted,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (state.shizukuStatus) {
                        ShizukuStatus.PERMISSION_REQUIRED -> {
                            Button(
                                onClick = onRequestShizukuPermission,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PkColors.On,
                                    contentColor = PkColors.Sidebar,
                                ),
                            ) {
                                Text("Grant Shizuku", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        ShizukuStatus.NOT_RUNNING -> {
                            Button(
                                onClick = onOpenShizukuApp,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PkColors.Teal,
                                    contentColor = PkColors.Sidebar,
                                ),
                            ) {
                                Text("Open Shizuku", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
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

            // Footer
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
private fun PkCard(
    title: String,
    accent: androidx.compose.ui.graphics.Color = PkColors.Silver,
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
