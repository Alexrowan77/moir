package com.example.fastfloatingmacro.model

import kotlinx.serialization.Serializable

/**
 * One finished macro run. Only timing and counters are stored. No screen content, no text from
 * other applications and nothing that could be sensitive is ever recorded.
 */
@Serializable
data class ExecutionHistoryEntry(
    val executionId: Long,
    val macroId: String,
    val macroName: String,
    val startWallClockMs: Long,
    val endWallClockMs: Long,
    val stopReason: String,
    val requestedDurationMs: Double,
    val actualDurationMs: Double,
    val triggerToDispatchMs: Double,
    val completedActions: Int,
    val failedActions: Int,
    val cancelledActions: Int,
    val lateActions: Int,
    val averageIntervalDifferenceMs: Double,
    val minimumActualIntervalMs: Double,
    val maximumActualIntervalMs: Double,
    val averageActualIntervalMs: Double,
    val medianActualIntervalMs: Double,
    val requestedIntervalMs: Long
)
