package com.example.fastfloatingmacro.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PointF
import android.os.Handler
import android.util.Log
import com.example.fastfloatingmacro.utility.TimeUtils
import java.util.concurrent.atomic.AtomicLong

/**
 * Reported states of a single dispatched gesture. Every state carries the monotonic time at
 * which it was observed so that the execution engine can report real timings.
 */
interface GestureCallback {
    fun onGestureDispatched(gestureId: Long, dispatchNanos: Long) {}
    fun onGestureCompleted(gestureId: Long, completionNanos: Long) {}
    fun onGestureCancelled(gestureId: Long, cancellationNanos: Long) {}
    fun onGestureDispatchFailed(gestureId: Long, reason: String) {}
    fun onAccessibilityServiceUnavailable(gestureId: Long) {}
}

/**
 * Thin wrapper around [AccessibilityService.dispatchGesture].
 *
 * The dispatcher never blocks. It returns the gesture id immediately and reports the gesture
 * result on [Handler] supplied by the caller, which is normally the macro execution thread.
 */
class GestureDispatcher(private val serviceProvider: () -> AccessibilityService?) {

    private val gestureIds = AtomicLong(0L)

    val isReady: Boolean get() = serviceProvider() != null

    fun performTap(
        x: Float,
        y: Float,
        durationMs: Long,
        callback: GestureCallback,
        callbackHandler: Handler? = null
    ): Long {
        val safeDuration = durationMs.coerceIn(MIN_STROKE_DURATION_MS, MAX_STROKE_DURATION_MS)
        val path = Path().apply { moveTo(x, y) }
        return dispatch(
            strokes = listOf(GestureDescription.StrokeDescription(path, 0L, safeDuration)),
            callback = callback,
            callbackHandler = callbackHandler,
            description = "tap"
        )
    }

    fun performLongPress(
        x: Float,
        y: Float,
        durationMs: Long,
        callback: GestureCallback,
        callbackHandler: Handler? = null
    ): Long {
        val safeDuration = durationMs.coerceIn(MIN_STROKE_DURATION_MS, MAX_STROKE_DURATION_MS)
        val path = Path().apply { moveTo(x, y) }
        return dispatch(
            strokes = listOf(GestureDescription.StrokeDescription(path, 0L, safeDuration)),
            callback = callback,
            callbackHandler = callbackHandler,
            description = "longPress"
        )
    }

    fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long,
        callback: GestureCallback,
        callbackHandler: Handler? = null
    ): Long {
        val safeDuration = durationMs.coerceIn(MIN_STROKE_DURATION_MS, MAX_STROKE_DURATION_MS)
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        return dispatch(
            strokes = listOf(GestureDescription.StrokeDescription(path, 0L, safeDuration)),
            callback = callback,
            callbackHandler = callbackHandler,
            description = "swipe"
        )
    }

    /**
     * Dispatches several taps inside one [GestureDescription] so that they land on the screen
     * at the same time. A failure is reported as a failure; it is never converted into a
     * sequence of single taps.
     */
    fun performMultiPointTap(
        points: List<PointF>,
        durationMs: Long,
        callback: GestureCallback,
        callbackHandler: Handler? = null,
        startOffsetsMs: List<Long> = emptyList()
    ): Long {
        if (points.isEmpty()) {
            callback.onGestureDispatchFailed(NO_GESTURE_ID, "No points supplied")
            return NO_GESTURE_ID
        }
        val maxStrokes = maxStrokeCount()
        if (points.size > maxStrokes) {
            callback.onGestureDispatchFailed(
                NO_GESTURE_ID,
                "This device accepts at most $maxStrokes simultaneous strokes, requested ${points.size}"
            )
            return NO_GESTURE_ID
        }
        val safeDuration = durationMs.coerceIn(MIN_STROKE_DURATION_MS, MAX_STROKE_DURATION_MS)
        val strokes = points.mapIndexed { index, point ->
            val path = Path().apply { moveTo(point.x, point.y) }
            val offset = startOffsetsMs.getOrElse(index) { 0L }.coerceAtLeast(0L)
            GestureDescription.StrokeDescription(path, offset, safeDuration)
        }
        return dispatch(strokes, callback, callbackHandler, "multiPointTap")
    }

    fun performGlobalAction(action: Int): Boolean {
        val service = serviceProvider() ?: return false
        return try {
            service.performGlobalAction(action)
        } catch (error: Exception) {
            Log.w(TAG, "Global action $action failed", error)
            false
        }
    }

    fun maxStrokeCount(): Int = GestureDescription.getMaxStrokeCount()

    private fun dispatch(
        strokes: List<GestureDescription.StrokeDescription>,
        callback: GestureCallback,
        callbackHandler: Handler?,
        description: String
    ): Long {
        val service = serviceProvider()
        val gestureId = gestureIds.incrementAndGet()
        if (service == null) {
            callback.onAccessibilityServiceUnavailable(gestureId)
            return NO_GESTURE_ID
        }
        val builder = GestureDescription.Builder()
        try {
            strokes.forEach { builder.addStroke(it) }
        } catch (error: Exception) {
            callback.onGestureDispatchFailed(gestureId, "Invalid $description gesture: ${error.message}")
            return NO_GESTURE_ID
        }
        val resultCallback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gesture: GestureDescription?) {
                callback.onGestureCompleted(gestureId, TimeUtils.nowNanos())
            }

            override fun onCancelled(gesture: GestureDescription?) {
                callback.onGestureCancelled(gestureId, TimeUtils.nowNanos())
            }
        }
        val dispatchNanos = TimeUtils.nowNanos()
        val accepted = try {
            service.dispatchGesture(builder.build(), resultCallback, callbackHandler)
        } catch (error: Exception) {
            callback.onGestureDispatchFailed(gestureId, "$description rejected: ${error.message}")
            return NO_GESTURE_ID
        }
        if (!accepted) {
            callback.onGestureDispatchFailed(
                gestureId,
                "Android refused to dispatch the $description gesture"
            )
            return NO_GESTURE_ID
        }
        callback.onGestureDispatched(gestureId, dispatchNanos)
        return gestureId
    }

    companion object {
        private const val TAG = "GestureDispatcher"
        const val NO_GESTURE_ID = -1L
        const val MIN_STROKE_DURATION_MS = 1L
        const val MAX_STROKE_DURATION_MS = 59_000L
    }
}
