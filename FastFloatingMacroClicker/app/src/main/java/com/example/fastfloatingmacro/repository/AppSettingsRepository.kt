package com.example.fastfloatingmacro.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.appSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "app_settings"
)

class AppSettingsRepository(private val context: Context) {

    private val performanceModeKey = booleanPreferencesKey("performance_mode")
    private val showTouchFeedbackKey = booleanPreferencesKey("show_touch_feedback")
    private val restartOnBootKey = booleanPreferencesKey("restart_on_boot")

    val performanceMode: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[performanceModeKey] ?: false
    }

    val showTouchFeedback: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[showTouchFeedbackKey] ?: true
    }

    val restartOnBoot: Flow<Boolean> = context.appSettingsDataStore.data.map { prefs ->
        prefs[restartOnBootKey] ?: false
    }

    suspend fun setPerformanceMode(enabled: Boolean) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[performanceModeKey] = enabled
        }
    }

    suspend fun setShowTouchFeedback(enabled: Boolean) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[showTouchFeedbackKey] = enabled
        }
    }

    suspend fun setRestartOnBoot(enabled: Boolean) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[restartOnBootKey] = enabled
        }
    }
}
