package com.example.fastfloatingmacro.macro

data class ActionTimingRecord(
    val actionId: String,
    val actionLabel: String,
    val plannedStartNanos: Long,
    val engineWakeNanos: Long,
    val gestureDispatchNanos: Long?,
    val callbackCompletionNanos: Long?,
    val requestedDelayMs: Long,
    val actualDelayMs: Double,
    val requestedIntervalMs: Long,
    val actualIntervalMs: Double,
    val differenceMs: Double,
    val success: Boolean,
    val cancelled: Boolean,
    val failed: Boolean,
    val late: Boolean
)

data class MacroTimingStatistics(
    val executionId: String,
    val macroName: String,
    val startNanos: Long,
    val endNanos: Long,
    val stopReason: String,
    val requestedDurationMs: Double,
    val actualDurationMs: Double,
    val triggerToDispatchLatencyMs: Double?,
    val completedActionCount: Int,
    val failedActionCount: Int,
    val cancelledActionCount: Int,
    val lateActionCount: Int,
    val minActualIntervalMs: Double?,
    val maxActualIntervalMs: Double?,
    val averageActualIntervalMs: Double?,
    val medianActualIntervalMs: Double?,
    val records: List<ActionTimingRecord>
)
