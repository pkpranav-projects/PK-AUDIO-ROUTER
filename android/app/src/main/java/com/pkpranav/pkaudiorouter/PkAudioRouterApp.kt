package com.pkpranav.pkaudiorouter

import android.app.Application
import android.content.Context
import org.lsposed.hiddenapibypass.HiddenApiBypass

class PkAudioRouterApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Minimally exempt android.media hidden APIs required for Tier 2 Shizuku routing
        // (AudioManager.getAudioProductStrategies / AudioDeviceAttributes / IAudioService).
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/media/")
        }
    }
}
