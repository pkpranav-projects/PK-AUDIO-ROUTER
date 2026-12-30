package com.pkpranav.pkaudiorouter.routing

import android.media.AudioAttributes
import android.media.AudioManager
import android.util.Log

/**
 * Dynamically resolves the integer ID of the AudioProductStrategy serving USAGE_MEDIA.
 * Never hardcode strategy IDs (e.g., 0 is STRATEGY_PHONE on many Android 16 builds, while
 * STRATEGY_MEDIA is 5).
 */
object StrategyResolver {
    private const val TAG = "PKAudioRouter"

    fun resolveMediaStrategyId(): Result<Int> = runCatching {
        val mediaAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val errors = mutableListOf<String>()

        // Path 1: AudioManager.getAudioProductStrategies()
        runCatching {
            val method = AudioManager::class.java.getMethod("getAudioProductStrategies")
            val strategies = method.invoke(null) as? List<*>
            findMatchingId(strategies, mediaAttrs)?.let { return@runCatching it }
            error("Returned null or no matching strategy")
        }.onFailure { err ->
            val root = unwrap(err)
            errors += "AudioManager: ${root.javaClass.simpleName}: ${root.message}"
            Log.w(TAG, "AudioManager.getAudioProductStrategies failed", root)
        }

        // Path 2: AudioProductStrategy.getAudioProductStrategies()
        runCatching {
            val cls = Class.forName("android.media.audiopolicy.AudioProductStrategy")
            val method = cls.getMethod("getAudioProductStrategies")
            val strategies = method.invoke(null) as? List<*>
            findMatchingId(strategies, mediaAttrs)?.let { return@runCatching it }
            error("Returned null or no matching strategy")
        }.onFailure { err ->
            val root = unwrap(err)
            errors += "AudioProductStrategy: ${root.javaClass.simpleName}: ${root.message}"
            Log.w(TAG, "AudioProductStrategy.getAudioProductStrategies failed", root)
        }

        error(errors.joinToString(" | ").ifBlank { "No AudioProductStrategy matched USAGE_MEDIA" })
    }

    /**
     * Parses STRATEGY_MEDIA id from `dumpsys media.audio_policy` (works under shell UID 2000).
     */
    internal fun parseDumpsysMediaStrategyId(dumpsysOutput: String): Int? {
        val regex = Regex("""-STRATEGY_MEDIA\s*\(id:\s*(\d+)\)""")
        return regex.find(dumpsysOutput)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun findMatchingId(strategies: List<*>?, mediaAttrs: AudioAttributes): Int? {
        if (strategies.isNullOrEmpty()) return null
        for (strategy in strategies) {
            strategy ?: continue
            val supportsMethod = strategy.javaClass.getMethod(
                "supportsAudioAttributes",
                AudioAttributes::class.java,
            )
            val supports = supportsMethod.invoke(strategy, mediaAttrs) as? Boolean ?: false
            if (supports) {
                val idMethod = strategy.javaClass.getMethod("getId")
                return idMethod.invoke(strategy) as? Int
            }
        }
        return null
    }

    internal fun unwrap(err: Throwable): Throwable {
        var cur = err
        while (cur.cause != null && cur.cause !== cur) {
            cur = cur.cause!!
        }
        return cur
    }
}
