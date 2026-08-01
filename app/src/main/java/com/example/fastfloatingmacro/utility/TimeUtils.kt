package com.example.fastfloatingmacro.utility

import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * All interval measurement uses the monotonic clock. Wall clock time is only used for
 * human readable start and end stamps in the execution history.
 */
object TimeUtils {

    private const val NANOS_PER_MILLI = 1_000_000.0

    fun nowNanos(): Long = SystemClock.elapsedRealtimeNanos()

    fun nowWallClockMillis(): Long = System.currentTimeMillis()

    fun nanosToMillis(nanos: Long): Double = nanos / NANOS_PER_MILLI

    fun millisToNanos(millis: Long): Long = millis * 1_000_000L

    fun formatMillisFromNanos(nanos: Long): String = formatMillis(nanosToMillis(nanos))

    fun formatMillis(millis: Double): String = String.format(Locale.US, "%.3f ms", millis)

    fun formatSignedMillis(millis: Double): String =
        String.format(Locale.US, "%+.3f ms", millis)

    fun formatDuration(millis: Long): String {
        if (millis < 1000L) return "$millis ms"
        val totalSeconds = millis / 1000L
        val remainingMillis = millis % 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L -> String.format(Locale.US, "%dh %02dm %02ds", hours, minutes, seconds)
            minutes > 0L -> String.format(Locale.US, "%dm %02ds", minutes, seconds)
            else -> String.format(Locale.US, "%d.%03ds", seconds, remainingMillis)
        }
    }

    fun formatWallClock(millis: Long): String {
        if (millis <= 0L) return "-"
        return wallClockFormat.format(Date(millis))
    }

    private val wallClockFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
}
