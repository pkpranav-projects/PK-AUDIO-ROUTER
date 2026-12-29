package com.pkpranav.pkaudiorouter.audio

import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build

object CapabilityChecker {
    fun evaluate(
        context: Context,
        outputs: List<OutputDevice>,
        shizukuStatus: ShizukuStatus,
    ): DeviceCapabilities {
        val btManager = context.getSystemService(BluetoothManager::class.java)
        val adapter = btManager?.adapter

        val leAudioSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && adapter != null) {
            runCatching { adapter.isLeAudioSupported == BluetoothStatusCodes.FEATURE_SUPPORTED }
                .getOrDefault(false)
        } else {
            false
        }
        val leBroadcastSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && adapter != null) {
            runCatching { adapter.isLeAudioBroadcastSourceSupported == BluetoothStatusCodes.FEATURE_SUPPORTED }
                .getOrDefault(false)
        } else {
            false
        }

        val btSinks = outputs.count { it.isBluetooth }
        val hasSystemSwitcher = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

        val (tier, summary) = recommendTier(
            leBroadcastSupported = leBroadcastSupported,
            connectedBluetoothSinks = btSinks,
            totalOutputs = outputs.size,
            shizukuStatus = shizukuStatus,
        )

        return DeviceCapabilities(
            manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            model = Build.MODEL,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            hasSystemOutputSwitcher = hasSystemSwitcher,
            leAudioSupported = leAudioSupported,
            leAudioBroadcastSupported = leBroadcastSupported,
            connectedBluetoothSinks = btSinks,
            totalOutputs = outputs.size,
            shizukuStatus = shizukuStatus,
            recommendedTier = tier,
            summary = summary,
        )
    }

    internal fun recommendTier(
        leBroadcastSupported: Boolean,
        connectedBluetoothSinks: Int,
        totalOutputs: Int,
        shizukuStatus: ShizukuStatus,
    ): Pair<RoutingTier, String> = when {
        connectedBluetoothSinks >= 2 && shizukuStatus == ShizukuStatus.READY ->
            RoutingTier.SHIZUKU_COMBINED to
                "$connectedBluetoothSinks Bluetooth outputs are connected simultaneously. Select two devices and tap Listen Together."
        connectedBluetoothSinks >= 2 ->
            RoutingTier.SHIZUKU_COMBINED to
                "$connectedBluetoothSinks Bluetooth outputs are connected. Use System Audio Sharing or authorize Shizuku for combined routing."
        leBroadcastSupported ->
            RoutingTier.NATIVE_AUDIO_SHARING to
                "This phone supports LE Audio / Auracast broadcast. Open the System Audio Switcher for native dual audio with synced volume."
        totalOutputs >= 2 && shizukuStatus == ShizukuStatus.READY ->
            RoutingTier.SHIZUKU_COMBINED to
                "Only $connectedBluetoothSinks Bluetooth output is connected. Shizuku can combine any 2 connected outputs (e.g., Bluetooth + USB-C/wired/speaker)."
        else ->
            RoutingTier.HARDWARE_LIMITED to
                "Connect a second pair of earphones to test if this phone allows 2 simultaneous A2DP sinks. If it disconnects the first, use Auracast earbuds, OEM Dual Audio, or a dual-BT dongle."
    }
}
