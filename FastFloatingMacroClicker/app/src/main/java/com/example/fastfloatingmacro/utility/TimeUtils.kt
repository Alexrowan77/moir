package com.example.fastfloatingmacro.utility

import android.os.SystemClock

object TimeUtils {
    fun monoNanos(): Long = SystemClock.elapsedRealtimeNanos()

    fun monoMillis(): Long = SystemClock.elapsedRealtime()

    fun nanosToMillis(nanos: Long): Double = nanos / 1_000_000.0

    fun formatMs(valueMs: Double): String {
        return String.format("%.3f ms", valueMs)
    }
}
