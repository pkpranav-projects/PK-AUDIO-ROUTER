package com.pkpranav.pkaudiorouter.routing

import com.pkpranav.pkaudiorouter.audio.OutputDevice

/**
 * Pure Kotlin selection rules (unit-tested on JVM without an Android device).
 */
object SelectionRules {
    const val MAX_SELECTED = 2

    fun toggleSelection(current: Set<String>, toggledKey: String): Set<String> {
        if (toggledKey in current) return current - toggledKey
        return if (current.size >= MAX_SELECTED) {
            (current.drop(1) + toggledKey).toSet()
        } else {
            current + toggledKey
        }
    }

    fun pruneMissing(current: Set<String>, available: List<OutputDevice>): Set<String> {
        val present = available.map { it.key }.toSet()
        return current.intersect(present)
    }

    fun autoSelectPair(current: Set<String>, available: List<OutputDevice>): Set<String> {
        val kept = pruneMissing(current, available)
        if (kept.size >= 2) return kept
        val bt = available.filter { it.isBluetooth }.map { it.key }
        if (bt.size >= 2) return bt.take(2).toSet()
        return kept
    }
}
