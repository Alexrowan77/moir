package com.example.fastfloatingmacro.macro

import com.example.fastfloatingmacro.utility.TimeUtils

enum class ActionOutcome { SUCCESS, FAILED, CANCELLED, SKIPPED }

/**
 * Everything that was measured for a single dispatched action. All times are monotonic
 * nanoseconds from [TimeUtils.nowNanos].
 */
data class ActionTimingRecord(
    val actionNumber: Int,
    val actionType: String,
    val plannedStartNanos: Long,
    val wakeUpNanos: Long,
    val dispatchNanos: Long,
    val completionNanos: Long,
    val requestedDelayMs: Long,
    val requestedIntervalMs: Long,
    val outcome: ActionOutcome,
    val late: Boolean,
    val actualDelayMs: Double,
    val actualIntervalMs: Double,
    val actualCycleMs: Double
) {
    val intervalDifferenceMs: Double get() = actualIntervalMs - requestedIntervalMs
    val dispatchToCompletionMs: Double
        get() = if (completionNanos > dispatchNanos) {
            TimeUtils.nanosToMillis(completionNanos - dispatchNanos)
        } else {
            0.0
        }
}

/** Aggregated result of one execution. */
data class TimingReport(
    val executionId: Long,
    val macroId: String,
    val macroName: String,
    val stopReason: StopReason,
    val startWallClockMs: Long,
    val endWallClockMs: Long,
    val requestedIntervalMs: Long,
    val requestedDurationMs: Double,
    val actualDurationMs: Double,
    val triggerToDispatchMs: Double,
    val completedActions: Int,
    val failedActions: Int,
    val cancelledActions: Int,
    val lateActions: Int,
    val minimumActualIntervalMs: Double,
    val maximumActualIntervalMs: Double,
    val averageActualIntervalMs: Double,
    val medianActualIntervalMs: Double,
    val averageIntervalDifferenceMs: Double,
    val averageActualCycleMs: Double,
    val records: List<ActionTimingRecord>
) {
    /** Measured gestures per second, derived from the real dispatch to dispatch times. */
    val measuredGesturesPerSecond: Double
        get() = if (averageActualCycleMs > 0.0) 1000.0 / averageActualCycleMs else 0.0

    fun toReadableText(): String = buildString {
        appendLine("Macro: $macroName")
        appendLine("Stop reason: ${stopReason.name}")
        appendLine("Requested interval: $requestedIntervalMs ms")
        appendLine("Trigger to dispatch: ${TimeUtils.formatMillis(triggerToDispatchMs)}")
        appendLine("Requested total duration: ${TimeUtils.formatMillis(requestedDurationMs)}")
        appendLine("Actual total duration: ${TimeUtils.formatMillis(actualDurationMs)}")
        appendLine("Actions completed: $completedActions")
        appendLine("Actions failed: $failedActions")
        appendLine("Gestures cancelled: $cancelledActions")
        appendLine("Late actions: $lateActions")
        appendLine("Minimum actual interval: ${TimeUtils.formatMillis(minimumActualIntervalMs)}")
        appendLine("Maximum actual interval: ${TimeUtils.formatMillis(maximumActualIntervalMs)}")
        appendLine("Average actual interval: ${TimeUtils.formatMillis(averageActualIntervalMs)}")
        appendLine("Median actual interval: ${TimeUtils.formatMillis(medianActualIntervalMs)}")
        appendLine("Average dispatch to dispatch: ${TimeUtils.formatMillis(averageActualCycleMs)}")
        appendLine(
            "Measured rate: " + String.format(java.util.Locale.US, "%.1f", measuredGesturesPerSecond) +
                " gestures per second"
        )
        append("Average difference: ")
        append(TimeUtils.formatSignedMillis(averageIntervalDifferenceMs))
    }
}

