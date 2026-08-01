package com.example.fastfloatingmacro.model

import com.example.fastfloatingmacro.macro.MacroConstants
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class TriggerShape { CIRCLE, SQUARE, ROUNDED_SQUARE }

/** What a trigger press does. */
@Serializable
enum class TriggerBehaviour {
    SINGLE_TAP,
    DOUBLE_TAP,
    LONG_PRESS,
    REPEATED_TAP,
    RUN_MACRO
}

/** How a macro assigned to a trigger reacts to presses. */
@Serializable
enum class MacroTriggerMode {
    RUN_ONCE,
    FIXED_REPEAT,
    HOLD_TO_RUN,
    TOGGLE,
    START_PAUSE_RESUME,
    INFINITE_REPEAT
}

@Serializable
data class TriggerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Trigger",
    val label: String = "1",
    val triggerNumber: Int = 1,
    val positionX: Int = 40,
    val positionY: Int = 300,
    val normalizedX: Float = 0f,
    val normalizedY: Float = 0f,
    val widthDp: Int = 56,
    val heightDp: Int = 56,
    val opacity: Float = 0.85f,
    val shape: TriggerShape = TriggerShape.CIRCLE,
    val backgroundColor: Long = 0xCC1B5E9BL,
    val textColor: Long = 0xFFFFFFFFL,
    val locked: Boolean = false,
    val visible: Boolean = true,
    val targetId: String? = null,
    val macroId: String? = null,
    val behaviour: TriggerBehaviour = TriggerBehaviour.SINGLE_TAP,
    val triggerMode: MacroTriggerMode = MacroTriggerMode.RUN_ONCE,
    val macroRepeatCount: Int = 1,
    val tapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS,
    val doubleTapIntervalMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val longPressDurationMs: Long = MacroConstants.DEFAULT_LONG_PRESS_DURATION_MS,
    val repeatedTapCount: Int = MacroConstants.DEFAULT_REPEATED_TAP_COUNT,
    val repeatedTapIntervalMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val vibrateOnPress: Boolean = true,
    val visualPressFeedback: Boolean = true
)
