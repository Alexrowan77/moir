package com.example.fastfloatingmacro.repository

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.model.AppConfig
import com.example.fastfloatingmacro.model.AppSettings
import com.example.fastfloatingmacro.model.ExecutionHistoryEntry
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.utility.CoordinateUtils
import com.example.fastfloatingmacro.utility.JsonUtils
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import java.io.InputStream
import java.io.OutputStream

/**
 * Single storage entry point.
 *
 * The current configuration always lives in memory in [config]. Reads during execution use that
 * snapshot, never DataStore, and never JSON parsing. Writes update the snapshot immediately and
 * are persisted asynchronously on an IO scope.
 */
class ConfigRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadMutex = Mutex()

    @Volatile
    private var loaded = false

    private val dataStore: DataStore<AppConfig> = DataStoreFactory.create(
        serializer = AppConfigSerializer,
        produceFile = { appContext.dataStoreFile(FILE_NAME) },
        corruptionHandler = ReplaceFileCorruptionHandler { AppConfig() },
        scope = scope
    )

    private val configState = MutableStateFlow(AppConfig())

    /** In-memory configuration. Safe to read from any thread, including the macro thread. */
    val config: StateFlow<AppConfig> = configState

    val snapshot: AppConfig get() = configState.value

    val isLoaded: Boolean get() = loaded

    /** Loads the stored configuration once and creates a default profile if none exists. */
    suspend fun load(): AppConfig = loadMutex.withLock {
        if (loaded) return@withLock configState.value
        val stored = dataStore.data.first()
        val prepared = withDefaultProfile(stored)
        configState.value = prepared
        loaded = true
        if (prepared != stored) persist(prepared)
        prepared
    }

    fun loadAsync(onLoaded: (AppConfig) -> Unit = {}) {
        scope.launch { onLoaded(load()) }
    }

    private fun withDefaultProfile(source: AppConfig): AppConfig {
        if (source.profiles.isNotEmpty() && source.activeProfileId != null) return source
        if (source.profiles.isNotEmpty()) {
            return source.copy(activeProfileId = source.profiles.first().id)
        }
        val now = TimeUtils.nowWallClockMillis()
        val profile = ProfileConfig(name = "Default profile", createdAt = now, updatedAt = now)
        return source.copy(profiles = listOf(profile), activeProfileId = profile.id)
    }

    /**
     * Applies [transform] to the in-memory configuration and persists exactly that result.
     * The transform runs once, so identifiers generated inside it stay stable.
     */
    fun update(transform: (AppConfig) -> AppConfig): AppConfig {
        val updated = transform(configState.value)
        configState.value = updated
        persist(updated)
        return updated
    }

    private fun persist(value: AppConfig) {
        scope.launch { runCatching { dataStore.updateData { value } } }
    }

    // ---------------------------------------------------------------- profiles

    fun updateActiveProfile(transform: (ProfileConfig) -> ProfileConfig): AppConfig = update { app ->
        val active = app.activeProfile ?: return@update app
        val updatedProfile = transform(active).copy(updatedAt = TimeUtils.nowWallClockMillis())
        app.copy(profiles = app.profiles.map { if (it.id == active.id) updatedProfile else it })
    }

    fun activeProfile(): ProfileConfig? = configState.value.activeProfile

    fun replaceProfiles(profiles: List<ProfileConfig>, activeId: String?): AppConfig =
        update { it.copy(profiles = profiles, activeProfileId = activeId) }

    fun setActiveProfile(profileId: String): AppConfig =
        update { it.copy(activeProfileId = profileId) }

    // ---------------------------------------------------------------- triggers

    fun upsertTrigger(trigger: TriggerConfig): AppConfig = updateActiveProfile { profile ->
        val existing = profile.triggers.any { it.id == trigger.id }
        val triggers = if (existing) {
            profile.triggers.map { if (it.id == trigger.id) trigger else it }
        } else {
            profile.triggers + trigger
        }
        profile.copy(triggers = triggers)
    }

    /**
     * Creates a trigger with the next free number, stacked down the left edge so that a new
     * trigger never lands exactly on top of an existing one.
     */
    fun addNewTrigger(): TriggerConfig? {
        val profile = activeProfile() ?: return null
        if (profile.triggers.size >= MacroConstants.MAXIMUM_TRIGGERS) return null
        val number = (profile.triggers.maxOfOrNull { it.triggerNumber } ?: 0) + 1
        val metrics = CoordinateUtils.screenMetrics(appContext)
        val sizePx = CoordinateUtils.dpToPx(appContext, 56)
        val marginPx = CoordinateUtils.dpToPx(appContext, 8)
        val perColumn = ((metrics.heightPx - marginPx * 2) / (sizePx + marginPx)).coerceAtLeast(1)
        val column = (number - 1) / perColumn
        val row = (number - 1) % perColumn
        val x = (marginPx + column * (sizePx + marginPx))
            .coerceAtMost((metrics.widthPx - sizePx).coerceAtLeast(0))
        val y = (marginPx + row * (sizePx + marginPx))
            .coerceAtMost((metrics.heightPx - sizePx).coerceAtLeast(0))
        val trigger = TriggerConfig(
            name = "Trigger $number",
            label = number.toString(),
            triggerNumber = number,
            positionX = x,
            positionY = y,
            normalizedX = CoordinateUtils.normalize(x.toFloat(), metrics.widthPx),
            normalizedY = CoordinateUtils.normalize(y.toFloat(), metrics.heightPx)
        )
        upsertTrigger(trigger)
        return trigger
    }

    fun deleteTrigger(triggerId: String): AppConfig = updateActiveProfile { profile ->
        profile.copy(triggers = profile.triggers.filterNot { it.id == triggerId })
    }

    fun updateTriggerPosition(
        triggerId: String,
        positionX: Int,
        positionY: Int,
        normalizedX: Float,
        normalizedY: Float
    ): AppConfig = updateActiveProfile { profile ->
        profile.copy(
            triggers = profile.triggers.map {
                if (it.id == triggerId) {
                    it.copy(
                        positionX = positionX,
                        positionY = positionY,
                        normalizedX = normalizedX,
                        normalizedY = normalizedY
                    )
                } else {
                    it
                }
            }
        )
    }

    // ----------------------------------------------------------------- targets

    fun upsertTarget(target: TargetConfig): AppConfig = updateActiveProfile { profile ->
        val existing = profile.targets.any { it.id == target.id }
        val targets = if (existing) {
            profile.targets.map { if (it.id == target.id) target else it }
        } else {
            profile.targets + target
        }
        profile.copy(targets = targets)
    }

    /** Creates a target at the centre of the screen, optionally assigned to a trigger. */
    fun addNewTarget(triggerId: String? = null): TargetConfig? {
        val profile = activeProfile() ?: return null
        val trigger = triggerId?.let { id -> profile.triggers.firstOrNull { it.id == id } }
        val number = trigger?.triggerNumber
            ?: ((profile.targets.maxOfOrNull { it.number } ?: 0) + 1)
        val metrics = CoordinateUtils.screenMetrics(appContext)
        val x = metrics.widthPx / 2f
        val y = metrics.heightPx / 2f
        val target = TargetConfig(
            name = "Target $number",
            number = number,
            absoluteX = x,
            absoluteY = y,
            normalizedX = CoordinateUtils.normalize(x, metrics.widthPx),
            normalizedY = CoordinateUtils.normalize(y, metrics.heightPx),
            savedScreenWidth = metrics.widthPx,
            savedScreenHeight = metrics.heightPx,
            savedOrientation = metrics.orientation
        )
        updateActiveProfile { current ->
            val triggers = if (trigger != null) {
                current.triggers.map {
                    if (it.id == trigger.id) it.copy(targetId = target.id) else it
                }
            } else {
                current.triggers
            }
            current.copy(targets = current.targets + target, triggers = triggers)
        }
        return target
    }

    fun updateTargetPosition(
        targetId: String,
        absoluteX: Float,
        absoluteY: Float,
        normalizedX: Float,
        normalizedY: Float,
        screenWidth: Int,
        screenHeight: Int,
        orientation: Int
    ): AppConfig = updateActiveProfile { profile ->
        profile.copy(
            targets = profile.targets.map {
                if (it.id == targetId) {
                    it.copy(
                        absoluteX = absoluteX,
                        absoluteY = absoluteY,
                        normalizedX = normalizedX,
                        normalizedY = normalizedY,
                        savedScreenWidth = screenWidth,
                        savedScreenHeight = screenHeight,
                        savedOrientation = orientation
                    )
                } else {
                    it
                }
            }
        )
    }

    fun setAllTargetsVisible(visible: Boolean): AppConfig = updateActiveProfile { profile ->
        profile.copy(targets = profile.targets.map { it.copy(visible = visible) })
    }

    fun setAllLocked(locked: Boolean): AppConfig = updateActiveProfile { profile ->
        profile.copy(
            triggers = profile.triggers.map { it.copy(locked = locked) },
            targets = profile.targets.map { it.copy(locked = locked) }
        )
    }

    fun deleteTarget(targetId: String): AppConfig = updateActiveProfile { profile ->
        profile.copy(
            targets = profile.targets.filterNot { it.id == targetId },
            triggers = profile.triggers.map {
                if (it.targetId == targetId) it.copy(targetId = null) else it
            }
        )
    }

    // ------------------------------------------------------------------ macros

    fun upsertMacro(macro: MacroConfig): AppConfig = updateActiveProfile { profile ->
        val existing = profile.macros.any { it.id == macro.id }
        val macros = if (existing) {
            profile.macros.map { if (it.id == macro.id) macro else it }
        } else {
            profile.macros + macro
        }
        profile.copy(macros = macros)
    }

    fun createMacro(name: String): MacroConfig {
        val now = TimeUtils.nowWallClockMillis()
        val macro = MacroConfig(name = name, createdAt = now, updatedAt = now)
        upsertMacro(macro)
        return macro
    }

    fun duplicateMacro(macroId: String): MacroConfig? {
        val source = activeProfile()?.macro(macroId) ?: return null
        val now = TimeUtils.nowWallClockMillis()
        val copy = source.copy(
            id = java.util.UUID.randomUUID().toString(),
            name = source.name + " copy",
            createdAt = now,
            updatedAt = now
        )
        upsertMacro(copy)
        return copy
    }

    fun assignMacroToTrigger(macroId: String, triggerId: String): AppConfig =
        updateActiveProfile { profile ->
            profile.copy(
                triggers = profile.triggers.map {
                    if (it.id == triggerId) {
                        it.copy(
                            macroId = macroId,
                            behaviour = com.example.fastfloatingmacro.model.TriggerBehaviour.RUN_MACRO
                        )
                    } else {
                        it
                    }
                }
            )
        }

    fun unassignMacroFromTriggers(macroId: String): AppConfig = updateActiveProfile { profile ->
        profile.copy(
            triggers = profile.triggers.map {
                if (it.macroId == macroId) it.copy(macroId = null) else it
            }
        )
    }

    fun deleteMacro(macroId: String): AppConfig = updateActiveProfile { profile ->
        profile.copy(
            macros = profile.macros.filterNot { it.id == macroId },
            triggers = profile.triggers.map {
                if (it.macroId == macroId) it.copy(macroId = null) else it
            }
        )
    }

    // ---------------------------------------------------------------- settings

    fun updateSettings(transform: (AppSettings) -> AppSettings): AppConfig =
        update { it.copy(settings = transform(it.settings)) }

    // ----------------------------------------------------------------- history

    fun addHistoryEntry(entry: ExecutionHistoryEntry): AppConfig = update { app ->
        if (!app.settings.historyEnabled) return@update app
        val trimmed = (listOf(entry) + app.history).take(MAX_HISTORY_ENTRIES)
        app.copy(history = trimmed)
    }

    fun clearHistory(): AppConfig = update { it.copy(history = emptyList()) }

    private object AppConfigSerializer : Serializer<AppConfig> {
        override val defaultValue: AppConfig = AppConfig()

        override suspend fun readFrom(input: InputStream): AppConfig {
            val text = input.readBytes().decodeToString()
            if (text.isBlank()) return defaultValue
            return try {
                JsonUtils.storage.decodeFromString(AppConfig.serializer(), text)
            } catch (error: SerializationException) {
                throw CorruptionException("Stored configuration is not readable", error)
            }
        }

        override suspend fun writeTo(t: AppConfig, output: OutputStream) {
            output.write(
                JsonUtils.storage.encodeToString(AppConfig.serializer(), t).encodeToByteArray()
            )
        }
    }

    companion object {
        private const val FILE_NAME = "fast_floating_macro_config.json"
        private const val MAX_HISTORY_ENTRIES = 200

        @Volatile
        private var instance: ConfigRepository? = null

        fun get(context: Context): ConfigRepository =
            instance ?: synchronized(this) {
                instance ?: ConfigRepository(context).also { instance = it }
            }
    }
}
