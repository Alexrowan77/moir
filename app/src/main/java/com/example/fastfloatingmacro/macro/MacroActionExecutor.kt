package com.example.fastfloatingmacro.macro

import android.accessibilityservice.AccessibilityService
import android.graphics.PointF
import android.os.Handler
import com.example.fastfloatingmacro.accessibility.GestureCallback
import com.example.fastfloatingmacro.accessibility.GestureDispatcher
import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.AndroidGlobalAction
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.utility.TimeUtils

/** One measured gesture. The engine turns these into [ActionTimingRecord] entries. */
data class GestureMeasurement(
    val plannedStartNanos: Long,
    val wakeUpNanos: Long,
    val dispatchNanos: Long,
    val completionNanos: Long,
    val requestedIntervalMs: Long,
    val outcome: ActionOutcome,
    val detail: String? = null
)

/**
 * Dispatches the gesture based actions of a macro.
 *
 * Composite actions (wait, repeat block, run another macro) are handled by
 * [MacroExecutionEngine] because they change the execution stack rather than touching the screen.
 *
 * Every callback is delivered on the macro execution thread, and every callback carries the
 * generation it belongs to, so a late callback from a stopped macro is ignored.
 */
class MacroActionExecutor(
    private val dispatcherProvider: () -> GestureDispatcher?,
    private val handler: Handler,
    private val timing: MacroTimingController
) {

    interface Callback {
        fun onGestureMeasured(measurement: GestureMeasurement)
        fun onActionFinished(success: Boolean, cancelled: Boolean, reason: String?)
    }

    @Volatile
    private var generation = 0L

    /** Invalidates every gesture callback that is still in flight. */
    fun cancel() {
        generation++
    }

    fun execute(
        action: MacroAction,
        resolve: (ActionTarget) -> PointF?,
        plannedStartNanos: Long,
        wakeUpNanos: Long,
        callback: Callback
    ) {
        val myGeneration = generation
        when (action) {
            is MacroAction.TapAction -> {
                val point = resolve(action.target)
                if (point == null) {
                    reportUnresolved(callback, plannedStartNanos, wakeUpNanos)
                    return
                }
                dispatchWithRetry(
                    myGeneration = myGeneration,
                    attempt = 0,
                    retryCount = action.retryCount,
                    retryIntervalMs = action.retryIntervalMs,
                    plannedStartNanos = plannedStartNanos,
                    wakeUpNanos = wakeUpNanos,
                    requestedIntervalMs = action.delayBeforeMs,
                    callback = callback
                ) { gestureCallback ->
                    dispatcher()?.performTap(
                        x = point.x,
                        y = point.y,
                        durationMs = action.tapDurationMs,
                        callback = gestureCallback,
                        callbackHandler = handler
                    ) ?: gestureCallback.onAccessibilityServiceUnavailable(
                        GestureDispatcher.NO_GESTURE_ID
                    )
                }
            }

            is MacroAction.LongPressAction -> {
                val point = resolve(action.target)
                if (point == null) {
                    reportUnresolved(callback, plannedStartNanos, wakeUpNanos)
                    return
                }
                dispatchSingle(
                    myGeneration = myGeneration,
                    plannedStartNanos = plannedStartNanos,
                    wakeUpNanos = wakeUpNanos,
                    requestedIntervalMs = action.delayBeforeMs,
                    callback = callback
                ) { gestureCallback ->
                    dispatcher()?.performLongPress(
                        x = point.x,
                        y = point.y,
                        durationMs = action.holdDurationMs,
                        callback = gestureCallback,
                        callbackHandler = handler
                    ) ?: gestureCallback.onAccessibilityServiceUnavailable(
                        GestureDispatcher.NO_GESTURE_ID
                    )
                }
            }

            is MacroAction.DoubleTapAction -> {
                val point = resolve(action.target)
                if (point == null) {
                    reportUnresolved(callback, plannedStartNanos, wakeUpNanos)
                    return
                }
                runTapSequence(
                    myGeneration = myGeneration,
                    point = point,
                    remainingTaps = 2,
                    tapIndex = 0,
                    tapDurations = longArrayOf(action.firstTapDurationMs, action.secondTapDurationMs),
                    intervalMs = action.intervalMs,
                    plannedStartNanos = plannedStartNanos,
                    wakeUpNanos = wakeUpNanos,
                    stopOnFailure = true,
                    deadlineNanos = Long.MAX_VALUE,
                    callback = callback
                )
            }

            is MacroAction.RepeatedTapAction -> {
                val point = resolve(action.target)
                if (point == null) {
                    reportUnresolved(callback, plannedStartNanos, wakeUpNanos)
                    return
                }
                val deadline = if (action.maximumExecutionTimeMs > 0L) {
                    TimeUtils.nowNanos() + TimeUtils.millisToNanos(action.maximumExecutionTimeMs)
                } else {
                    Long.MAX_VALUE
                }
                timing.scheduleDelay(action.startDelayMs) { wake ->
                    if (generation != myGeneration) return@scheduleDelay
                    runTapSequence(
                        myGeneration = myGeneration,
                        point = point,
                        remainingTaps = action.tapCount,
                        tapIndex = 0,
                        tapDurations = longArrayOf(action.tapDurationMs),
                        intervalMs = action.intervalMs,
                        plannedStartNanos = plannedStartNanos,
                        wakeUpNanos = wake,
                        stopOnFailure = action.stopOnFailure,
                        deadlineNanos = deadline,
                        callback = callback
                    )
                }
            }

            is MacroAction.SwipeAction -> {
                val start = resolve(action.startTarget)
                val end = resolve(action.endTarget)
                if (start == null || end == null) {
                    reportUnresolved(callback, plannedStartNanos, wakeUpNanos)
                    return
                }
                dispatchSingle(
                    myGeneration = myGeneration,
                    plannedStartNanos = plannedStartNanos,
                    wakeUpNanos = wakeUpNanos,
                    requestedIntervalMs = action.delayBeforeMs,
                    callback = callback
                ) { gestureCallback ->
                    dispatcher()?.performSwipe(
                        startX = start.x,
                        startY = start.y,
                        endX = end.x,
                        endY = end.y,
                        durationMs = action.swipeDurationMs,
                        callback = gestureCallback,
                        callbackHandler = handler
                    ) ?: gestureCallback.onAccessibilityServiceUnavailable(
                        GestureDispatcher.NO_GESTURE_ID
                    )
                }
            }

            is MacroAction.MultiPointTapAction -> {
                val points = action.targets.map { resolve(it) }
                if (points.isEmpty() || points.any { it == null }) {
                    reportUnresolved(callback, plannedStartNanos, wakeUpNanos)
                    return
                }
                val resolved = points.filterNotNull()
                timing.scheduleDelay(action.commonStartDelayMs) { wake ->
                    if (generation != myGeneration) return@scheduleDelay
                    dispatchSingle(
                        myGeneration = myGeneration,
                        plannedStartNanos = plannedStartNanos,
                        wakeUpNanos = wake,
                        requestedIntervalMs = action.commonStartDelayMs,
                        callback = callback
                    ) { gestureCallback ->
                        dispatcher()?.performMultiPointTap(
                            points = resolved,
                            durationMs = action.tapDurationMs,
                            callback = gestureCallback,
                            callbackHandler = handler
                        ) ?: gestureCallback.onAccessibilityServiceUnavailable(
                            GestureDispatcher.NO_GESTURE_ID
                        )
                    }
                }
            }

            is MacroAction.GlobalActionAction -> {
                val dispatchNanos = TimeUtils.nowNanos()
                val performed = dispatcher()?.performGlobalAction(
                    globalActionCode(action.globalAction)
                ) ?: false
                val completionNanos = TimeUtils.nowNanos()
                callback.onGestureMeasured(
                    GestureMeasurement(
                        plannedStartNanos = plannedStartNanos,
                        wakeUpNanos = wakeUpNanos,
                        dispatchNanos = dispatchNanos,
                        completionNanos = completionNanos,
                        requestedIntervalMs = action.delayBeforeMs,
                        outcome = if (performed) ActionOutcome.SUCCESS else ActionOutcome.FAILED,
                        detail = if (performed) null else "Android refused the global action"
                    )
                )
                callback.onActionFinished(
                    success = performed,
                    cancelled = false,
                    reason = if (performed) null else "Android refused the global action"
                )
            }

            else -> callback.onActionFinished(
                success = false,
                cancelled = false,
                reason = "Action type ${action::class.simpleName} is not dispatched by the executor"
            )
        }
    }

    /** Sequential taps at one point, used by double tap and repeated tap. */
    private fun runTapSequence(
        myGeneration: Long,
        point: PointF,
        remainingTaps: Int,
        tapIndex: Int,
        tapDurations: LongArray,
        intervalMs: Long,
        plannedStartNanos: Long,
        wakeUpNanos: Long,
        stopOnFailure: Boolean,
        deadlineNanos: Long,
        callback: Callback
    ) {
        if (generation != myGeneration) return
        if (remainingTaps <= 0) {
            callback.onActionFinished(success = true, cancelled = false, reason = null)
            return
        }
        if (TimeUtils.nowNanos() > deadlineNanos) {
            callback.onActionFinished(
                success = false,
                cancelled = false,
                reason = "Maximum execution time for this action was reached"
            )
            return
        }
        val duration = tapDurations.getOrElse(tapIndex) { tapDurations.last() }
        val gestureCallback = object : GestureCallback {
            private var dispatchNanos = 0L

            override fun onGestureDispatched(gestureId: Long, dispatchNanosValue: Long) {
                dispatchNanos = dispatchNanosValue
            }

            override fun onGestureCompleted(gestureId: Long, completionNanos: Long) {
                if (generation != myGeneration) return
                callback.onGestureMeasured(
                    GestureMeasurement(
                        plannedStartNanos = plannedStartNanos,
                        wakeUpNanos = wakeUpNanos,
                        dispatchNanos = dispatchNanos,
                        completionNanos = completionNanos,
                        requestedIntervalMs = if (tapIndex == 0) 0L else intervalMs,
                        outcome = ActionOutcome.SUCCESS
                    )
                )
                if (remainingTaps - 1 <= 0) {
                    callback.onActionFinished(success = true, cancelled = false, reason = null)
                    return
                }
                timing.scheduleDelay(intervalMs) { wake ->
                    runTapSequence(
                        myGeneration = myGeneration,
                        point = point,
                        remainingTaps = remainingTaps - 1,
                        tapIndex = tapIndex + 1,
                        tapDurations = tapDurations,
                        intervalMs = intervalMs,
                        plannedStartNanos = plannedStartNanos,
                        wakeUpNanos = wake,
                        stopOnFailure = stopOnFailure,
                        deadlineNanos = deadlineNanos,
                        callback = callback
                    )
                }
            }

            override fun onGestureCancelled(gestureId: Long, cancellationNanos: Long) {
                if (generation != myGeneration) return
                reportProblem(
                    callback = callback,
                    plannedStartNanos = plannedStartNanos,
                    wakeUpNanos = wakeUpNanos,
                    dispatchNanos = dispatchNanos,
                    nanos = cancellationNanos,
                    requestedIntervalMs = intervalMs,
                    outcome = ActionOutcome.CANCELLED,
                    reason = "Gesture cancelled"
                )
                if (stopOnFailure) {
                    callback.onActionFinished(false, cancelled = true, reason = "Gesture cancelled")
                } else {
                    continueAfterFailure(
                        myGeneration, point, remainingTaps, tapIndex, tapDurations, intervalMs,
                        plannedStartNanos, stopOnFailure, deadlineNanos, callback
                    )
                }
            }

            override fun onGestureDispatchFailed(gestureId: Long, reason: String) {
                if (generation != myGeneration) return
                reportProblem(
                    callback = callback,
                    plannedStartNanos = plannedStartNanos,
                    wakeUpNanos = wakeUpNanos,
                    dispatchNanos = dispatchNanos,
                    nanos = TimeUtils.nowNanos(),
                    requestedIntervalMs = intervalMs,
                    outcome = ActionOutcome.FAILED,
                    reason = reason
                )
                if (stopOnFailure) {
                    callback.onActionFinished(false, cancelled = false, reason = reason)
                } else {
                    continueAfterFailure(
                        myGeneration, point, remainingTaps, tapIndex, tapDurations, intervalMs,
                        plannedStartNanos, stopOnFailure, deadlineNanos, callback
                    )
                }
            }

            override fun onAccessibilityServiceUnavailable(gestureId: Long) {
                if (generation != myGeneration) return
                callback.onActionFinished(
                    success = false,
                    cancelled = false,
                    reason = "Accessibility service is not connected"
                )
            }
        }
        val dispatcher = dispatcher()
        if (dispatcher == null) {
            gestureCallback.onAccessibilityServiceUnavailable(GestureDispatcher.NO_GESTURE_ID)
            return
        }
        dispatcher.performTap(point.x, point.y, duration, gestureCallback, handler)
    }

    private fun continueAfterFailure(
        myGeneration: Long,
        point: PointF,
        remainingTaps: Int,
        tapIndex: Int,
        tapDurations: LongArray,
        intervalMs: Long,
        plannedStartNanos: Long,
        stopOnFailure: Boolean,
        deadlineNanos: Long,
        callback: Callback
    ) {
        if (remainingTaps - 1 <= 0) {
            callback.onActionFinished(success = false, cancelled = false, reason = null)
            return
        }
        timing.scheduleDelay(intervalMs) { wake ->
            runTapSequence(
                myGeneration = myGeneration,
                point = point,
                remainingTaps = remainingTaps - 1,
                tapIndex = tapIndex + 1,
                tapDurations = tapDurations,
                intervalMs = intervalMs,
                plannedStartNanos = plannedStartNanos,
                wakeUpNanos = wake,
                stopOnFailure = stopOnFailure,
                deadlineNanos = deadlineNanos,
                callback = callback
            )
        }
    }

    /** One gesture, no retry. */
    private fun dispatchSingle(
        myGeneration: Long,
        plannedStartNanos: Long,
        wakeUpNanos: Long,
        requestedIntervalMs: Long,
        callback: Callback,
        dispatch: (GestureCallback) -> Unit
    ) {
        dispatchWithRetry(
            myGeneration = myGeneration,
            attempt = 0,
            retryCount = 0,
            retryIntervalMs = 0L,
            plannedStartNanos = plannedStartNanos,
            wakeUpNanos = wakeUpNanos,
            requestedIntervalMs = requestedIntervalMs,
            callback = callback,
            dispatch = dispatch
        )
    }

    private fun dispatchWithRetry(
        myGeneration: Long,
        attempt: Int,
        retryCount: Int,
        retryIntervalMs: Long,
        plannedStartNanos: Long,
        wakeUpNanos: Long,
        requestedIntervalMs: Long,
        callback: Callback,
        dispatch: (GestureCallback) -> Unit
    ) {
        if (generation != myGeneration) return
        val gestureCallback = object : GestureCallback {
            private var dispatchNanos = 0L

            override fun onGestureDispatched(gestureId: Long, dispatchNanosValue: Long) {
                dispatchNanos = dispatchNanosValue
            }

            override fun onGestureCompleted(gestureId: Long, completionNanos: Long) {
                if (generation != myGeneration) return
                callback.onGestureMeasured(
                    GestureMeasurement(
                        plannedStartNanos = plannedStartNanos,
                        wakeUpNanos = wakeUpNanos,
                        dispatchNanos = dispatchNanos,
                        completionNanos = completionNanos,
                        requestedIntervalMs = requestedIntervalMs,
                        outcome = ActionOutcome.SUCCESS
                    )
                )
                callback.onActionFinished(success = true, cancelled = false, reason = null)
            }

            override fun onGestureCancelled(gestureId: Long, cancellationNanos: Long) {
                handleProblem(ActionOutcome.CANCELLED, "Gesture cancelled", cancellationNanos, true)
            }

            override fun onGestureDispatchFailed(gestureId: Long, reason: String) {
                handleProblem(ActionOutcome.FAILED, reason, TimeUtils.nowNanos(), false)
            }

            override fun onAccessibilityServiceUnavailable(gestureId: Long) {
                if (generation != myGeneration) return
                callback.onActionFinished(
                    success = false,
                    cancelled = false,
                    reason = "Accessibility service is not connected"
                )
            }

            private fun handleProblem(
                outcome: ActionOutcome,
                reason: String,
                nanos: Long,
                cancelled: Boolean
            ) {
                if (generation != myGeneration) return
                reportProblem(
                    callback = callback,
                    plannedStartNanos = plannedStartNanos,
                    wakeUpNanos = wakeUpNanos,
                    dispatchNanos = dispatchNanos,
                    nanos = nanos,
                    requestedIntervalMs = requestedIntervalMs,
                    outcome = outcome,
                    reason = reason
                )
                if (attempt < retryCount) {
                    timing.scheduleDelay(retryIntervalMs) { wake ->
                        dispatchWithRetry(
                            myGeneration = myGeneration,
                            attempt = attempt + 1,
                            retryCount = retryCount,
                            retryIntervalMs = retryIntervalMs,
                            plannedStartNanos = plannedStartNanos,
                            wakeUpNanos = wake,
                            requestedIntervalMs = retryIntervalMs,
                            callback = callback,
                            dispatch = dispatch
                        )
                    }
                } else {
                    callback.onActionFinished(false, cancelled, reason)
                }
            }
        }
        dispatch(gestureCallback)
    }

    private fun reportProblem(
        callback: Callback,
        plannedStartNanos: Long,
        wakeUpNanos: Long,
        dispatchNanos: Long,
        nanos: Long,
        requestedIntervalMs: Long,
        outcome: ActionOutcome,
        reason: String
    ) {
        callback.onGestureMeasured(
            GestureMeasurement(
                plannedStartNanos = plannedStartNanos,
                wakeUpNanos = wakeUpNanos,
                dispatchNanos = dispatchNanos,
                completionNanos = nanos,
                requestedIntervalMs = requestedIntervalMs,
                outcome = outcome,
                detail = reason
            )
        )
    }

    private fun reportUnresolved(
        callback: Callback,
        plannedStartNanos: Long,
        wakeUpNanos: Long
    ) {
        callback.onGestureMeasured(
            GestureMeasurement(
                plannedStartNanos = plannedStartNanos,
                wakeUpNanos = wakeUpNanos,
                dispatchNanos = 0L,
                completionNanos = TimeUtils.nowNanos(),
                requestedIntervalMs = 0L,
                outcome = ActionOutcome.FAILED,
                detail = "Target coordinate could not be resolved"
            )
        )
        callback.onActionFinished(
            success = false,
            cancelled = false,
            reason = "Target coordinate could not be resolved"
        )
    }

    private fun dispatcher(): GestureDispatcher? = dispatcherProvider()

    private fun globalActionCode(action: AndroidGlobalAction): Int = when (action) {
        AndroidGlobalAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
        AndroidGlobalAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
        AndroidGlobalAction.RECENT_APPS -> AccessibilityService.GLOBAL_ACTION_RECENTS
        AndroidGlobalAction.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
        AndroidGlobalAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
    }
}
