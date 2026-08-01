package com.example.fastfloatingmacro.macro

/**
 * The single place where timing minimums and defaults live.
 *
 * A requested interval of 2 ms is accepted exactly as entered. Android is not a real-time
 * operating system, so the engine measures what actually happened instead of assuming that the
 * request was honoured.
 */
object MacroConstants {

    const val MINIMUM_MACRO_INTERVAL_MS = 2L
    const val DEFAULT_MACRO_INTERVAL_MS = 2L
    const val MINIMUM_TAP_DURATION_MS = 1L

    const val DEFAULT_TAP_DURATION_MS = 10L
    const val DEFAULT_LONG_PRESS_DURATION_MS = 600L
    const val DEFAULT_SWIPE_DURATION_MS = 300L
    const val DEFAULT_INITIAL_DELAY_MS = 0L
    const val DEFAULT_LOOP_INTERVAL_MS = DEFAULT_MACRO_INTERVAL_MS
    const val DEFAULT_WAIT_MS = DEFAULT_MACRO_INTERVAL_MS
    const val MINIMUM_WAIT_MS = MINIMUM_MACRO_INTERVAL_MS

    const val DEFAULT_MAXIMUM_RUNTIME_MS = 10L * 60L * 1000L
    const val MAXIMUM_ALLOWED_RUNTIME_MS = 6L * 60L * 60L * 1000L
    const val DEFAULT_REPEATED_TAP_COUNT = 10
    const val MAXIMUM_REPEAT_COUNT = 1_000_000
    const val MAXIMUM_TAP_COUNT = 1_000_000
    const val MAXIMUM_NESTED_MACRO_DEPTH = 5
    const val MAXIMUM_ACTIONS_PER_MACRO = 2_000
    const val DEFAULT_RETRY_COUNT = 0
    const val DEFAULT_RETRY_INTERVAL_MS = MINIMUM_MACRO_INTERVAL_MS
    const val MAXIMUM_RETRY_COUNT = 20
    const val CONSECUTIVE_FAILURE_LIMIT = 5

    /** Interval presets offered next to every interval input field. */
    val INTERVAL_PRESETS_MS = longArrayOf(2L, 5L, 10L, 20L, 50L, 100L, 250L, 500L, 1000L)

    /** Intervals used by the built in timing test. */
    val TIMING_TEST_INTERVALS_MS = longArrayOf(2L, 5L, 10L, 20L, 50L, 100L)

    const val MAXIMUM_TRIGGERS = 64
    const val RECOMMENDED_TRIGGERS = 20

    /**
     * A busy wait is only ever used for the last fraction of a short interval, and only when the
     * user turned High Precision Timing on.
     */
    const val HIGH_PRECISION_SPIN_WINDOW_NANOS = 1_500_000L
}
