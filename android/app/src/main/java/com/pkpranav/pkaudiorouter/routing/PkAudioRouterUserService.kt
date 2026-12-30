package com.pkpranav.pkaudiorouter.routing

import android.os.IBinder
import android.util.Log
import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's app_process (shell UID 2000) where MODIFY_AUDIO_ROUTING is granted
 * and hidden android.media APIs are unrestricted. Non-daemon: destroyed when unbound.
 */
class PkAudioRouterUserService : IPkAudioRouterService.Stub() {
    override fun destroy() {
        exitProcess(0)
    }

    override fun resolveMediaStrategyId(): Int {
        StrategyResolver.resolveMediaStrategyId().getOrNull()?.let { return it }

        // Shell UID 2000 fallback: parse exact STRATEGY_MEDIA id from dumpsys media.audio_policy.
        runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("dumpsys", "media.audio_policy"))
            val text = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor()
            StrategyResolver.parseDumpsysMediaStrategyId(text)?.let { return it }
        }.onFailure { err ->
            Log.w(TAG, "dumpsys media.audio_policy fallback failed", err)
        }
        return -1
    }

    override fun applyCombinedOutputs(
        strategyId: Int,
        types: IntArray?,
        addresses: Array<out String>?,
    ): String {
        if (types == null || addresses == null || types.size < 2 || types.size != addresses.size) {
            return "ERR:Select at least 2 connected output devices."
        }
        return runCatching {
            val service = acquireAudioService()
            val attrs = types.indices.map { i -> createDeviceAttributes(types[i], addresses[i]) }
            val rc = invokeByNameAndArity(
                service,
                listOf("setPreferredDevicesForStrategy"),
                strategyId,
                attrs,
            ) as? Int ?: -1
            if (rc == 0) "OK" else "ERR:AudioService returned status $rc. This device's audio policy may block this pair."
        }.getOrElse { err ->
            val root = StrategyResolver.unwrap(err)
            Log.e(TAG, "applyCombinedOutputs failed", root)
            "ERR:${root.javaClass.simpleName}: ${root.message.orEmpty()}"
        }
    }

    override fun restoreDefaultRouting(strategyId: Int): String = runCatching {
        val service = acquireAudioService()
        val rc = invokeByNameAndArity(
            service,
            listOf(
                "removePreferredDevicesForStrategy",
                "clearPreferredDevicesForStrategy",
                "removePreferredDeviceForStrategy",
            ),
            strategyId,
        ) as? Int ?: -1
        if (rc == 0) "OK" else "ERR:Could not clear preferred strategy devices (status $rc)."
    }.getOrElse { err ->
        val root = StrategyResolver.unwrap(err)
        Log.e(TAG, "restoreDefaultRouting failed", root)
        "ERR:${root.javaClass.simpleName}: ${root.message.orEmpty()}"
    }

    override fun queryVolumeBehavior(type: Int, address: String?): Int = runCatching {
        val service = acquireAudioService()
        val attrs = createDeviceAttributes(type, address.orEmpty())
        val method = service.javaClass.getMethod("getDeviceVolumeBehavior", attrs.javaClass)
        method.invoke(service, attrs) as? Int ?: -1
    }.getOrDefault(-1)

    private fun acquireAudioService(): Any {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "audio") as? IBinder
            ?: error("ServiceManager.getService('audio') returned null")
        val stubClass = Class.forName("android.media.IAudioService\$Stub")
        return stubClass.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            ?: error("IAudioService.Stub.asInterface returned null")
    }

    private fun createDeviceAttributes(type: Int, address: String): Any {
        val cls = Class.forName("android.media.AudioDeviceAttributes")
        val ctor = cls.getConstructor(
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            String::class.java,
        )
        return ctor.newInstance(ROLE_OUTPUT, type, address)
    }

    private fun invokeByNameAndArity(target: Any, names: List<String>, vararg args: Any): Any? {
        for (name in names) {
            for (method in target.javaClass.methods) {
                if (method.name == name && method.parameterCount == args.size) {
                    return try {
                        method.isAccessible = true
                        method.invoke(target, *args)
                    } catch (_: IllegalArgumentException) {
                        continue
                    }
                }
            }
        }
        throw NoSuchMethodException("$names with ${args.size} args")
    }

    companion object {
        private const val TAG = "PKAudioRouterUserSvc"
        private const val ROLE_OUTPUT = 2 // AudioDeviceAttributes.ROLE_OUTPUT
    }
}
