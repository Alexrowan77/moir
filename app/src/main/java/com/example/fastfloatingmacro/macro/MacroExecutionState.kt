package com.example.fastfloatingmacro.macro

enum class MacroExecutionState {
    IDLE,
    PREPARING,
    RUNNING,
    PAUSED,
    STOPPING,
    COMPLETED,
    CANCELLED,
    ERROR
}

/** Snapshot of the engine, published on a StateFlow for the UI, notification and controller. */
data class MacroExecutionStatus(
    val state: MacroExecutionState = MacroExecutionState.IDLE,
    val executionId: Long = 0L,
    val macroId: String? = null,
    val macroName: String = "",
    val triggerId: String? = null,
    val actionNumber: Int = 0,
    val actionCount: Int = 0,
    val loopNumber: Int = 0,
    val loopCount: Int = 0,
    val elapsedMs: Long = 0L,
    val message: String = ""
) {
    val isActive: Boolean
        get() = state == MacroExecutionState.PREPARING ||
            state == MacroExecutionState.RUNNING ||
            state == MacroExecutionState.PAUSED ||
            state == MacroExecutionState.STOPPING
}

/** Why an execution ended. Stored in the history and shown in the report. */
enum class StopReason {
    COMPLETED,
    USER_STOP,
    EMERGENCY_STOP,
    TRIGGER_RELEASED,
    TRIGGER_PRESSED_AGAIN,
    MAXIMUM_RUNTIME_REACHED,
    GESTURE_FAILURE_LIMIT,
    ACCESSIBILITY_SERVICE_LOST,
    OVERLAY_PERMISSION_LOST,
    SERVICE_TERMINATED,
    VALIDATION_FAILED,
    LATE_ACTION_STOP
}
