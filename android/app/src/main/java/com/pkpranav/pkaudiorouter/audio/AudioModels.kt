package com.pkpranav.pkaudiorouter.audio

enum class AppMode(val key: String) {
    UNSET("unset"),
    NORMAL("normal"),
    SHIZUKU("shizuku");

    companion object {
        fun fromKey(key: String?): AppMode = entries.firstOrNull { it.key == key } ?: UNSET
    }
}

enum class OutputCategory(val label: String) {
    BLUETOOTH_A2DP("Bluetooth"),
    BLUETOOTH_LE_AUDIO("LE Audio"),
    USB("USB Audio"),
    WIRED("Wired"),
    SPEAKER("Speaker"),
    OTHER("Output"),
}

enum class VolumeBehavior(val code: Int, val label: String) {
    VARIABLE(0, "Variable (independent)"),
    FULL(1, "Full (hardware controls)"),
    FIXED(2, "Fixed"),
    ABSOLUTE(3, "Absolute (AVRCP synced)"),
    ABSOLUTE_MULTI_MODE(4, "Absolute (multi-mode)"),
    ABSOLUTE_ADJUST_ONLY(5, "Absolute (adjust-only)"),
    UNKNOWN(-1, "Unknown");

    companion object {
        fun fromCode(code: Int): VolumeBehavior = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

data class OutputDevice(
    val key: String,
    val type: Int,
    val address: String,
    val displayName: String,
    val category: OutputCategory,
    val volumeBehavior: VolumeBehavior = VolumeBehavior.UNKNOWN,
) {
    val isBluetooth: Boolean
        get() = category == OutputCategory.BLUETOOTH_A2DP || category == OutputCategory.BLUETOOTH_LE_AUDIO

    fun maskedAddress(): String {
        if (address.isBlank() || address == "0" || !address.contains(":")) return address.ifBlank { "none" }
        val parts = address.split(":")
        return if (parts.size == 6) {
            "XX:XX:XX:${parts[3]}:${parts[4]}:${parts[5]}"
        } else {
            "masked"
        }
    }
}

enum class RoutingTier(val title: String, val badge: String) {
    NATIVE_AUDIO_SHARING(
        title = "Native Audio Sharing Available",
        badge = "TIER 1 · NATIVE",
    ),
    SHIZUKU_COMBINED(
        title = "Combined Routing Ready",
        badge = "TIER 2 · SHIZUKU",
    ),
    HARDWARE_LIMITED(
        title = "Single Bluetooth Sink Detected",
        badge = "LIMIT DETECTED",
    ),
}

enum class ShizukuStatus(val label: String) {
    NOT_INSTALLED("Shizuku not installed"),
    NOT_RUNNING("Shizuku stopped — start via Wireless Debugging"),
    PERMISSION_REQUIRED("Shizuku running — permission needed"),
    READY("Shizuku ready (shell UID 2000)"),
}

data class DeviceCapabilities(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val hasSystemOutputSwitcher: Boolean,
    val leAudioSupported: Boolean,
    val leAudioBroadcastSupported: Boolean,
    val connectedBluetoothSinks: Int,
    val totalOutputs: Int,
    val shizukuStatus: ShizukuStatus,
    val recommendedTier: RoutingTier,
    val summary: String,
) {
    fun toDiagnosticsReport(
        devices: List<OutputDevice>,
        strategyId: Int?,
        activeRouting: Boolean,
        lastError: String?,
    ): String = buildString {
        appendLine("PK AUDIO ROUTER Android Diagnostics")
        appendLine("Device: $manufacturer $model")
        appendLine("Android: $androidRelease (API $sdkInt)")
        appendLine("Recommended tier: ${recommendedTier.badge} — ${recommendedTier.title}")
        appendLine("System output switcher (API 34+): $hasSystemOutputSwitcher")
        appendLine("LE Audio supported: $leAudioSupported")
        appendLine("LE Audio Broadcast (Auracast) source: $leAudioBroadcastSupported")
        appendLine("Connected Bluetooth sinks: $connectedBluetoothSinks")
        appendLine("Total output devices: $totalOutputs")
        appendLine("Shizuku status: ${shizukuStatus.label}")
        appendLine("Resolved USAGE_MEDIA strategy ID: ${strategyId ?: "unavailable"}")
        appendLine("Listen Together active: $activeRouting")
        if (!lastError.isNullOrBlank()) {
            appendLine("Last error: $lastError")
        }
        appendLine("Outputs:")
        if (devices.isEmpty()) {
            appendLine("  (none)")
        } else {
            devices.forEach { d ->
                appendLine(
                    "  - ${d.displayName} [${d.category.label}] type=${d.type} addr=${d.maskedAddress()} vol=${d.volumeBehavior.label}",
                )
            }
        }
    }
}

sealed interface RoutingResult {
    data class Success(val message: String) : RoutingResult
    data class Failure(val reason: String) : RoutingResult
}
