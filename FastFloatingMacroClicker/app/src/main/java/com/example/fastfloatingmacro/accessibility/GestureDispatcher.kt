package com.example.fastfloatingmacro.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.util.Log
import com.example.fastfloatingmacro.utility.TimeUtils

interface GestureCallback {
    fun onDispatched(dispatchNanos: Long)
    fun onCompleted(completionNanos: Long)
    fun onCancelled(completionNanos: Long)
    fun onFailedToDispatch(reason: String)
}

object GestureDispatcher {
    private const val TAG = "GestureDispatcher"

    fun performTap(
        service: AccessibilityService,
        x: Float,
        y: Float,
        durationMs: Long,
        callback: GestureCallback
    ) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(
            path,
            0L,
            durationMs.coerceAtLeast(1L)
        )
        dispatch(service, GestureDescription.Builder().addStroke(stroke).build(), callback)
    }

    fun performLongPress(
        service: AccessibilityService,
        x: Float,
        y: Float,
        durationMs: Long,
        callback: GestureCallback
    ) {
        performTap(service, x, y, durationMs.coerceAtLeast(1L), callback)
    }

    fun performSwipe(
        service: AccessibilityService,
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long,
        callback: GestureCallback
    ) {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(
            path,
            0L,
            durationMs.coerceAtLeast(1L)
        )
        dispatch(service, GestureDescription.Builder().addStroke(stroke).build(), callback)
    }

    fun performMultiPointTap(
        service: AccessibilityService,
        points: List<Pair<Float, Float>>,
        durationMs: Long,
        callback: GestureCallback
    ) {
        if (points.isEmpty()) {
            callback.onFailedToDispatch("No points provided for multi-point tap")
            return
        }
        val builder = GestureDescription.Builder()
        val duration = durationMs.coerceAtLeast(1L)
        val maxStrokes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            GestureDescription.getMaxStrokeCount()
        } else {
            10
        }
        if (points.size > maxStrokes) {
            callback.onFailedToDispatch(
                "Too many simultaneous strokes: ${points.size} > $maxStrokes"
            )
            return
        }
        points.forEach { (x, y) ->
            val path = Path().apply { moveTo(x, y) }
            builder.addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
        }
        dispatch(service, builder.build(), callback)
    }

    private fun dispatch(
        service: AccessibilityService,
        gesture: GestureDescription,
        callback: GestureCallback
    ) {
        val dispatchNanos = TimeUtils.monoNanos()
        val accepted = service.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    callback.onCompleted(TimeUtils.monoNanos())
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    callback.onCancelled(TimeUtils.monoNanos())
                }
            },
            null
        )
        if (accepted) {
            callback.onDispatched(dispatchNanos)
        } else {
            Log.w(TAG, "Gesture failed to dispatch")
            callback.onFailedToDispatch("dispatchGesture returned false")
        }
    }
}
