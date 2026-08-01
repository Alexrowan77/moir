package com.example.fastfloatingmacro.model

import kotlinx.serialization.Serializable

@Serializable
data class TriggerConfig(
    val id: String,
    val name: String,
    val label: String,
    val triggerNumber: Int,
    val positionX: Int,
    val positionY: Int,
    val normalizedX: Float,
    val normalizedY: Float,
    val screenWidthWhenSaved: Int,
    val screenHeightWhenSaved: Int,
    val orientationWhenSaved: Int,
    val widthDp: Int = 56,
    val heightDp: Int = 56,
    val opacity: Float = 0.9f,
    val shape: TriggerShape = TriggerShape.CIRCLE,
    val backgroundColor: Long = 0xFF1B4F72,
    val textColor: Long = 0xFFFFFFFF,
    val locked: Boolean = false,
    val visible: Boolean = true,
    val targetId: String? = null,
    val macroId: String? = null,
    val triggerMode: MacroTriggerMode = MacroTriggerMode.ONE_TAP,
    val vibrationEnabled: Boolean = false,
    val visualPressFeedback: Boolean = true,
    val repeatTapCount: Int = 1,
    val fixedMacroRepeatCount: Int = 1
)
