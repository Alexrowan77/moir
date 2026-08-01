package com.example.fastfloatingmacro.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import com.example.fastfloatingmacro.model.AppConfigDocument
import com.example.fastfloatingmacro.model.FloatingControllerState
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.utility.CoordinateUtils
import com.example.fastfloatingmacro.utility.JsonUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

private val Context.configDataStore: DataStore<AppConfigDocument> by dataStore(
    fileName = "app_config.json",
    serializer = AppConfigSerializer,
    corruptionHandler = ReplaceFileCorruptionHandler {
        AppConfigSerializer.defaultValue
    }
)

class ConfigRepository(private val context: Context) {

    private val mutex = Mutex()

    private val _activeProfile = MutableStateFlow<ProfileConfig?>(null)
    val activeProfile: StateFlow<ProfileConfig?> = _activeProfile.asStateFlow()

    @Volatile
    var triggersById: Map<String, TriggerConfig> = emptyMap()
        private set

    @Volatile
    var targetsById: Map<String, TargetConfig> = emptyMap()
        private set

    @Volatile
    var macrosById: Map<String, MacroConfig> = emptyMap()
        private set

    @Volatile
    var performanceMode: Boolean = false
        private set

    @Volatile
    var showTouchFeedback: Boolean = true
        private set

    @Volatile
    var editMode: Boolean = false

    suspend fun load() {
        mutex.withLock {
            val document = context.configDataStore.data.first()
            applyDocument(document)
        }
    }

    fun getActiveProfileOrNull(): ProfileConfig? = _activeProfile.value

    suspend fun updateActiveProfile(transform: (ProfileConfig) -> ProfileConfig) {
        mutex.withLock {
            val document = context.configDataStore.data.first()
            val current = document.profiles.firstOrNull { it.id == document.activeProfileId }
                ?: return
            val updated = transform(current).copy(updatedAt = System.currentTimeMillis())
            val profiles = document.profiles.map { if (it.id == updated.id) updated else it }
            val next = document.copy(profiles = profiles)
            context.configDataStore.updateData { next }
            applyDocument(next)
        }
    }

    suspend fun upsertTrigger(trigger: TriggerConfig) {
        updateActiveProfile { profile ->
            val list = profile.triggers.toMutableList()
            val index = list.indexOfFirst { it.id == trigger.id }
            if (index >= 0) list[index] = trigger else list.add(trigger)
            profile.copy(triggers = list)
        }
    }

    suspend fun removeTrigger(triggerId: String) {
        updateActiveProfile { profile ->
            profile.copy(triggers = profile.triggers.filterNot { it.id == triggerId })
        }
    }

    suspend fun upsertTarget(target: TargetConfig) {
        updateActiveProfile { profile ->
            val list = profile.targets.toMutableList()
            val index = list.indexOfFirst { it.id == target.id }
            if (index >= 0) list[index] = target else list.add(target)
            profile.copy(targets = list)
        }
    }

    suspend fun removeTarget(targetId: String) {
        updateActiveProfile { profile ->
            profile.copy(
                targets = profile.targets.filterNot { it.id == targetId },
                triggers = profile.triggers.map {
                    if (it.targetId == targetId) it.copy(targetId = null) else it
                }
            )
        }
    }

    suspend fun upsertMacro(macro: MacroConfig) {
        updateActiveProfile { profile ->
            val list = profile.macros.toMutableList()
            val index = list.indexOfFirst { it.id == macro.id }
            if (index >= 0) list[index] = macro else list.add(macro)
            profile.copy(macros = list)
        }
    }

    suspend fun removeMacro(macroId: String) {
        updateActiveProfile { profile ->
            profile.copy(
                macros = profile.macros.filterNot { it.id == macroId },
                triggers = profile.triggers.map {
                    if (it.macroId == macroId) it.copy(macroId = null) else it
                }
            )
        }
    }

    suspend fun setPerformanceMode(enabled: Boolean) {
        updateActiveProfile { it.copy(performanceMode = enabled) }
    }

    suspend fun setShowTouchFeedback(enabled: Boolean) {
        updateActiveProfile { it.copy(showTouchFeedback = enabled) }
    }

    suspend fun setEditController(state: FloatingControllerState) {
        updateActiveProfile { it.copy(editController = state) }
    }

    suspend fun setMacroController(state: FloatingControllerState) {
        updateActiveProfile { it.copy(macroController = state) }
    }

