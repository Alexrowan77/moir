package com.example.fastfloatingmacro.utility

import kotlinx.serialization.json.Json

object JsonUtils {

    /** Compact form used for storage. */
    val storage: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        classDiscriminator = "type"
        allowStructuredMapKeys = false
    }

    /** Readable form used for import and export files. */
    val export: Json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        classDiscriminator = "type"
    }
}
