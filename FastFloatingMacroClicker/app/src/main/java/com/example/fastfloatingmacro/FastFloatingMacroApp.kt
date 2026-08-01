package com.example.fastfloatingmacro

import android.app.Application
import com.example.fastfloatingmacro.macro.MacroExecutionEngine
import com.example.fastfloatingmacro.repository.AppSettingsRepository
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.repository.ExecutionHistoryRepository
import com.example.fastfloatingmacro.repository.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FastFloatingMacroApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var settingsRepository: AppSettingsRepository
        private set

    lateinit var configRepository: ConfigRepository
        private set

    lateinit var profileRepository: ProfileRepository
        private set

    lateinit var historyRepository: ExecutionHistoryRepository
        private set

    @Volatile
    var macroExecutionEngine: MacroExecutionEngine? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        settingsRepository = AppSettingsRepository(this)
        configRepository = ConfigRepository(this)
        profileRepository = ProfileRepository(configRepository)
        historyRepository = ExecutionHistoryRepository(this)
        appScope.launch {
            configRepository.load()
        }
    }

    companion object {
        @Volatile
        lateinit var instance: FastFloatingMacroApp
            private set
    }
}