    fun createDefaultTrigger(number: Int): TriggerConfig {
        val metrics = CoordinateUtils.getUsableScreenMetrics(context)
        val id = UUID.randomUUID().toString()
        val x = 80 + (number * 20) % 200
        val y = 200 + (number * 40) % 400
        val (nx, ny) = CoordinateUtils.normalize(x.toFloat(), y.toFloat(), metrics)
        return TriggerConfig(
            id = id,
            name = "Trigger $number",
            label = number.toString(),
            triggerNumber = number,
            positionX = x,
            positionY = y,
            normalizedX = nx,
            normalizedY = ny,
            screenWidthWhenSaved = metrics.width,
            screenHeightWhenSaved = metrics.height,
            orientationWhenSaved = metrics.orientation
        )
    }

    fun createDefaultTarget(number: Int, absoluteX: Float, absoluteY: Float): TargetConfig {
        val metrics = CoordinateUtils.getUsableScreenMetrics(context)
        val (nx, ny) = CoordinateUtils.normalize(absoluteX, absoluteY, metrics)
        return TargetConfig(
            id = UUID.randomUUID().toString(),
            name = "Target $number",
            absoluteX = absoluteX,
            absoluteY = absoluteY,
            normalizedX = nx,
            normalizedY = ny,
            screenWidthWhenSaved = metrics.width,
            screenHeightWhenSaved = metrics.height,
            orientationWhenSaved = metrics.orientation,
            number = number
        )
    }

    suspend fun exportActiveProfileJson(): String {
        val profile = _activeProfile.value ?: error("No active profile")
        return JsonUtils.json.encodeToString(ProfileConfig.serializer(), profile)
    }

    suspend fun exportFullConfigJson(): String {
        val document = context.configDataStore.data.first()
        return JsonUtils.json.encodeToString(AppConfigDocument.serializer(), document)
    }

    suspend fun importFullConfigJson(raw: String) {
        val document = JsonUtils.json.decodeFromString(AppConfigDocument.serializer(), raw)
        mutex.withLock {
            context.configDataStore.updateData { document }
            applyDocument(document)
        }
    }

    suspend fun importProfileJson(raw: String): ProfileConfig {
        val imported = JsonUtils.json.decodeFromString(ProfileConfig.serializer(), raw)
        return mutex.withLock {
            val document = context.configDataStore.data.first()
            val profile = imported.copy(
                id = UUID.randomUUID().toString(),
                updatedAt = System.currentTimeMillis()
            )
            val profiles = document.profiles + profile
            val next = document.copy(profiles = profiles)
            context.configDataStore.updateData { next }
            applyDocument(next)
            profile
        }
    }

    suspend fun listProfiles(): List<ProfileConfig> {
        return context.configDataStore.data.first().profiles
    }

    suspend fun activateProfile(profileId: String) {
        mutex.withLock {
            val document = context.configDataStore.data.first()
            if (document.profiles.none { it.id == profileId }) return
            val next = document.copy(activeProfileId = profileId)
            context.configDataStore.updateData { next }
            applyDocument(next)
        }
    }

    suspend fun upsertProfile(profile: ProfileConfig) {
        mutex.withLock {
            val document = context.configDataStore.data.first()
            val profiles = document.profiles.toMutableList()
            val index = profiles.indexOfFirst { it.id == profile.id }
            if (index >= 0) profiles[index] = profile else profiles.add(profile)
            val next = document.copy(profiles = profiles)
            context.configDataStore.updateData { next }
            applyDocument(next)
        }
    }

    suspend fun deleteProfile(profileId: String) {
        mutex.withLock {
            val document = context.configDataStore.data.first()
            if (document.profiles.size <= 1) return
            val profiles = document.profiles.filterNot { it.id == profileId }
            val activeId = if (document.activeProfileId == profileId) {
                profiles.first().id
            } else {
                document.activeProfileId
            }
            val next = document.copy(profiles = profiles, activeProfileId = activeId)
            context.configDataStore.updateData { next }
            applyDocument(next)
        }
    }

    private fun applyDocument(document: AppConfigDocument) {
        val profile = document.profiles.firstOrNull { it.id == document.activeProfileId }
            ?: document.profiles.firstOrNull()
            ?: return
        _activeProfile.value = profile
        triggersById = profile.triggers.associateBy { it.id }
        targetsById = profile.targets.associateBy { it.id }
        macrosById = profile.macros.associateBy { it.id }
        performanceMode = profile.performanceMode
        showTouchFeedback = profile.showTouchFeedback
    }
}
