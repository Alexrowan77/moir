package com.example.fastfloatingmacro.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.PointF
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.model.TargetConfig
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
    private val triggerListener: FloatingTriggerView.Listener,
    private val markerListener: TargetMarkerView.Listener
) {

    private val windowManager: WindowManager =
        context.getSystemService(WindowManager::class.java)

    private val triggerViews = LinkedHashMap<String, FloatingTriggerView>()
    private val markerViews = LinkedHashMap<String, TargetMarkerView>()

    var editMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            triggerViews.values.forEach { it.editMode = value }
            markerViews.values.forEach { it.editMode = value }
            controllerView?.setEditMode(value)
            refreshMarkerTouchFlags()
        }

    var performanceMode: Boolean = false
        set(value) {
            field = value
            triggerViews.values.forEach { it.performanceMode = value }
        }

    var showTouchFeedback: Boolean = true
        set(value) {
            field = value
            triggerViews.values.forEach { it.showTouchFeedback = value }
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
                showTouchFeedback = this@OverlayManager.showTouchFeedback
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
        markerViews.values.forEach { removeView(it) }
        markerViews.clear()
        hideController()
        hideCapture()
    }

    // ------------------------------------------------------------ target markers

    fun markerView(targetId: String): TargetMarkerView? = markerViews[targetId]

    /**
     * Hidden markers are removed from the window manager instead of being left in place as
     * invisible windows that could still receive touches.
     */
    fun syncTargets(profile: ProfileConfig) {
        val wanted = profile.targets.filter { it.visible }.associateBy { it.id }
        markerViews.keys.toList().forEach { id ->
            if (!wanted.containsKey(id)) removeMarkerView(id)
        }
        wanted.values.forEach { addOrUpdateMarker(it) }
    }

    private fun addOrUpdateMarker(target: TargetConfig) {
        val sizePx = CoordinateUtils.dpToPx(context, target.markerSizeDp)
        val width = markerWindowWidth(target, sizePx)
        val height = markerWindowHeight(target, sizePx)
        val x = (target.absoluteX - sizePx / 2f).toInt()
        val y = (target.absoluteY - sizePx / 2f).toInt()
        val position = clampMarkerWindow(x, y, sizePx)
        val touchable = editMode && !target.locked
        val existing = markerViews[target.id]
        if (existing == null) {
            val view = TargetMarkerView(context).apply {
                listener = markerListener
                editMode = this@OverlayManager.editMode
                markerSizePx = sizePx
                bind(target)
                windowX = position.first
                windowY = position.second
            }
            val params = overlayParams(width, height, position.first, position.second, touchable)
            if (!addView(view, params)) return
            markerViews[target.id] = view
        } else {
            existing.markerSizePx = sizePx
            existing.bind(target)
            val params = existing.layoutParams as? WindowManager.LayoutParams ?: return
            val expectedFlags = flagsFor(touchable)
            val changed = params.width != width || params.height != height ||
                params.x != position.first || params.y != position.second ||
                params.flags != expectedFlags
            if (changed) {
                params.width = width
                params.height = height
                params.x = position.first
                params.y = position.second
                params.flags = expectedFlags
                existing.windowX = position.first
                existing.windowY = position.second
                updateView(existing, params)
            }
        }
    }

    /**
     * A marker window is clamped by its click point, not by its whole window, so the coordinate
     * label never pushes a target away from the edge of the screen.
     */
    private fun clampMarkerWindow(x: Int, y: Int, sizePx: Int): Pair<Int, Int> {
        val metrics = CoordinateUtils.screenMetrics(context)
        val half = sizePx / 2
        val clampedX = CoordinateUtils.clamp(x, -half, metrics.widthPx - 1 - half)
        val clampedY = CoordinateUtils.clamp(y, -half, metrics.heightPx - 1 - half)
        return clampedX to clampedY
    }

    private fun markerWindowWidth(target: TargetConfig, sizePx: Int): Int =
        if (target.showCoordinates) {
            maxOf(sizePx, CoordinateUtils.dpToPx(context, MARKER_LABEL_WIDTH_DP))
        } else {
            sizePx
        }

    private fun markerWindowHeight(target: TargetConfig, sizePx: Int): Int =
        if (target.showCoordinates) sizePx + (sizePx * 0.45f).toInt() else sizePx

    fun moveMarkerWindow(view: TargetMarkerView, x: Int, y: Int) {
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val clamped = clampMarkerWindow(x, y, view.markerSizePx)
        if (params.x == clamped.first && params.y == clamped.second) return
        params.x = clamped.first
        params.y = clamped.second
        view.windowX = clamped.first
        view.windowY = clamped.second
        updateView(view, params)
    }

    /** Display coordinate that a marker window currently points at. */
    fun markerCentre(view: TargetMarkerView): PointF = PointF(
        view.windowX + view.markerSizePx / 2f,
        view.windowY + view.markerSizePx / 2f
    )

    fun removeMarkerView(targetId: String) {
        val view = markerViews.remove(targetId) ?: return
        removeView(view)
    }

    // ---------------------------------------------------------------- controller

    private var controllerView: FloatingControllerView? = null

    val isControllerVisible: Boolean get() = controllerView != null

    fun showController(profile: ProfileConfig, listener: FloatingControllerView.Listener) {
        if (controllerView != null) {
            applyControllerConfig(profile)
            return
        }
        val view = FloatingControllerView(context)
        view.listener = listener
        val width = controllerWidth(profile)
        val height = controllerHeight(profile)
        val position = clampToScreen(profile.controllerX, profile.controllerY, width, height)
        view.windowX = position.first
        view.windowY = position.second
        view.windowWidth = width
        view.windowHeight = height
        view.setLocked(profile.controllerLocked)
        view.setCollapsed(profile.controllerCollapsed)
        view.setOpacityProgress(profile.controllerOpacity)
        view.setEditMode(editMode)
        val params = overlayParams(width, height, position.first, position.second)
        if (!addView(view, params)) return
        controllerView = view
    }

    fun applyControllerConfig(profile: ProfileConfig) {
        val view = controllerView ?: return
        view.setLocked(profile.controllerLocked)
        view.setCollapsed(profile.controllerCollapsed)
        view.setOpacityProgress(profile.controllerOpacity)
        view.setEditMode(editMode)
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val width = controllerWidth(profile)
        val height = if (profile.controllerCollapsed) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            controllerHeight(profile)
        }
        val position = clampToScreen(
            profile.controllerX,
            profile.controllerY,
            width,
            if (height > 0) height else controllerHeight(profile)
        )
        if (params.width != width || params.height != height ||
            params.x != position.first || params.y != position.second
        ) {
            params.width = width
            params.height = height
            params.x = position.first
            params.y = position.second
            view.windowX = position.first
            view.windowY = position.second
            view.windowWidth = width
            if (height > 0) view.windowHeight = height
            updateView(view, params)
        }
    }

    fun moveController(x: Int, y: Int) {
        val view = controllerView ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val height = if (params.height > 0) params.height else view.height
        val clamped = clampToScreen(x, y, params.width, height)
        if (params.x == clamped.first && params.y == clamped.second) return
        params.x = clamped.first
        params.y = clamped.second
        view.windowX = clamped.first
        view.windowY = clamped.second
        updateView(view, params)
    }

    fun resizeController(width: Int, height: Int) {
        val view = controllerView ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val minWidth = CoordinateUtils.dpToPx(context, CONTROLLER_MIN_WIDTH_DP)
        val minHeight = CoordinateUtils.dpToPx(context, CONTROLLER_MIN_HEIGHT_DP)
        val metrics = CoordinateUtils.screenMetrics(context)
        params.width = width.coerceIn(minWidth, metrics.widthPx)
        params.height = height.coerceIn(minHeight, metrics.heightPx)
        view.windowWidth = params.width
        view.windowHeight = params.height
        updateView(view, params)
    }

    fun controllerView(): FloatingControllerView? = controllerView

    fun hideController() {
        val view = controllerView ?: return
        controllerView = null
        removeView(view)
    }

    private fun controllerWidth(profile: ProfileConfig): Int =
        (CoordinateUtils.dpToPx(context, CONTROLLER_WIDTH_DP) * profile.controllerScale).toInt()
            .coerceAtLeast(CoordinateUtils.dpToPx(context, CONTROLLER_MIN_WIDTH_DP))

    private fun controllerHeight(profile: ProfileConfig): Int =
        (CoordinateUtils.dpToPx(context, CONTROLLER_HEIGHT_DP) * profile.controllerScale).toInt()
            .coerceAtLeast(CoordinateUtils.dpToPx(context, CONTROLLER_MIN_HEIGHT_DP))

    // ------------------------------------------------------------ capture mode

    private var captureView: CoordinateCaptureView? = null

    val isCaptureVisible: Boolean get() = captureView != null

    fun showCapture(listener: CoordinateCaptureView.Listener) {
        if (captureView != null) return
        val view = CoordinateCaptureView(context)
        view.listener = listener
        val metrics = CoordinateUtils.screenMetrics(context)
        val params = overlayParams(metrics.widthPx, metrics.heightPx, 0, 0)
        if (!addView(view, params)) return
        captureView = view
    }

    fun updateCaptureCount(count: Int) {
        captureView?.setCapturedCount(count)
    }

    fun hideCapture() {
        val view = captureView ?: return
        captureView = null
        removeView(view)
    }

    private fun refreshMarkerTouchFlags() {
        markerViews.values.forEach { view ->
            val params = view.layoutParams as? WindowManager.LayoutParams ?: return@forEach
            val expected = flagsFor(editMode && !view.target.locked)
            if (params.flags != expected) {
                params.flags = expected
                updateView(view, params)
            }
        }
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
        profile.targets.forEach { target ->
            if (target.savedScreenWidth == metrics.widthPx &&
                target.savedScreenHeight == metrics.heightPx
            ) {
                return@forEach
            }
            val x = CoordinateUtils.denormalize(target.normalizedX, metrics.widthPx)
            val y = CoordinateUtils.denormalize(target.normalizedY, metrics.heightPx)
            repository.updateTargetPosition(
                targetId = target.id,
                absoluteX = x,
                absoluteY = y,
                normalizedX = target.normalizedX,
                normalizedY = target.normalizedY,
                screenWidth = metrics.widthPx,
                screenHeight = metrics.heightPx,
                orientation = metrics.orientation
            )
        }
    }

    fun clampToScreen(x: Int, y: Int, width: Int, height: Int): Pair<Int, Int> {
        val metrics = CoordinateUtils.screenMetrics(context)
        val maxX = (metrics.widthPx - width).coerceAtLeast(0)
        val maxY = (metrics.heightPx - height).coerceAtLeast(0)
        return CoordinateUtils.clamp(x, 0, maxX) to CoordinateUtils.clamp(y, 0, maxY)
    }

    private fun flagsFor(touchable: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return flags
    }

    fun overlayParams(
        width: Int,
        height: Int,
        x: Int,
        y: Int,
        touchable: Boolean = true
    ): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            width,
            height,
            PermissionUtils.overlayWindowType(),
            flagsFor(touchable),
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
        private const val MARKER_LABEL_WIDTH_DP = 96
        private const val CONTROLLER_WIDTH_DP = 250
        private const val CONTROLLER_HEIGHT_DP = 340
        private const val CONTROLLER_MIN_WIDTH_DP = 150
        private const val CONTROLLER_MIN_HEIGHT_DP = 60
    }
}
