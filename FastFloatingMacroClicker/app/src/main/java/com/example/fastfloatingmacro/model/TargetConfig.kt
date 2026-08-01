package com.example.fastfloatingmacro.model

import kotlinx.serialization.Serializable

@Serializable
data class TargetConfig(
    val id: String,
    val name: String,
    val absoluteX: Float,
    val absoluteY: Float,
    val normalizedX: Float,
    val normalizedY: Float,
    val screenWidthWhenSaved: Int,
    val screenHeightWhenSaved: Int,
    val orientationWhenSaved: Int,
    val markerSizeDp: Int = 40,
    val opacity: Float = 0.85f,
    val locked: Boolean = false,
    val visible: Boolean = true,
    val number: Int = 1
)
