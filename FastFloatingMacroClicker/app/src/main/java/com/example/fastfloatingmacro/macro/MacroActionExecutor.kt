package com.example.fastfloatingmacro.macro

import android.accessibilityservice.AccessibilityService
import android.content.Context
import com.example.fastfloatingmacro.accessibility.ClickAccessibilityService
import com.example.fastfloatingmacro.accessibility.GestureCallback
import com.example.fastfloatingmacro.accessibility.GestureDispatcher
import com.example.fastfloatingmacro.model.AndroidGlobalAction
import com.example.fastfloatingmacro.model.CoordinateMode
import com.example.fastfloatingmacro.model.GlobalAction
import com.example.fastfloatingmacro.model.LongPressAction
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MultiPointTapAction
import com.example.fastfloatingmacro.model.SwipeAction
import com.example.fastfloatingmacro.model.TapAction
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.utility.CoordinateUtils
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class MacroActionExecutor(
    private val targetsByIdProvider: () -> Map<String, TargetConfig>
) {

    data class GestureOutcome(
        val dispatchedNanos: Long?,
        val completedNanos: Long?,
        val cancelled: Boolean,
        val failed: Boolean,
        val failureReason: String?
    )

    fun resolvePoint(
        targetId: String?,
        manualX: Float?,
        manualY: Float?,
        coordinateMode: CoordinateMode,
        context: Context
    ): Pair<Float, Float>? {
        if (targetId != null) {
            val target = targetsByIdProvider()[targetId] ?: return null
            val metrics = CoordinateUtils.getUsableScreenMetrics(context)
            return CoordinateUtils.denormalize(target.normalizedX, target.normalizedY, metrics)
        }
        if (manualX == null || manualY == null) return null
        return if (coordinateMode == CoordinateMode.NORMALIZED) {
            val metrics = CoordinateUtils.getUsableScreenMetrics(context)
            CoordinateUtils.denormalize(manualX, manualY, metrics)
        } else {
            manualX to manualY
        }
    }

    fun executeGestureAction(
        action: MacroAction,
        context: Context,
        isActive: () -> Boolean
    ): GestureOutcome {
        val service = ClickAccessibilityService.instance
            ?: return GestureOutcome(null, null, cancelled = false, failed = true, "Accessibility unavailable")

        return when (action) {
            is TapAction -> {
                val point = resolvePoint(
                    action.targetId,
                    action.manualX,
                    action.manualY,
                    action.coordinateMode,
                    context
                ) ?: return GestureOutcome(null, null, false, true, "Missing tap coordinates")
                awaitGesture(isActive) { callback ->
                    service.tap(point.first, point.second, action.tapDurationMs, callback)
                }
            }
            is LongPressAction -> {
                val point = resolvePoint(
                    action.targetId,
                    action.manualX,
                    action.manualY,
                    CoordinateMode.ABSOLUTE,
                    context
                ) ?: return GestureOutcome(null, null, false, true, "Missing long-press coordinates")
                awaitGesture(isActive) { callback ->
                    service.longPress(point.first, point.second, action.holdDurationMs, callback)
                }
            }
            is SwipeAction -> {
                val start = resolveSwipePoint(action.startTargetId, action.startX, action.startY, context)
                    ?: return GestureOutcome(null, null, false, true, "Missing swipe start")
                val end = resolveSwipePoint(action.endTargetId, action.endX, action.endY, context)
                    ?: return GestureOutcome(null, null, false, true, "Missing swipe end")
                awaitGesture(isActive) { callback ->
                    service.swipe(
                        start.first,
                        start.second,
                        end.first,
                        end.second,
                        action.swipeDurationMs,
                        callback
                    )
                }
            }
            is MultiPointTapAction -> {
                val points = action.targetIds.mapNotNull { id ->
                    val target = targetsByIdProvider()[id] ?: return@mapNotNull null
                    val metrics = CoordinateUtils.getUsableScreenMetrics(context)
                    CoordinateUtils.denormalize(target.normalizedX, target.normalizedY, metrics)
                }
                if (points.size != action.targetIds.size) {
                    return GestureOutcome(null, null, false, true, "Missing multi-point targets")
                }
                awaitGesture(isActive) { callback ->
                    GestureDispatcher.performMultiPointTap(
                        service,
                        points,
                        action.tapDurationMs,
                        callback
                    )
                }
            }
            is GlobalAction -> {
                val ok = performGlobal(service, action.globalAction)
                GestureOutcome(
                    null,
                    null,
                    cancelled = false,
                    failed = !ok,
                    if (ok) null else "Global action failed"
                )
            }
            else -> GestureOutcome(null, null, false, true, "Unsupported gesture action")
        }
    }

    private fun resolveSwipePoint(
        targetId: String?,
        x: Float?,
        y: Float?,
        context: Context
    ): Pair<Float, Float>? {
        if (targetId != null) {
            val target = targetsByIdProvider()[targetId] ?: return null
            val metrics = CoordinateUtils.getUsableScreenMetrics(context)
            return CoordinateUtils.denormalize(target.normalizedX, target.normalizedY, metrics)
        }
        if (x == null || y == null) return null
        return x to y
    }

    private fun performGlobal(
        service: AccessibilityService,
        action: AndroidGlobalAction
    ): Boolean {
        val code = when (action) {
            AndroidGlobalAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            AndroidGlobalAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            AndroidGlobalAction.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
            AndroidGlobalAction.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            AndroidGlobalAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
        }
        return service.performGlobalAction(code)
    }

    private fun awaitGesture(
        isActive: () -> Boolean,
        block: (GestureCallback) -> Unit
    ): GestureOutcome {
        val latch = CountDownLatch(1)
        val outcome = AtomicReference(
            GestureOutcome(null, null, cancelled = false, failed = true, "Timeout")
        )
        var dispatched: Long? = null
        block(object : GestureCallback {
            override fun onDispatched(dispatchNanos: Long) {
                dispatched = dispatchNanos
            }

            override fun onCompleted(completionNanos: Long) {
                outcome.set(
                    GestureOutcome(dispatched, completionNanos, false, false, null)
                )
                latch.countDown()
            }

            override fun onCancelled(completionNanos: Long) {
                outcome.set(
                    GestureOutcome(dispatched, completionNanos, true, false, null)
                )
                latch.countDown()
            }

            override fun onFailedToDispatch(reason: String) {
                outcome.set(
                    GestureOutcome(null, null, false, true, reason)
                )
                latch.countDown()
            }
        })
        while (!latch.await(10, TimeUnit.MILLISECONDS)) {
            if (!isActive()) {
                return GestureOutcome(dispatched, null, true, false, "Stopped while waiting")
            }
        }
        return outcome.get()
    }
}
