package com.example.fastfloatingmacro.repository

import android.content.Context
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.macro.MacroValidator
import com.example.fastfloatingmacro.model.AppConfig
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.utility.JsonUtils
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlinx.serialization.SerializationException
import java.util.UUID

/**
 * Profile management and JSON import and export.
 *
 * Imported data is validated before it is activated. A file that contains an interval below
 * [MacroConstants.MINIMUM_MACRO_INTERVAL_MS] is rejected as invalid; the value is never quietly
 * raised to something the device might manage.
 */
class ProfileRepository private constructor(private val config: ConfigRepository) {

    sealed interface ImportResult {
        data class Success(val profileNames: List<String>) : ImportResult
        data class Invalid(val problems: List<String>) : ImportResult
    }

    fun profiles(): List<ProfileConfig> = config.snapshot.profiles

    fun activeProfileId(): String? = config.snapshot.activeProfile?.id

    fun create(name: String): ProfileConfig {
        val now = TimeUtils.nowWallClockMillis()
        val profile = ProfileConfig(name = name, createdAt = now, updatedAt = now)
        config.update { app ->
            app.copy(profiles = app.profiles + profile, activeProfileId = profile.id)
        }
        return profile
    }

    fun rename(profileId: String, name: String) {
        config.update { app ->
            app.copy(
                profiles = app.profiles.map {
                    if (it.id == profileId) {
                        it.copy(name = name, updatedAt = TimeUtils.nowWallClockMillis())
                    } else {
                        it
                    }
                }
            )
        }
    }

    fun duplicate(profileId: String): ProfileConfig? {
        val source = config.snapshot.profiles.firstOrNull { it.id == profileId } ?: return null
        val now = TimeUtils.nowWallClockMillis()
        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            name = source.name + " copy",
            createdAt = now,
            updatedAt = now
        )
        config.update { app -> app.copy(profiles = app.profiles + copy) }
        return copy
    }

    fun delete(profileId: String) {
        config.update { app ->
            val remaining = app.profiles.filterNot { it.id == profileId }
            val active = when {
                remaining.isEmpty() -> null
                app.activeProfileId == profileId -> remaining.first().id
                else -> app.activeProfileId
            }
            app.copy(profiles = remaining, activeProfileId = active)
        }
    }

    fun activate(profileId: String) {
        config.setActiveProfile(profileId)
    }

    fun exportProfile(profileId: String): String? {
        val profile = config.snapshot.profiles.firstOrNull { it.id == profileId } ?: return null
        return JsonUtils.export.encodeToString(ProfileConfig.serializer(), profile)
    }

    /** Whole configuration without the execution history. */
    fun exportConfiguration(): String {
        val snapshot = config.snapshot
        return JsonUtils.export.encodeToString(
            AppConfig.serializer(),
            snapshot.copy(history = emptyList())
        )
    }

    fun importProfile(json: String): ImportResult {
        val profile = try {
            JsonUtils.export.decodeFromString(ProfileConfig.serializer(), json)
        } catch (error: SerializationException) {
            return ImportResult.Invalid(
                listOf("The file is not a readable profile: ${error.message}")
            )
        }
        val problems = validate(profile)
        if (problems.isNotEmpty()) return ImportResult.Invalid(problems)
        val prepared = withFreshIdIfNeeded(profile)
        config.update { app -> app.copy(profiles = app.profiles + prepared) }
        return ImportResult.Success(listOf(prepared.name))
    }

    fun importConfiguration(json: String): ImportResult {
        val imported = try {
            JsonUtils.export.decodeFromString(AppConfig.serializer(), json)
        } catch (error: SerializationException) {
            return importProfile(json)
        }
        if (imported.profiles.isEmpty()) {
            return ImportResult.Invalid(listOf("The file contains no profiles"))
        }
        val problems = imported.profiles.flatMap { profile ->
            validate(profile).map { "${profile.name}: $it" }
        }
        if (problems.isNotEmpty()) return ImportResult.Invalid(problems)
        val activeId = imported.activeProfileId ?: imported.profiles.first().id
        config.update { app ->
            app.copy(
                profiles = imported.profiles,
                activeProfileId = activeId,
                settings = imported.settings
            )
        }
        return ImportResult.Success(imported.profiles.map { it.name })
    }

    fun exportMacro(macroId: String): String? {
        val macro = config.snapshot.activeProfile?.macro(macroId) ?: return null
        return JsonUtils.export.encodeToString(MacroConfig.serializer(), macro)
    }

    /**
     * Imports a single macro into the active profile. The macro is only accepted when every
     * marker and macro it refers to already exists here, because a tap without a coordinate is
     * not something this app is willing to guess.
     */
    fun importMacro(json: String): ImportResult {
        val macro = try {
            JsonUtils.export.decodeFromString(MacroConfig.serializer(), json)
        } catch (error: SerializationException) {
            return ImportResult.Invalid(listOf("The file is not a readable macro: ${error.message}"))
        }
        val profile = config.snapshot.activeProfile
            ?: return ImportResult.Invalid(listOf("There is no active profile"))
        val candidate = if (profile.macros.any { it.id == macro.id }) {
            macro.copy(id = UUID.randomUUID().toString(), name = macro.name + " imported")
        } else {
            macro
        }
        val problems = MacroValidator.validateMacro(
            macro = candidate,
            macrosById = profile.macros.associateBy { it.id } + (candidate.id to candidate),
            knownTargetIds = profile.targets.map { it.id }.toSet()
        ).errors.map { it.message }
        if (problems.isNotEmpty()) return ImportResult.Invalid(problems)
        config.upsertMacro(candidate)
        return ImportResult.Success(listOf(candidate.name))
    }

    private fun withFreshIdIfNeeded(profile: ProfileConfig): ProfileConfig {
        val exists = config.snapshot.profiles.any { it.id == profile.id }
        return if (exists) profile.copy(id = UUID.randomUUID().toString()) else profile
    }

    private fun validate(profile: ProfileConfig): List<String> {
        val problems = ArrayList<String>()
        if (profile.name.isBlank()) problems += "The profile needs a name"
        if (profile.triggers.size > MacroConstants.MAXIMUM_TRIGGERS) {
            problems += "The profile has more than ${MacroConstants.MAXIMUM_TRIGGERS} triggers"
        }
        if (profile.controllerOpacity <= 0f || profile.controllerOpacity > 1f) {
            problems += "The controller opacity is outside 0 to 1"
        }
        problems += duplicateIdProblems(profile)
        problems += MacroValidator.validateProfile(profile).errors.map { it.message }
        return problems
    }

    private fun duplicateIdProblems(profile: ProfileConfig): List<String> {
        val problems = ArrayList<String>()
        fun <T> check(items: List<T>, id: (T) -> String, what: String) {
            val ids = items.map(id)
            if (ids.size != ids.toSet().size) problems += "The profile has duplicate $what ids"
        }
        check(profile.triggers, { it.id }, "trigger")
        check(profile.targets, { it.id }, "target")
        check(profile.macros, { it.id }, "macro")
        return problems
    }

    fun macros(): List<MacroConfig> = config.snapshot.activeProfile?.macros.orEmpty()

    companion object {
        @Volatile
        private var instance: ProfileRepository? = null

        fun get(context: Context): ProfileRepository =
            instance ?: synchronized(this) {
                instance ?: ProfileRepository(ConfigRepository.get(context)).also { instance = it }
            }
    }
}
