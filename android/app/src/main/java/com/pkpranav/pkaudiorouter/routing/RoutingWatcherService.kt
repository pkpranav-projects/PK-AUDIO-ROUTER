package com.pkpranav.pkaudiorouter.routing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.pkpranav.pkaudiorouter.MainActivity
import com.pkpranav.pkaudiorouter.R
import com.pkpranav.pkaudiorouter.audio.AudioDeviceScanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Foreground watcher active ONLY while Listen Together (Shizuku combined routing) is turned ON.
 * Stops cleanly and calls removePreferredDevicesForStrategy() whenever stopped or when a paired
 * output disconnects, ensuring zero idle battery drain and no stuck audio routing.
 */
class RoutingWatcherService : Service() {
    private var strategyId: Int? = null
    private var activeKeys: Set<String> = emptySet()
    private var audioManager: AudioManager? = null
    private var scanner: AudioDeviceScanner? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            val remainingKeys = scanner?.currentOutputs()?.map { it.key }?.toSet().orEmpty()
            val stillPresent = activeKeys.intersect(remainingKeys)
            if (stillPresent.size < 2) {
                restoreAndStop("A routed output disconnected — normal audio restored.")
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        scanner = AudioDeviceScanner(this)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                restoreAndStop("Listen Together stopped.")
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val sid = intent.getIntExtra(EXTRA_STRATEGY_ID, Int.MIN_VALUE)
                val keys = intent.getStringArrayListExtra(EXTRA_DEVICE_KEYS).orEmpty()
                val labels = intent.getStringExtra(EXTRA_DEVICE_LABELS).orEmpty()
                if (sid == Int.MIN_VALUE || keys.size < 2) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                strategyId = sid
                activeKeys = keys.toSet()
                val notification = buildNotification(labels)
                val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                }
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
                audioManager?.registerAudioDeviceCallback(
                    deviceCallback,
                    Handler(Looper.getMainLooper()),
                )
                _activeState.value = WatcherState(
                    active = true,
                    strategyId = sid,
                    routedKeys = activeKeys,
                    labels = labels,
                    statusMessage = "Streaming to $labels",
                )
            }
        }
        return START_NOT_STICKY
    }

    private fun restoreAndStop(reason: String) {
        val sid = strategyId
        if (sid != null) {
            AudioServiceBridge.restoreDefaultRouting(sid)
        }
        runCatching { audioManager?.unregisterAudioDeviceCallback(deviceCallback) }
        _activeState.value = WatcherState(active = false, statusMessage = reason)
        strategyId = null
        activeKeys = emptySet()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        val sid = strategyId
        if (sid != null) {
            AudioServiceBridge.restoreDefaultRouting(sid)
            strategyId = null
        }
        runCatching { audioManager?.unregisterAudioDeviceCallback(deviceCallback) }
        if (_activeState.value.active) {
            _activeState.value = WatcherState(active = false, statusMessage = "Normal audio restored.")
        }
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Listen Together",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shown only while dual audio routing is active."
            setShowBadge(false)
        }
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(labels: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RoutingWatcherService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Listen Together active")
            .setContentText(labels.ifBlank { "Routing to 2 outputs" })
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    data class WatcherState(
        val active: Boolean = false,
        val strategyId: Int? = null,
        val routedKeys: Set<String> = emptySet(),
        val labels: String = "",
        val statusMessage: String? = null,
    )

    companion object {
        private const val CHANNEL_ID = "pk_audio_router_active"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.pkpranav.pkaudiorouter.action.START"
        const val ACTION_STOP = "com.pkpranav.pkaudiorouter.action.STOP"
        const val EXTRA_STRATEGY_ID = "strategy_id"
        const val EXTRA_DEVICE_KEYS = "device_keys"
        const val EXTRA_DEVICE_LABELS = "device_labels"

        private val _activeState = MutableStateFlow(WatcherState())
        val activeState: StateFlow<WatcherState> = _activeState.asStateFlow()

        fun start(context: Context, strategyId: Int, keys: List<String>, labels: String) {
            val intent = Intent(context, RoutingWatcherService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_STRATEGY_ID, strategyId)
                putStringArrayListExtra(EXTRA_DEVICE_KEYS, ArrayList(keys))
                putExtra(EXTRA_DEVICE_LABELS, labels)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, RoutingWatcherService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
