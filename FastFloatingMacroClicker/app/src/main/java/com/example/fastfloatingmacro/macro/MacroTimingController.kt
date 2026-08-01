package com.example.fastfloatingmacro.macro

import android.os.Handler
import android.os.SystemClock
import com.example.fastfloatingmacro.utility.TimeUtils

class MacroTimingController(
    private val handler: Handler
) {
    @Volatile
    var highPrecisionEnabled: Boolean = false

    fun scheduleAt(
        targetElapsedRealtimeMs: Long,
        token: Any,
        runnable: Runnable
    ) {
        val delay = (targetElapsedRealtimeMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        handler.postAtTime(runnable, token, SystemClock.elapsedRealtime() + delay)
    }

    fun waitUntil(targetNanos: Long, isActive: () -> Boolean) {
        while (isActive()) {
            val remaining = targetNanos - TimeUtils.monoNanos()
            if (remaining <= 0L) {
                return
            }
            if (!highPrecisionEnabled || remaining > 2_000_000L) {
                return
            }
            // Short spin only while macro is running and high precision is enabled.
            Thread.yield()
        }
    }

    fun clear(token: Any) {
        handler.removeCallbacksAndMessages(token)
    }
}
