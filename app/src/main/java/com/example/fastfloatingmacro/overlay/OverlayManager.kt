package com.example.fastfloatingmacro.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.utility.CoordinateUtils
import com.example.fastfloatingmacro.utility.PermissionUtils

/**
 * Owns every overlay window.
 *
 * Each trigger is its own small window, so no full screen overlay ever swallows touches that
 * belong to the application underneath.
 */
class OverlayManager(
    private val context: Context,
    private val repository: ConfigRepository,
    private val triggerListener: FloatingTriggerView.Listener
) {

    private val windowManager: WindowManager =
        context.getSystemService(WindowManager::class.java)

    private val triggerViews = LinkedHashMap<String, FloatingTriggerView>()

    var editMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            triggerViews.values.forEach { it.editMode = value }
        }

    var performanceMode: Boolean = false
        set(value) {
            field = value
            triggerViews.values.forEach { it.performanceMode = value }
        }

    var selectedTriggerId: String? = null
        set(value) {
            field = value
            triggerViews.forEach { (id, view) -> view.editSelected = id == value }
        }

    fun triggerView(triggerId: String): FloatingTriggerView? = triggerViews[triggerId]

    /** Adds, updates and removes overlay windows so that they match [profile]. */
    fun syncTriggers(profile: ProfileConfig) {
        val wanted = profile.triggers.filter { it.visible }.associateBy { it.id }
        triggerViews.keys.toList().forEach { id ->
            if (!wanted.containsKey(id)) removeTriggerView(id)
        }
        wanted.values.forEach { addOrUpdateTrigger(it) }
    }

    private fun addOrUpdateTrigger(trigger: TriggerConfig) {
        val existing = triggerViews[trigger.id]
        val widthPx = CoordinateUtils.dpToPx(context, trigger.widthDp)
        val heightPx = CoordinateUtils.dpToPx(context, trigger.heightDp)
        val position = clampToScreen(trigger.positionX, trigger.positionY, widthPx, heightPx)
        if (existing == null) {
            val view = FloatingTriggerView(context).apply {
                listener = triggerListener
                editMode = this@OverlayManager.editMode
                performanceMode = this@OverlayManager.performanceMode
                bind(trigger)
                windowX = position.first
                windowY = position.second
            }
            val params = overlayParams(widthPx, heightPx, position.first, position.second)
            if (!addView(view, params)) return
            triggerViews[trigger.id] = view
        } else {
            existing.bind(trigger)
            val params = existing.layoutParams as? WindowManager.LayoutParams ?: return
            val sizeChanged = params.width != widthPx || params.height != heightPx
            val moved = params.x != position.first || params.y != position.second
            if (sizeChanged || moved) {
                params.width = widthPx
                params.height = heightPx
                params.x = position.first
                params.y = position.second
                existing.windowX = position.first
                existing.windowY = position.second
                updateView(existing, params)
            }
        }
    }

    /** Moves a window while the user drags it. Nothing is persisted here. */
    fun moveTriggerWindow(view: FloatingTriggerView, x: Int, y: Int) {
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val clamped = clampToScreen(x, y, params.width, params.height)
        if (params.x == clamped.first && params.y == clamped.second) return
        params.x = clamped.first
        params.y = clamped.second
        view.windowX = clamped.first
        view.windowY = clamped.second
        updateView(view, params)
    }

    fun removeTriggerView(triggerId: String) {
        val view = triggerViews.remove(triggerId) ?: return
        removeView(view)
    }

    fun removeAll() {
        triggerViews.values.forEach { removeView(it) }
        triggerViews.clear()
    }

    /** Recalculates every overlay position from its normalized coordinate. */
    fun onScreenGeometryChanged(profile: ProfileConfig) {
        val metrics = CoordinateUtils.screenMetrics(context)
        profile.triggers.forEach { trigger ->
            if (trigger.normalizedX <= 0f && trigger.normalizedY <= 0f) return@forEach
            val widthPx = CoordinateUtils.dpToPx(context, trigger.widthDp)
            val heightPx = CoordinateUtils.dpToPx(context, trigger.heightDp)
            val x = CoordinateUtils.denormalize(trigger.normalizedX, metrics.widthPx).toInt()
            val y = CoordinateUtils.denormalize(trigger.normalizedY, metrics.heightPx).toInt()
            val clamped = clampToScreen(x, y, widthPx, heightPx)
            repository.updateTriggerPosition(
                triggerId = trigger.id,
                positionX = clamped.first,
                positionY = clamped.second,
                normalizedX = trigger.normalizedX,
                normalizedY = trigger.normalizedY
            )
        }
    }

    fun clampToScreen(x: Int, y: Int, width: Int, height: Int): Pair<Int, Int> {
        val metrics = CoordinateUtils.screenMetrics(context)
        val maxX = (metrics.widthPx - width).coerceAtLeast(0)
        val maxY = (metrics.heightPx - height).coerceAtLeast(0)
        return CoordinateUtils.clamp(x, 0, maxX) to CoordinateUtils.clamp(y, 0, maxY)
    }

    fun overlayParams(
        width: Int,
        height: Int,
        x: Int,
        y: Int,
        touchable: Boolean = true
    ): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return WindowManager.LayoutParams(
            width,
            height,
            PermissionUtils.overlayWindowType(),
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    fun addView(view: View, params: WindowManager.LayoutParams): Boolean = try {
        windowManager.addView(view, params)
        true
    } catch (error: Exception) {
        Log.e(TAG, "Unable to add overlay window", error)
        false
    }

    fun updateView(view: View, params: WindowManager.LayoutParams) {
        try {
            windowManager.updateViewLayout(view, params)
        } catch (error: Exception) {
            Log.w(TAG, "Unable to update overlay window", error)
        }
    }

    fun removeView(view: View) {
        try {
            windowManager.removeViewImmediate(view)
        } catch (error: Exception) {
            Log.w(TAG, "Unable to remove overlay window", error)
        }
    }

    companion object {
        private const val TAG = "OverlayManager"
    }
}
