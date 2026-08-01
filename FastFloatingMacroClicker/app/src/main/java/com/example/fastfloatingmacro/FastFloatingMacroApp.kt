package com.example.fastfloatingmacro

import android.app.Application
import com.example.fastfloatingmacro.repository.AppSettingsRepository

class FastFloatingMacroApp : Application() {

    lateinit var settingsRepository: AppSettingsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        settingsRepository = AppSettingsRepository(this)
    }

    companion object {
        @Volatile
        lateinit var instance: FastFloatingMacroApp
            private set
    }
}
