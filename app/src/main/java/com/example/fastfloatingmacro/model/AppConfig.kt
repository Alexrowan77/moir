package com.example.fastfloatingmacro.model

import kotlinx.serialization.Serializable

@Serializable
data class AppSettings(
    val performanceMode: Boolean = false,
    val showTouchFeedback: Boolean = true,
    val highPrecisionTiming: Boolean = false,
    val historyEnabled: Boolean = true,
    val startOnBoot: Boolean = false,
    val stopOnScreenOff: Boolean = true,
    val stopOnDeviceLock: Boolean = true,
    val editMode: Boolean = false,
    val showController: Boolean = true
)

/** Root object stored in DataStore. */
@Serializable
data class AppConfig(
    val schemaVersion: Int = 1,
    val activeProfileId: String? = null,
    val profiles: List<ProfileConfig> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val history: List<ExecutionHistoryEntry> = emptyList()
) {
    val activeProfile: ProfileConfig?
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
}
