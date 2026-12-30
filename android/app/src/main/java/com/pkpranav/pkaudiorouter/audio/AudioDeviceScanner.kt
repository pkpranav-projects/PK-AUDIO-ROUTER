package com.pkpranav.pkaudiorouter.audio

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class AudioDeviceScanner(private val context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    /**
     * Queries connected classic A2DP devices straight from BluetoothA2dp profile proxy.
     * On many phones (including Motorola Android 16), multiple A2DP devices can show as
     * Connected here while AudioPolicyManager only exposes 1 active device to AudioManager.
     */
    @SuppressLint("MissingPermission")
    suspend fun connectedBluetoothA2dpNames(): List<String> {
        val granted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.BLUETOOTH_CONNECT,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return emptyList()
        val adapter = bluetoothManager?.adapter ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()

        return suspendCancellableCoroutine { cont ->
            var resumed = false
            val ok = runCatching {
                adapter.getProfileProxy(
                    context,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                            val names = runCatching {
                                proxy.connectedDevices
                                    .mapNotNull { dev -> dev.name?.trim()?.takeIf { it.isNotEmpty() } }
                                    .distinct()
                            }.getOrDefault(emptyList())
                            runCatching { adapter.closeProfileProxy(profile, proxy) }
                            if (!resumed && cont.isActive) {
                                resumed = true
                                cont.resume(names)
                            }
                        }

                        override fun onServiceDisconnected(profile: Int) {
                            if (!resumed && cont.isActive) {
                                resumed = true
                                cont.resume(emptyList())
                            }
                        }
                    },
                    BluetoothProfile.A2DP,
                )
            }.getOrDefault(false)
            if (!ok && !resumed && cont.isActive) {
                resumed = true
                cont.resume(emptyList())
            }
        }
    }

    fun currentOutputs(): List<OutputDevice> {
        val raw = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return raw
            .filter { it.isSink && isSelectableOutputType(it.type) }
            .map { info -> info.toOutputDevice() }
            .distinctBy { it.key }
            .sortedWith(
                compareBy<OutputDevice> { categoryOrder(it.category) }
                    .thenBy { it.displayName.lowercase() },
            )
    }

    fun observeOutputs(): Flow<List<OutputDevice>> = callbackFlow {
        trySend(currentOutputs())
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                trySend(currentOutputs())
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                trySend(currentOutputs())
            }
        }
        val handler = Handler(Looper.getMainLooper())
        audioManager.registerAudioDeviceCallback(callback, handler)
        awaitClose {
            audioManager.unregisterAudioDeviceCallback(callback)
        }
    }

    private fun AudioDeviceInfo.toOutputDevice(): OutputDevice {
        val cat = classifyType(type)
        val addr = address.orEmpty()
        val rawName = productName?.toString()?.trim().orEmpty()
        val fallbackName = when (cat) {
            OutputCategory.BLUETOOTH_A2DP -> "Bluetooth Headphones"
            OutputCategory.BLUETOOTH_LE_AUDIO -> "LE Audio Headphones"
            OutputCategory.USB -> "USB Audio Output"
            OutputCategory.WIRED -> "Wired Headphones"
            OutputCategory.SPEAKER -> "Phone Speaker"
            OutputCategory.OTHER -> "Audio Output ($type)"
        }
        // Ignore the phone's own model name when Android uses it on the built-in speaker.
        val name = if (cat == OutputCategory.SPEAKER && (rawName.isBlank() || rawName == Build.MODEL)) {
            fallbackName
        } else {
            rawName.ifBlank { fallbackName }
        }
        return OutputDevice(
            key = "$type|$addr",
            type = type,
            address = addr,
            displayName = name,
            category = cat,
        )
    }

    companion object {
        fun classifyType(type: Int): OutputCategory = when {
            type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> OutputCategory.BLUETOOTH_A2DP
            type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    type == AudioDeviceInfo.TYPE_BLE_BROADCAST) -> OutputCategory.BLUETOOTH_LE_AUDIO
            type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                type == AudioDeviceInfo.TYPE_USB_ACCESSORY -> OutputCategory.USB
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                type == AudioDeviceInfo.TYPE_LINE_DIGITAL ||
                type == AudioDeviceInfo.TYPE_AUX_LINE -> OutputCategory.WIRED
            type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> OutputCategory.SPEAKER
            else -> OutputCategory.OTHER
        }

        private fun isSelectableOutputType(type: Int): Boolean = when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_TELEPHONY,
            AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            -> false
            else -> true
        }

        private fun categoryOrder(category: OutputCategory): Int = when (category) {
            OutputCategory.BLUETOOTH_A2DP -> 0
            OutputCategory.BLUETOOTH_LE_AUDIO -> 1
            OutputCategory.USB -> 2
            OutputCategory.WIRED -> 3
            OutputCategory.SPEAKER -> 4
            OutputCategory.OTHER -> 5
        }
    }
}
