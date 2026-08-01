package com.example.fastfloatingmacro.model

import com.example.fastfloatingmacro.macro.MacroConstants
import kotlinx.serialization.Serializable

@Serializable
data class MacroConfig(
    val id: String,
    val name: String,
    val actions: List<MacroAction> = emptyList(),
    val enabled: Boolean = true,
    val triggerMode: MacroTriggerMode = MacroTriggerMode.RUN_ONCE,
    val initialDelayMs: Long = 0L,
    val defaultIntervalMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val defaultTapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS,
    val delayAfterEachLoopMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val repeatCount: Int = 1,
    val repeatForever: Boolean = false,
    val maximumRuntimeMs: Long = 300_000L,
    val maximumLoopCount: Int = 10_000,
    val retryCount: Int = 0,
    val retryIntervalMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val stopOnFailure: Boolean = true,
    val timingMode: MacroTimingMode = MacroTimingMode.COMPLETION_BASED,
    val lateActionBehaviour: LateActionBehaviour = LateActionBehaviour.WAIT_AND_MARK_LATE,
    val highPrecisionTiming: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)
