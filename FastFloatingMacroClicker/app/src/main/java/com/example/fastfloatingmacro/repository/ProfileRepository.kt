package com.example.fastfloatingmacro.repository

import com.example.fastfloatingmacro.model.ProfileConfig
import java.util.UUID

class ProfileRepository(private val configRepository: ConfigRepository) {

    suspend fun list(): List<ProfileConfig> = configRepository.listProfiles()

    suspend fun activate(profileId: String) = configRepository.activateProfile(profileId)

    suspend fun create(name: String): ProfileConfig {
        val now = System.currentTimeMillis()
        val profile = ProfileConfig(
            id = UUID.randomUUID().toString(),
            name = name,
            createdAt = now,
            updatedAt = now
        )
        configRepository.upsertProfile(profile)
        return profile
    }

    suspend fun rename(profileId: String, name: String) {
        val current = list().firstOrNull { it.id == profileId } ?: return
        configRepository.upsertProfile(current.copy(name = name, updatedAt = System.currentTimeMillis()))
    }

    suspend fun duplicate(profileId: String): ProfileConfig? {
        val current = list().firstOrNull { it.id == profileId } ?: return null
        val now = System.currentTimeMillis()
        val copy = current.copy(
            id = UUID.randomUUID().toString(),
            name = "${current.name} Copy",
            createdAt = now,
            updatedAt = now
        )
        configRepository.upsertProfile(copy)
        return copy
    }

    suspend fun delete(profileId: String) = configRepository.deleteProfile(profileId)

    suspend fun exportJson(profileId: String): String? {
        val profile = list().firstOrNull { it.id == profileId } ?: return null
        return com.example.fastfloatingmacro.utility.JsonUtils.json
            .encodeToString(ProfileConfig.serializer(), profile)
    }

    suspend fun importJson(raw: String): ProfileConfig = configRepository.importProfileJson(raw)
}
