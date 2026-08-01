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
