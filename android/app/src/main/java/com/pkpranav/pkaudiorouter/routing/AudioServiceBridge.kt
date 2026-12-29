package com.pkpranav.pkaudiorouter.routing

import android.content.Context
import android.os.IBinder
import com.pkpranav.pkaudiorouter.audio.OutputDevice
import com.pkpranav.pkaudiorouter.audio.RoutingResult
import com.pkpranav.pkaudiorouter.audio.VolumeBehavior
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/**
 * Guarded bridge to android.media.IAudioService via ShizukuBinderWrapper (shell UID 2000).
 * Every hidden-API call is isolated and wrapped so OEM/version differences return clean errors
 * instead of crashing the app.
 */
object AudioServiceBridge {
    private const val ROLE_OUTPUT = 2 // AudioDeviceAttributes.ROLE_OUTPUT
    private const val AUDIO_SYSTEM_SUCCESS = 0

    private fun acquireAudioService(): Any {
        val rawBinder = SystemServiceHelper.getSystemService(Context.AUDIO_SERVICE)
            ?: error("SystemServiceHelper could not obtain 'audio' service binder")
        val wrapped = ShizukuBinderWrapper(rawBinder)
        val stubClass = Class.forName("android.media.IAudioService\$Stub")
        val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
        return asInterface.invoke(null, wrapped)
            ?: error("IAudioService.Stub.asInterface returned null")
    }

    private fun createDeviceAttributes(device: OutputDevice): Any {
        val cls = Class.forName("android.media.AudioDeviceAttributes")
        val ctor = cls.getConstructor(
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            String::class.java,
        )
        return ctor.newInstance(ROLE_OUTPUT, device.type, device.address)
    }

    fun applyCombinedOutputs(
        strategyId: Int,
        devices: List<OutputDevice>,
    ): RoutingResult {
        if (devices.size < 2) {
            return RoutingResult.Failure("Select at least 2 connected output devices.")
        }
        return runCatching {
            val service = acquireAudioService()
            val attrsList = devices.map { createDeviceAttributes(it) }
            val method = service.javaClass.getMethod(
                "setPreferredDevicesForStrategy",
                Int::class.javaPrimitiveType,
                List::class.java,
            )
            val rc = method.invoke(service, strategyId, attrsList) as? Int ?: -1
            if (rc == AUDIO_SYSTEM_SUCCESS) {
                RoutingResult.Success(
                    "Combined routing active for ${devices.joinToString(" + ") { it.displayName }}",
                )
            } else {
                RoutingResult.Failure(
                    "AudioService returned status $rc. This device's audio policy may block simultaneous output for the selected pair.",
                )
            }
        }.getOrElse { err ->
            val root = err.cause ?: err
            RoutingResult.Failure(
                "Could not apply combined routing: ${root.javaClass.simpleName}: ${root.message.orEmpty()}",
            )
        }
    }

    fun restoreDefaultRouting(strategyId: Int): RoutingResult = runCatching {
        val service = acquireAudioService()
        val method = service.javaClass.getMethod(
            "removePreferredDevicesForStrategy",
            Int::class.javaPrimitiveType,
        )
        val rc = method.invoke(service, strategyId) as? Int ?: -1
        if (rc == AUDIO_SYSTEM_SUCCESS) {
            RoutingResult.Success("Normal single-output audio routing restored.")
        } else {
            RoutingResult.Failure("Could not clear preferred strategy devices (status $rc).")
        }
    }.getOrElse { err ->
        val root = err.cause ?: err
        RoutingResult.Failure(
            "Restore failed: ${root.javaClass.simpleName}: ${root.message.orEmpty()}",
        )
    }

    fun queryVolumeBehavior(device: OutputDevice): VolumeBehavior = runCatching {
        val service = acquireAudioService()
        val attrs = createDeviceAttributes(device)
        val method = service.javaClass.getMethod("getDeviceVolumeBehavior", attrs.javaClass)
        val code = method.invoke(service, attrs) as? Int ?: -1
        VolumeBehavior.fromCode(code)
    }.getOrDefault(VolumeBehavior.UNKNOWN)

    fun setVolumeBehavior(
        device: OutputDevice,
        behavior: VolumeBehavior,
        packageName: String,
    ): RoutingResult = runCatching {
        val service = acquireAudioService()
        val attrs = createDeviceAttributes(device)
        val invoked = runCatching {
            val m3 = service.javaClass.getMethod(
                "setDeviceVolumeBehavior",
                attrs.javaClass,
                Int::class.javaPrimitiveType,
                String::class.java,
            )
            m3.invoke(service, attrs, behavior.code, packageName)
        }.isSuccess
        if (!invoked) {
            val m2 = service.javaClass.getMethod(
                "setDeviceVolumeBehavior",
                attrs.javaClass,
                Int::class.javaPrimitiveType,
            )
            m2.invoke(service, attrs, behavior.code)
        }
        RoutingResult.Success("Set ${device.displayName} volume behavior to ${behavior.label}.")
    }.getOrElse { err ->
        val root = err.cause ?: err
        RoutingResult.Failure(
            "Device volume behavior override unavailable: ${root.javaClass.simpleName}: ${root.message.orEmpty()}",
        )
    }
}
