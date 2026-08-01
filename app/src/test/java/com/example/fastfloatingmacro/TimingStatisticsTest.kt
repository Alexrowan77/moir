package com.example.fastfloatingmacro

import com.example.fastfloatingmacro.macro.ActionOutcome
import com.example.fastfloatingmacro.macro.ActionTimingRecord
import com.example.fastfloatingmacro.macro.MacroTimingStatistics
import com.example.fastfloatingmacro.macro.StopReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimingStatisticsTest {

    private fun record(
        number: Int,
        actualIntervalMs: Double,
        outcome: ActionOutcome = ActionOutcome.SUCCESS,
        late: Boolean = false
    ) = ActionTimingRecord(
        actionNumber = number,
        actionType = "TapAction",
        plannedStartNanos = 0L,
        wakeUpNanos = 0L,
        dispatchNanos = number * 1_000_000L,
        completionNanos = number * 1_000_000L + 500_000L,
        requestedDelayMs = 2L,
        requestedIntervalMs = 2L,
        outcome = outcome,
        late = late,
        actualDelayMs = 2.5,
        actualIntervalMs = actualIntervalMs,
        actualCycleMs = actualIntervalMs + 1.0
    )

    @Test
    fun `report keeps requested and measured values apart`() {
        val statistics = MacroTimingStatistics(
            executionId = 1L,
            macroId = "macro-1",
            macroName = "Macro",
            requestedIntervalMs = 2L,
            triggerPressNanos = 500_000L,
            startNanos = 0L,
            startWallClockMs = 0L
        )
        statistics.addRequestedDuration(2L)
        statistics.record(record(1, 5.0))
        statistics.record(record(2, 9.0))
        statistics.record(record(3, 13.0))
        statistics.record(record(4, 0.0, ActionOutcome.FAILED))
        statistics.record(record(5, 7.0, ActionOutcome.SUCCESS, late = true))

        val report = statistics.build(StopReason.COMPLETED, 40_000_000L)

        assertEquals(2L, report.requestedIntervalMs)
        assertEquals(5.0, report.minimumActualIntervalMs, 0.001)
        assertEquals(13.0, report.maximumActualIntervalMs, 0.001)
        assertEquals(8.5, report.averageActualIntervalMs, 0.001)
        assertEquals(8.0, report.medianActualIntervalMs, 0.001)
        assertEquals(4, report.completedActions)
        assertEquals(1, report.failedActions)
        assertEquals(1, report.lateActions)
        assertEquals(6.5, report.averageIntervalDifferenceMs, 0.001)
        assertEquals(0.5, report.triggerToDispatchMs, 0.001)
        assertEquals(40.0, report.actualDurationMs, 0.001)
        assertTrue(report.measuredGesturesPerSecond > 0.0)
        assertTrue(report.toReadableText().contains("Requested interval: 2 ms"))
    }
}
