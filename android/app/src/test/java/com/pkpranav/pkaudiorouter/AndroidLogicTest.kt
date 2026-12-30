package com.pkpranav.pkaudiorouter

import com.pkpranav.pkaudiorouter.audio.AppMode
import com.pkpranav.pkaudiorouter.audio.CapabilityChecker
import com.pkpranav.pkaudiorouter.audio.DeviceCapabilities
import com.pkpranav.pkaudiorouter.audio.OutputCategory
import com.pkpranav.pkaudiorouter.audio.OutputDevice
import com.pkpranav.pkaudiorouter.audio.RoutingTier
import com.pkpranav.pkaudiorouter.audio.ShizukuStatus
import com.pkpranav.pkaudiorouter.audio.VolumeBehavior
import com.pkpranav.pkaudiorouter.routing.SelectionRules
import com.pkpranav.pkaudiorouter.routing.StrategyResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidLogicTest {
    private fun bt(id: String, name: String) = OutputDevice(
        key = "8|$id",
        type = 8,
        address = id,
        displayName = name,
        category = OutputCategory.BLUETOOTH_A2DP,
    )

    private fun speaker() = OutputDevice(
        key = "2|",
        type = 2,
        address = "",
        displayName = "Phone Speaker",
        category = OutputCategory.SPEAKER,
    )

    @Test
    fun selection_caps_at_two_and_toggles_cleanly() {
        val s1 = SelectionRules.toggleSelection(emptySet(), "a")
        assertEquals(setOf("a"), s1)
        val s2 = SelectionRules.toggleSelection(s1, "b")
        assertEquals(setOf("a", "b"), s2)
        val s3 = SelectionRules.toggleSelection(s2, "c")
        assertEquals(setOf("b", "c"), s3)
        val s4 = SelectionRules.toggleSelection(s3, "b")
        assertEquals(setOf("c"), s4)
    }

    @Test
    fun auto_select_prefers_two_connected_bluetooth_devices() {
        val outputs = listOf(bt("AA:BB:CC:11:22:33", "Buds 1"), bt("AA:BB:CC:44:55:66", "Buds 2"), speaker())
        val selected = SelectionRules.autoSelectPair(emptySet(), outputs)
        assertEquals(setOf("8|AA:BB:CC:11:22:33", "8|AA:BB:CC:44:55:66"), selected)
    }

    @Test
    fun capability_checker_recommends_expected_tiers() {
        val (t1, _) = CapabilityChecker.recommendTier(
            leBroadcastSupported = false,
            connectedBluetoothSinks = 2,
            totalOutputs = 3,
            shizukuStatus = ShizukuStatus.READY,
        )
        assertEquals(RoutingTier.SHIZUKU_COMBINED, t1)

        val (t2, _) = CapabilityChecker.recommendTier(
            leBroadcastSupported = true,
            connectedBluetoothSinks = 1,
            totalOutputs = 2,
            shizukuStatus = ShizukuStatus.NOT_INSTALLED,
        )
        assertEquals(RoutingTier.NATIVE_AUDIO_SHARING, t2)

        val (t3, _) = CapabilityChecker.recommendTier(
            leBroadcastSupported = false,
            connectedBluetoothSinks = 1,
            totalOutputs = 2,
            shizukuStatus = ShizukuStatus.NOT_INSTALLED,
        )
        assertEquals(RoutingTier.HARDWARE_LIMITED, t3)
    }

    @Test
    fun masked_address_hides_oui_bytes() {
        val d = bt("AA:BB:CC:11:22:33", "Headset")
        assertEquals("XX:XX:XX:11:22:33", d.maskedAddress())
        assertFalse(d.maskedAddress().contains("AA:BB:CC"))
    }

    @Test
    fun volume_behavior_maps_aosp_codes() {
        assertEquals(VolumeBehavior.VARIABLE, VolumeBehavior.fromCode(0))
        assertEquals(VolumeBehavior.ABSOLUTE, VolumeBehavior.fromCode(3))
        assertEquals(VolumeBehavior.UNKNOWN, VolumeBehavior.fromCode(99))
    }

    @Test
    fun diagnostics_report_masks_bluetooth_addresses() {
        val dev = bt("AA:BB:CC:11:22:33", "Sony WH-CH720N")
        val caps = DeviceCapabilities(
            manufacturer = "Google",
            model = "Pixel 9",
            androidRelease = "16",
            sdkInt = 36,
            hasSystemOutputSwitcher = true,
            leAudioSupported = true,
            leAudioBroadcastSupported = true,
            connectedBluetoothSinks = 1,
            totalOutputs = 2,
            shizukuStatus = ShizukuStatus.READY,
            recommendedTier = RoutingTier.NATIVE_AUDIO_SHARING,
            summary = "Ready",
        )
        val report = caps.toDiagnosticsReport(listOf(dev), strategyId = 1, activeRouting = false, lastError = null)
        assertTrue(report.contains("XX:XX:XX:11:22:33"))
        assertFalse(report.contains("AA:BB:CC:11:22:33"))
        assertTrue(report.contains("Resolved USAGE_MEDIA strategy ID: 1"))
    }

    @Test
    fun app_mode_parses_persisted_keys_safely() {
        assertEquals(AppMode.UNSET, AppMode.fromKey(null))
        assertEquals(AppMode.UNSET, AppMode.fromKey("unknown"))
        assertEquals(AppMode.NORMAL, AppMode.fromKey("normal"))
        assertEquals(AppMode.SHIZUKU, AppMode.fromKey("shizuku"))
    }

    @Test
    fun dumpsys_strategy_parser_finds_media_strategy_id() {
        val sample = """
            Product Strategies dump:
              -STRATEGY_PHONE (id: 0)
              -STRATEGY_SONIFICATION (id: 1)
              -STRATEGY_MEDIA (id: 5)
              -STRATEGY_DTMF (id: 6)
        """.trimIndent()
        assertEquals(5, StrategyResolver.parseDumpsysMediaStrategyId(sample))
        assertEquals(null, StrategyResolver.parseDumpsysMediaStrategyId("no media here"))
    }
}
