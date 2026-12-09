package com.flymeclose.s24

import android.app.Application
import com.flymeclose.s24.data.OverlaySettingsRepository
import org.lsposed.hiddenapibypass.HiddenApiBypass

class FlymeCloseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        OverlaySettingsRepository.init(this)
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions("")
        }
    }
}
