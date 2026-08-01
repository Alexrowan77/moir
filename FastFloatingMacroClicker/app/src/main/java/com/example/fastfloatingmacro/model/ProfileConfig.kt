package com.example.fastfloatingmacro.model

import kotlinx.serialization.Serializable

@Serializable
data class FloatingControllerState(
    val x: Int = 40,
    val y: Int = 200,
    val widthDp: Int = 220,
    val heightDp: Int = 160,
    val opacity: Float = 0.92f,
    val locked: Boolean = false,
    val collapsed: Boolean = false,
    val visible: Boolean = true
)

@Serializable
data class ProfileConfig(
    val id: String,
    val name: String,
    val triggers: List<TriggerConfig> = emptyList(),
    val targets: List<TargetConfig> = emptyList(),
    val macros: List<MacroConfig> = emptyList(),
    val performanceMode: Boolean = false,
    val showTouchFeedback: Boolean = true,
    val editController: FloatingControllerState = FloatingControllerState(),
    val macroController: FloatingControllerState = FloatingControllerState(
        x = 40,
        y = 400,
        widthDp = 240,
        heightDp = 180
    ),
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class AppConfigDocument(
    val version: Int = 1,
    val activeProfileId: String,
    val profiles: List<ProfileConfig>,
    val historyEnabled: Boolean = true
)
