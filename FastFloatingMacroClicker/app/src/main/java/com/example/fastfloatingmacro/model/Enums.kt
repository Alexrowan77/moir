package com.example.fastfloatingmacro.model

import kotlinx.serialization.Serializable

@Serializable
enum class TriggerShape {
    CIRCLE,
    SQUARE,
    ROUNDED_SQUARE
}

@Serializable
enum class MacroTriggerMode {
    ONE_TAP,
    DOUBLE_TAP,
    LONG_PRESS,
    REPEATED_TAPS,
    RUN_ONCE,
    FIXED_REPEAT,
    HOLD_TO_RUN,
    TOGGLE,
    PAUSE_RESUME,
    INFINITE_REPEAT
}

@Serializable
enum class MacroTimingMode {
    COMPLETION_BASED,
    SCHEDULED_START
}

@Serializable
enum class LateActionBehaviour {
    WAIT_AND_MARK_LATE,
    SKIP_LATE_ACTION,
    STOP_MACRO,
    CONTINUE_NEXT_AVAILABLE
}

@Serializable
enum class FailureBehaviour {
    CONTINUE,
    STOP
}

@Serializable
enum class CoordinateMode {
    ABSOLUTE,
    NORMALIZED
}

@Serializable
enum class AndroidGlobalAction {
    BACK,
    HOME,
    RECENTS,
    NOTIFICATIONS,
    QUICK_SETTINGS
}

@Serializable
enum class RepeatBlockMode {
    FIXED_LOOPS,
    DURATION,
    UNTIL_STOPPED,
    WHILE_HELD,
    UNTIL_TRIGGER_PRESSED_AGAIN
}
