package com.pkpranav.pkaudiorouter.routing

import android.media.AudioAttributes
import android.media.AudioManager

/**
 * Dynamically resolves the integer ID of the AudioProductStrategy serving USAGE_MEDIA.
 * Never hardcode strategy IDs because they vary across Android versions and OEM builds.
 */
object StrategyResolver {
    fun resolveMediaStrategyId(): Result<Int> = runCatching {
        val mediaAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val method = AudioManager::class.java.getMethod("getAudioProductStrategies")
        val strategies = method.invoke(null) as? List<*>
            ?: error("AudioManager.getAudioProductStrategies() returned null or unexpected type")

        for (strategy in strategies) {
            strategy ?: continue
            val supportsMethod = strategy.javaClass.getMethod(
                "supportsAudioAttributes",
                AudioAttributes::class.java,
            )
            val supports = supportsMethod.invoke(strategy, mediaAttrs) as? Boolean ?: false
            if (supports) {
                val idMethod = strategy.javaClass.getMethod("getId")
                val id = idMethod.invoke(strategy) as? Int
                    ?: error("AudioProductStrategy.getId() did not return an Int")
                return@runCatching id
            }
        }
        error("No AudioProductStrategy matched AudioAttributes.USAGE_MEDIA")
    }
}
