package com.pkpranav.pkaudiorouter.audio

import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings

object OutputSwitcherLauncher {
    /**
     * Opens Android's native system output switcher on Android 14+ (API 34+), which surfaces
     * Auracast / Audio Sharing and OEM multi-output panels where supported. Falls back to
     * Bluetooth Settings on Android 12–13.
     */
    fun openSystemOutputSwitcher(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val opened = runCatching {
                MediaRouter2.getInstance(context).showSystemOutputSwitcher()
            }.getOrDefault(false)
            if (opened) return true
        }
        return openBluetoothSettings(context)
    }

    fun openBluetoothSettings(context: Context): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun openDeveloperOptions(context: Context): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
