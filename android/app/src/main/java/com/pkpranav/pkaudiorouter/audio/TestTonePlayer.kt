package com.pkpranav.pkaudiorouter.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Plays a safe, short (-12 dBFS) stereo click burst so users can verify both earphones receive
 * audio and inspect perceived latency/loudness difference.
 */
object TestTonePlayer {
    private const val SAMPLE_RATE = 48_000
    private const val PEAK = 0.251 // approx -12 dBFS

    suspend fun playPulse(durationMs: Int = 2500) = withContext(Dispatchers.Default) {
        val totalFrames = (SAMPLE_RATE * durationMs) / 1000
        val periodFrames = SAMPLE_RATE / 2 // 2 pulses/second
        val burstFrames = SAMPLE_RATE / 40 // 25 ms tone burst
        val fadeFrames = SAMPLE_RATE / 200 // 5 ms ramp

        val pcm = ShortArray(totalFrames * 2)
        for (i in 0 until totalFrames) {
            val pos = i % periodFrames
            val sample = if (pos < burstFrames) {
                val env = when {
                    pos < fadeFrames -> pos.toDouble() / fadeFrames
                    pos > burstFrames - fadeFrames -> (burstFrames - pos).toDouble() / fadeFrames
                    else -> 1.0
                }
                val freq = if ((i / periodFrames) % 2 == 0) 880.0 else 660.0
                (sin(2.0 * PI * freq * i / SAMPLE_RATE) * PEAK * env * Short.MAX_VALUE)
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            } else {
                0
            }
            // Stereo identical L+R so both earphones get the same signal.
            pcm[i * 2] = sample
            pcm[i * 2 + 1] = sample
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()

        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            var waited = 0
            while (waited < durationMs + 100 && isActive) {
                val step = min(50, durationMs + 100 - waited)
                kotlinx.coroutines.delay(step.toLong())
                waited += step
            }
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}
