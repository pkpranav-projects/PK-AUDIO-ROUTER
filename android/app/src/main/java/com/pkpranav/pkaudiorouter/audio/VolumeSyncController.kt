package com.pkpranav.pkaudiorouter.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.roundToInt

data class MasterVolumeState(
    val index: Int,
    val maxIndex: Int,
    val percent: Int,
)

class VolumeSyncController(private val context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)

    fun current(): MasterVolumeState {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val idx = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        val pct = ((idx.toFloat() / max.toFloat()) * 100f).roundToInt()
        return MasterVolumeState(index = idx, maxIndex = max, percent = pct)
    }

    fun setPercent(percent: Int) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val targetIndex = ((percent.coerceIn(0, 100) / 100f) * max).roundToInt().coerceIn(0, max)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0)
    }

    fun observe(): Flow<MasterVolumeState> = callbackFlow {
        trySend(current())
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                    trySend(current())
                }
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        awaitClose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
}
