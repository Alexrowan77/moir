package com.example.fastfloatingmacro.macro

import android.os.Handler
import android.os.SystemClock
import com.example.fastfloatingmacro.utility.TimeUtils

/**
 * Schedules the next macro step on the macro execution thread.
 *
 * Ordinary waits use the message queue of that thread. High Precision Timing only adds a short
 * active wait for the final fraction of a millisecond, and only while a macro is actually running,
 * so the app never burns CPU while idle.
 */
class MacroTimingController(private val handler: Handler) {

    /** User controlled. Increases CPU and battery use, so it is off by default. */
    var highPrecision: Boolean = false

    @Volatile
    var running: Boolean = false

    private val token = Any()

    /** Wakes up as close as possible to [targetNanos] on the monotonic clock. */
    fun scheduleAt(targetNanos: Long, block: (wakeNanos: Long) -> Unit) {
        val remainingNanos = targetNanos - TimeUtils.nowNanos()
        if (remainingNanos <= 0L) {
            post { block(TimeUtils.nowNanos()) }
            return
        }
        if (highPrecision) {
            val sleepNanos = remainingNanos - MacroConstants.HIGH_PRECISION_SPIN_WINDOW_NANOS
            val sleepMillis = if (sleepNanos > 0L) sleepNanos / 1_000_000L else 0L
            postDelayed(sleepMillis) {
                spinUntil(targetNanos)
                block(TimeUtils.nowNanos())
            }
        } else {
            val millis = (remainingNanos + 999_999L) / 1_000_000L
            postDelayed(millis) { block(TimeUtils.nowNanos()) }
        }
    }

    fun scheduleDelay(delayMs: Long, block: (wakeNanos: Long) -> Unit) {
        if (delayMs <= 0L) {
            post { block(TimeUtils.nowNanos()) }
            return
        }
        scheduleAt(TimeUtils.nowNanos() + TimeUtils.millisToNanos(delayMs), block)
    }

    fun post(block: () -> Unit) {
        handler.postAtTime(block, token, SystemClock.uptimeMillis())
    }

    private fun postDelayed(delayMs: Long, block: () -> Unit) {
        handler.postAtTime(block, token, SystemClock.uptimeMillis() + delayMs)
    }

    /** Cancels every pending step. Used by pause and by emergency stop. */
    fun cancelPending() {
        handler.removeCallbacksAndMessages(token)
    }

    private fun spinUntil(targetNanos: Long) {
        var spins = 0L
        while (running && TimeUtils.nowNanos() < targetNanos) {
            spins++
            if (spins and 0xFFL == 0L) Thread.yield()
        }
    }
}