/** Only timing and counters are kept. No screen content is ever stored. */
fun TimingReport.toHistoryEntry(): com.example.fastfloatingmacro.model.ExecutionHistoryEntry =
    com.example.fastfloatingmacro.model.ExecutionHistoryEntry(
        executionId = executionId,
        macroId = macroId,
        macroName = macroName,
        startWallClockMs = startWallClockMs,
        endWallClockMs = endWallClockMs,
        stopReason = stopReason.name,
        requestedDurationMs = requestedDurationMs,
        actualDurationMs = actualDurationMs,
        triggerToDispatchMs = triggerToDispatchMs,
        completedActions = completedActions,
        failedActions = failedActions,
        cancelledActions = cancelledActions,
        lateActions = lateActions,
        averageIntervalDifferenceMs = averageIntervalDifferenceMs,
        minimumActualIntervalMs = minimumActualIntervalMs,
        maximumActualIntervalMs = maximumActualIntervalMs,
        averageActualIntervalMs = averageActualIntervalMs,
        medianActualIntervalMs = medianActualIntervalMs,
        requestedIntervalMs = requestedIntervalMs
    )

/**
 * Collects the per-action measurements of one execution.
 *
 * Instances are only touched from the macro execution thread while the macro runs, and read once
 * afterwards when the report is built.
 */
class MacroTimingStatistics(
    val executionId: Long,
    val macroId: String,
    val macroName: String,
    val requestedIntervalMs: Long,
    private val triggerPressNanos: Long,
    private val startNanos: Long,
    private val startWallClockMs: Long
) {

    private val records = ArrayList<ActionTimingRecord>(64)

    private var firstDispatchNanos = 0L
    private var requestedTotalMs = 0.0

    var completedActions = 0
        private set
    var failedActions = 0
        private set
    var cancelledActions = 0
        private set
    var lateActions = 0
        private set

    fun addRequestedDuration(millis: Long) {
        requestedTotalMs += millis
    }

    fun record(record: ActionTimingRecord) {
        if (firstDispatchNanos == 0L && record.dispatchNanos > 0L) {
            firstDispatchNanos = record.dispatchNanos
        }
        when (record.outcome) {
            ActionOutcome.SUCCESS -> completedActions++
            ActionOutcome.FAILED -> failedActions++
            ActionOutcome.CANCELLED -> cancelledActions++
            ActionOutcome.SKIPPED -> Unit
        }
        if (record.late) lateActions++
        records.add(record)
    }

    fun build(stopReason: StopReason, endNanos: Long): TimingReport {
        val intervals = records
            .filter { it.actualIntervalMs > 0.0 }
            .map { it.actualIntervalMs }
            .sorted()
        val differences = records
            .filter { it.actualIntervalMs > 0.0 }
            .map { it.intervalDifferenceMs }
        return TimingReport(
            executionId = executionId,
            macroId = macroId,
            macroName = macroName,
            stopReason = stopReason,
            startWallClockMs = startWallClockMs,
            endWallClockMs = TimeUtils.nowWallClockMillis(),
            requestedIntervalMs = requestedIntervalMs,
            requestedDurationMs = requestedTotalMs,
            actualDurationMs = TimeUtils.nanosToMillis(endNanos - startNanos),
            triggerToDispatchMs = if (firstDispatchNanos > 0L && triggerPressNanos > 0L) {
                TimeUtils.nanosToMillis(firstDispatchNanos - triggerPressNanos)
            } else {
                0.0
            },
            completedActions = completedActions,
            failedActions = failedActions,
            cancelledActions = cancelledActions,
            lateActions = lateActions,
            minimumActualIntervalMs = intervals.firstOrNull() ?: 0.0,
            maximumActualIntervalMs = intervals.lastOrNull() ?: 0.0,
            averageActualIntervalMs = intervals.average().orZero(),
            medianActualIntervalMs = intervals.median(),
            averageIntervalDifferenceMs = differences.average().orZero(),
            averageActualCycleMs = records
                .filter { it.actualCycleMs > 0.0 }
                .map { it.actualCycleMs }
                .average()
                .orZero(),
            records = records.toList()
        )
    }

    private fun Double.orZero(): Double = if (isNaN()) 0.0 else this

    private fun List<Double>.median(): Double {
        if (isEmpty()) return 0.0
        val middle = size / 2
        return if (size % 2 == 1) this[middle] else (this[middle - 1] + this[middle]) / 2.0
    }
}
