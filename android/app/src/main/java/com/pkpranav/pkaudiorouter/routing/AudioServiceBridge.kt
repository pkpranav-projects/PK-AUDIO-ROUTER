package com.pkpranav.pkaudiorouter.routing

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import com.pkpranav.pkaudiorouter.audio.OutputDevice
import com.pkpranav.pkaudiorouter.audio.RoutingResult
import com.pkpranav.pkaudiorouter.audio.VolumeBehavior
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/**
 * Guarded bridge to android.media.IAudioService via Shizuku UserService (shell UID 2000)
 * with direct ShizukuBinderWrapper fallback. Runs non-daemon so zero background process lingers
 * when the app or routing session ends.
 */
object AudioServiceBridge {
    private const val TAG = "PKAudioRouter"
    private const val ROLE_OUTPUT = 2 // AudioDeviceAttributes.ROLE_OUTPUT
    private const val AUDIO_SYSTEM_SUCCESS = 0
    private const val BIND_TIMEOUT_MS = 4000L

    private val bindMutex = Mutex()
    @Volatile
    private var userService: IPkAudioRouterService? = null
    @Volatile
    private var pendingBind: CompletableDeferred<IPkAudioRouterService?>? = null
    @Volatile
    private var boundArgs: Shizuku.UserServiceArgs? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val stub = IPkAudioRouterService.Stub.asInterface(service)
            userService = stub
            pendingBind?.complete(stub)
            pendingBind = null
            Log.i(TAG, "Shizuku UserService connected")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            userService = null
            pendingBind?.complete(null)
            pendingBind = null
            Log.i(TAG, "Shizuku UserService disconnected")
        }
    }

    suspend fun ensureUserService(context: Context): IPkAudioRouterService? {
        userService?.let { svc ->
            if (svc.asBinder().pingBinder()) return svc
            userService = null
        }
        return bindMutex.withLock {
            userService?.let { svc ->
                if (svc.asBinder().pingBinder()) return@withLock svc
                userService = null
            }
            if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return@withLock null
            val deferred = CompletableDeferred<IPkAudioRouterService?>()
            pendingBind = deferred
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, PkAudioRouterUserService::class.java.name),
            )
                .daemon(false)
                .processNameSuffix("audio_router")
                .debuggable(false)
                .version(1)
            boundArgs = args
            val started = runCatching {
                Shizuku.bindUserService(args, serviceConnection)
            }.onFailure { err ->
                Log.w(TAG, "Shizuku.bindUserService failed", err)
            }.isSuccess
            if (!started) {
                pendingBind = null
                return@withLock null
            }
            withTimeoutOrNull(BIND_TIMEOUT_MS) { deferred.await() }
        }
    }

    fun unbindUserService() {
        val args = boundArgs ?: return
        runCatching {
            Shizuku.unbindUserService(args, serviceConnection, true)
        }
        userService = null
        pendingBind = null
        boundArgs = null
    }

    suspend fun resolveMediaStrategyId(context: Context): Result<Int> {
        // Prefer shell UID 2000 UserService (no hidden-API restrictions + dumpsys fallback).
        ensureUserService(context)?.let { svc ->
            val id = runCatching { svc.resolveMediaStrategyId() }.getOrDefault(-1)
            if (id >= 0) return Result.success(id)
        }
        // Fallback to in-process reflection (with proper cause unwrapping).
        return StrategyResolver.resolveMediaStrategyId()
    }

    suspend fun applyCombinedOutputs(
        context: Context,
        strategyId: Int,
        devices: List<OutputDevice>,
    ): RoutingResult {
        if (devices.size < 2) {
            return RoutingResult.Failure("Select at least 2 connected output devices.")
        }
        ensureUserService(context)?.let { svc ->
            val res = runCatching {
                val types = devices.map { it.type }.toIntArray()
                val addrs = devices.map { it.address }.toTypedArray()
                svc.applyCombinedOutputs(strategyId, types, addrs)
            }.getOrElse { err ->
                val root = StrategyResolver.unwrap(err)
                "ERR:${root.javaClass.simpleName}: ${root.message.orEmpty()}"
            }
            return if (res == "OK") {
                RoutingResult.Success(
                    "Combined routing active for ${devices.joinToString(" + ") { it.displayName }}",
                )
            } else {
                RoutingResult.Failure(res.removePrefix("ERR:"))
            }
        }
        return applyCombinedOutputsViaBinder(strategyId, devices)
    }

    fun restoreDefaultRouting(strategyId: Int): RoutingResult {
        userService?.let { svc ->
            if (runCatching { svc.asBinder().pingBinder() }.getOrDefault(false)) {
                val res = runCatching { svc.restoreDefaultRouting(strategyId) }.getOrElse { err ->
                    val root = StrategyResolver.unwrap(err)
                    "ERR:${root.javaClass.simpleName}: ${root.message.orEmpty()}"
                }
                return if (res == "OK") {
                    RoutingResult.Success("Normal single-output audio routing restored.")
                } else {
                    RoutingResult.Failure(res.removePrefix("ERR:"))
                }
            }
        }
        return restoreDefaultRoutingViaBinder(strategyId)
    }

    fun queryVolumeBehavior(device: OutputDevice): VolumeBehavior {
        userService?.let { svc ->
            if (runCatching { svc.asBinder().pingBinder() }.getOrDefault(false)) {
                val code = runCatching { svc.queryVolumeBehavior(device.type, device.address) }
                    .getOrDefault(-1)
                if (code >= 0) return VolumeBehavior.fromCode(code)
            }
        }
        return runCatching {
            val service = acquireAudioService()
            val attrs = createDeviceAttributes(device)
            val method = service.javaClass.getMethod("getDeviceVolumeBehavior", attrs.javaClass)
            val code = method.invoke(service, attrs) as? Int ?: -1
            VolumeBehavior.fromCode(code)
        }.getOrDefault(VolumeBehavior.UNKNOWN)
    }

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

    private fun applyCombinedOutputsViaBinder(
        strategyId: Int,
        devices: List<OutputDevice>,
    ): RoutingResult = runCatching {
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
        val root = StrategyResolver.unwrap(err)
        Log.e(TAG, "applyCombinedOutputsViaBinder failed", root)
        RoutingResult.Failure(
            "Could not apply combined routing: ${root.javaClass.simpleName}: ${root.message.orEmpty()}",
        )
    }

    private fun restoreDefaultRoutingViaBinder(strategyId: Int): RoutingResult = runCatching {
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
        val root = StrategyResolver.unwrap(err)
        Log.e(TAG, "restoreDefaultRoutingViaBinder failed", root)
        RoutingResult.Failure(
            "Restore failed: ${root.javaClass.simpleName}: ${root.message.orEmpty()}",
        )
    }
}
