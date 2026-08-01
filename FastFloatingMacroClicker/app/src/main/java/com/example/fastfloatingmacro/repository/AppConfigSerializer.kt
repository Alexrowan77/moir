package com.example.fastfloatingmacro.repository

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.example.fastfloatingmacro.model.AppConfigDocument
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.utility.JsonUtils
import kotlinx.serialization.SerializationException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

object AppConfigSerializer : Serializer<AppConfigDocument> {

    override val defaultValue: AppConfigDocument
        get() {
            val now = System.currentTimeMillis()
            val profileId = UUID.randomUUID().toString()
            return AppConfigDocument(
                activeProfileId = profileId,
                profiles = listOf(
                    ProfileConfig(
                        id = profileId,
                        name = "Default",
                        createdAt = now,
                        updatedAt = now
                    )
                )
            )
        }

    override suspend fun readFrom(input: InputStream): AppConfigDocument {
        return try {
            val text = input.bufferedReader().use { it.readText() }
            if (text.isBlank()) {
                defaultValue
            } else {
                JsonUtils.json.decodeFromString(AppConfigDocument.serializer(), text)
            }
        } catch (error: SerializationException) {
            throw CorruptionException("Unable to read app config", error)
        } catch (error: IllegalArgumentException) {
            throw CorruptionException("Unable to read app config", error)
        }
    }

    override suspend fun writeTo(t: AppConfigDocument, output: OutputStream) {
        output.write(
            JsonUtils.json.encodeToString(AppConfigDocument.serializer(), t).encodeToByteArray()
        )
    }
}
