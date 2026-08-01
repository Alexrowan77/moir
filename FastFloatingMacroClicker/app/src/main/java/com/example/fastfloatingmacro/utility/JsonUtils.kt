package com.example.fastfloatingmacro.utility

import kotlinx.serialization.json.Json

object JsonUtils {
    val json: Json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
        isLenient = false
    }
}
