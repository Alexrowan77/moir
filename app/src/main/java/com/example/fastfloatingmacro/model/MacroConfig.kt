package com.example.fastfloatingmacro.model

import com.example.fastfloatingmacro.macro.MacroConstants
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class MacroTimingMode {
    /** Dispatch, wait for the gesture callback, wait the interval, dispatch the next gesture. */
    COMPLETION_BASED,

    /** Follow planned start times and report every late action. */
    SCHEDULED_START
}

@Serializable
enum class LateActionBehaviour {
    WAIT_AND_MARK_LATE,
    SKIP_LATE_ACTION,
    STOP_MACRO,
    CONTINUE_AT_NEXT_TIME
}

@Serializable
data class MacroConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Macro",
    val actions: List<MacroAction> = emptyList(),
    val triggerMode: MacroTriggerMode = MacroTriggerMode.RUN_ONCE,
    val enabled: Boolean = true,
    val initialDelayMs: Long = MacroConstants.DEFAULT_INITIAL_DELAY_MS,
    val defaultIntervalMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val defaultTapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS,
    val delayAfterEachLoopMs: Long = MacroConstants.DEFAULT_LOOP_INTERVAL_MS,
    val repeatCount: Int = 1,
    val repeatForever: Boolean = false,
    val maximumRuntimeMs: Long = MacroConstants.DEFAULT_MAXIMUM_RUNTIME_MS,
    val maximumLoopCount: Int = MacroConstants.MAXIMUM_REPEAT_COUNT,
    val retryCount: Int = MacroConstants.DEFAULT_RETRY_COUNT,
    val retryIntervalMs: Long = MacroConstants.DEFAULT_RETRY_INTERVAL_MS,
    val stopOnFailure: Boolean = true,
    val timingMode: MacroTimingMode = MacroTimingMode.COMPLETION_BASED,
    val lateActionBehaviour: LateActionBehaviour = LateActionBehaviour.WAIT_AND_MARK_LATE,
    val highPrecisionTiming: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    val enabledActions: List<MacroAction> get() = actions.filter { it.enabled }
}
