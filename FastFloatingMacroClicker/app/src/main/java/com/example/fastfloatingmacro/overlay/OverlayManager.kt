package com.example.fastfloatingmacro.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import com.example.fastfloatingmacro.accessibility.ClickAccessibilityService
import com.example.fastfloatingmacro.accessibility.GestureCallback
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.macro.MacroExecutionEngine
import com.example.fastfloatingmacro.macro.MacroRunRequest
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.MacroTriggerMode
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.utility.CoordinateUtils
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class OverlayManager(
    private val context: Context,
    private val configRepository: ConfigRepository,
    private val engine: MacroExecutionEngine
) {
    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val triggerHandles = ConcurrentHashMap<String, OverlayWindowHandle>()
    private val targetHandles = ConcurrentHashMap<String, OverlayWindowHandle>()
    private var editControllerHandle: OverlayWindowHandle? = null
    private var macroControllerHandle: OverlayWindowHandle? = null
    private var emergencyStopHandle: OverlayWindowHandle? = null

    private val toggleRunning = ConcurrentHashMap<String, Boolean>()
    private val pauseResumePhase = ConcurrentHashMap<String, Int>()

    fun showAllFromMemory() {
        removeAllOverlaysOnly()
        val profile = configRepository.getActiveProfileOrNull() ?: return
        profile.triggers.filter { it.visible }.forEach { addOrUpdateTrigger(it) }
        profile.targets.filter { it.visible }.forEach { addOrUpdateTarget(it) }
        showEditController(profile.editController.visible)
        showMacroController(profile.macroController.visible)
        showEmergencyStopButton()
        applyEditMode(configRepository.editMode)
    }

    fun applyEditMode(enabled: Boolean) {
        configRepository.editMode = enabled
        triggerHandles.values.forEach { handle ->
            (handle.view as? FloatingTriggerView)?.editMode = enabled
        }
        targetHandles.values.forEach { handle ->
            val marker = handle.view as? TargetMarkerView ?: return@forEach
            marker.editMode = enabled
            val flags = if (enabled && !marker.config.locked) {
                standardFlags()
            } else {
                standardFlags() or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
            handle.updateFlags(flags)
        }
        (editControllerHandle?.view as? FloatingControllerView)
            ?.setStatusText(if (enabled) "Edit Mode ON" else "Edit Mode OFF")
    }

    fun addOrUpdateTrigger(config: TriggerConfig) {
        val existing = triggerHandles[config.id]
        if (existing != null) {
            val view = existing.view as FloatingTriggerView
            view.config = config
            existing.setPosition(config.positionX, config.positionY)
            if (!config.visible) {
                removeTrigger(config.id)
            }
            return
        }
        if (!config.visible) return
        val view = FloatingTriggerView(context, config).apply {
            editMode = configRepository.editMode
            listener = triggerListener
        }
        val width = dp(config.widthDp)
        val height = dp(config.heightDp)
        val params = baseParams(width, height).apply {
            gravity = Gravity.TOP or Gravity.START
            x = config.positionX
            y = config.positionY
        }
        windowManager.addView(view, params)
        val handle = OverlayWindowHandle(view, params, windowManager)
        view.tag = handle
        triggerHandles[config.id] = handle
    }

    fun removeTrigger(triggerId: String) {
        triggerHandles.remove(triggerId)?.let { handle ->
            runCatching { windowManager.removeView(handle.view) }
        }
    }

    fun addOrUpdateTarget(config: TargetConfig) {
        val existing = targetHandles[config.id]
        if (existing != null) {
            val view = existing.view as TargetMarkerView
            view.config = config
            val size = dp(config.markerSizeDp)
            val x = (config.absoluteX - size / 2f).toInt()
            val y = (config.absoluteY - size / 2f).toInt()
            existing.setPosition(x, y)
            if (!config.visible) {
                removeTarget(config.id)
            }
            return
        }
        if (!config.visible) return
        val view = TargetMarkerView(context, config).apply {
            editMode = configRepository.editMode
            listener = targetListener
        }
        val size = dp(config.markerSizeDp)
        val params = baseParams(size, size + dp(28)).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (config.absoluteX - size / 2f).toInt()
            y = (config.absoluteY - size / 2f).toInt()
            if (!configRepository.editMode || config.locked) {
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
        }
        windowManager.addView(view, params)
        val handle = OverlayWindowHandle(view, params, windowManager)
        view.tag = handle
        targetHandles[config.id] = handle
    }

    fun removeTarget(targetId: String) {
        targetHandles.remove(targetId)?.let { handle ->
            runCatching { windowManager.removeView(handle.view) }
        }
    }

    fun showAllTargets() {
        configRepository.getActiveProfileOrNull()?.targets?.forEach { target ->
            scope.launch(Dispatchers.IO) {
                val updated = target.copy(visible = true)
                configRepository.upsertTarget(updated)
                launch(Dispatchers.Main) { addOrUpdateTarget(updated) }
            }
        }
    }

    fun hideAllTargets() {
        targetHandles.keys.toList().forEach { removeTarget(it) }
        scope.launch(Dispatchers.IO) {
            configRepository.getActiveProfileOrNull()?.targets?.forEach { target ->
                configRepository.upsertTarget(target.copy(visible = false))
            }
        }
    }

    fun lockAll() {
        scope.launch(Dispatchers.IO) {
            configRepository.updateActiveProfile { profile ->
                profile.copy(
                    triggers = profile.triggers.map { it.copy(locked = true) },
                    targets = profile.targets.map { it.copy(locked = true) }
                )
            }
            launch(Dispatchers.Main) { showAllFromMemory() }
        }
    }

    fun unlockAll() {
        scope.launch(Dispatchers.IO) {
            configRepository.updateActiveProfile { profile ->
                profile.copy(
                    triggers = profile.triggers.map { it.copy(locked = false) },
                    targets = profile.targets.map { it.copy(locked = false) }
                )
            }
            launch(Dispatchers.Main) { showAllFromMemory() }
        }
    }

    fun clearRunningIndicators() {
        triggerHandles.values.forEach { handle ->
            (handle.view as? FloatingTriggerView)?.applyVisualPress(false)
        }
    }

    fun removeAll() {
        removeAllOverlaysOnly()
    }

    private fun removeAllOverlaysOnly() {
        triggerHandles.keys.toList().forEach { removeTrigger(it) }
        targetHandles.keys.toList().forEach { removeTarget(it) }
        editControllerHandle?.let { runCatching { windowManager.removeView(it.view) } }
        editControllerHandle = null
        macroControllerHandle?.let { runCatching { windowManager.removeView(it.view) } }
        macroControllerHandle = null
        emergencyStopHandle?.let { runCatching { windowManager.removeView(it.view) } }
        emergencyStopHandle = null
    }

    private fun showEditController(visible: Boolean) {
        editControllerHandle?.let { runCatching { windowManager.removeView(it.view) } }
        editControllerHandle = null
        if (!visible) return
        val state = configRepository.getActiveProfileOrNull()?.editController ?: return
        val view = FloatingControllerView(
            context,
            "Edit Controller",
            listOf(
                "Edit Mode On/Off" to {
                    applyEditMode(!configRepository.editMode)
                },
                "Add Trigger" to { addTrigger() },
                "Add Target" to { addTargetAtCenter() },
                "Show All Targets" to { showAllTargets() },
                "Hide All Targets" to { hideAllTargets() },
                "Lock All" to { lockAll() },
                "Unlock All" to { unlockAll() },
                "Save Layout" to {
                    Toast.makeText(context, "Layout saved", Toast.LENGTH_SHORT).show()
                },
                "Stop All Macros" to { engine.emergencyStop("Stopped from edit controller") },
                "Close Controller" to {
                    editControllerHandle?.let { runCatching { windowManager.removeView(it.view) } }
                    editControllerHandle = null
                }
            )
        ).apply {
            alpha = state.opacity
            locked = state.locked
            collapsed = state.collapsed
            moveListener = object : FloatingControllerView.MoveListener {
                override fun onMoveEnd(x: Int, y: Int) {
                    scope.launch(Dispatchers.IO) {
                        configRepository.setEditController(state.copy(x = x, y = y))
                    }
                }
            }
        }
        val params = baseParams(dp(state.widthDp), WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = state.x
            y = state.y
        }
        windowManager.addView(view, params)
        val handle = OverlayWindowHandle(view, params, windowManager)
        view.tag = handle
        editControllerHandle = handle
    }

    private fun showMacroController(visible: Boolean) {
        macroControllerHandle?.let { runCatching { windowManager.removeView(it.view) } }
        macroControllerHandle = null
        if (!visible) return
        val state = configRepository.getActiveProfileOrNull()?.macroController ?: return
        val view = FloatingControllerView(
            context,
            "Macro Controller",
            listOf(
                "Start" to { /* selected via trigger */ },
                "Pause" to { engine.pause() },
                "Resume" to { engine.resume() },
                "Stop" to { engine.emergencyStop("Stopped from macro controller") },
                "Close" to {
                    macroControllerHandle?.let { runCatching { windowManager.removeView(it.view) } }
                    macroControllerHandle = null
                }
            )
        ).apply {
            alpha = state.opacity
            locked = state.locked
            collapsed = state.collapsed
            moveListener = object : FloatingControllerView.MoveListener {
                override fun onMoveEnd(x: Int, y: Int) {
                    scope.launch(Dispatchers.IO) {
                        configRepository.setMacroController(state.copy(x = x, y = y))
                    }
                }
            }
        }
        val params = baseParams(dp(state.widthDp), WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = state.x
            y = state.y
        }
        windowManager.addView(view, params)
        val handle = OverlayWindowHandle(view, params, windowManager)
        view.tag = handle
        macroControllerHandle = handle
    }

    fun updateMacroControllerStatus(text: String) {
        (macroControllerHandle?.view as? FloatingControllerView)?.setStatusText(text)
    }

    private fun showEmergencyStopButton() {
        emergencyStopHandle?.let { runCatching { windowManager.removeView(it.view) } }
        val view = FloatingTriggerView(
            context,
            TriggerConfig(
                id = "emergency-stop",
                name = "Stop",
                label = "STOP",
                triggerNumber = 0,
                positionX = 24,
                positionY = 120,
                normalizedX = 0f,
                normalizedY = 0f,
                screenWidthWhenSaved = 1,
                screenHeightWhenSaved = 1,
                orientationWhenSaved = 1,
                backgroundColor = 0xFF922B21,
                widthDp = 64,
                heightDp = 64
            )
        ).apply {
            listener = object : FloatingTriggerView.Listener {
                override fun onTap(triggerId: String, motionEventTimeNanos: Long) {
                    engine.emergencyStop("Emergency floating stop")
                }

                override fun onLongPress(triggerId: String) = Unit
                override fun onHoldStart(triggerId: String, motionEventTimeNanos: Long) = Unit
                override fun onHoldEnd(triggerId: String) = Unit
                override fun onDragEnd(triggerId: String, rawX: Int, rawY: Int) = Unit
                override fun onSelected(triggerId: String) = Unit
            }
        }
        val params = baseParams(dp(64), dp(64)).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 120
        }
        windowManager.addView(view, params)
        val handle = OverlayWindowHandle(view, params, windowManager)
        view.tag = handle
        emergencyStopHandle = handle
    }

    fun addTrigger() {
        scope.launch(Dispatchers.IO) {
            val profile = configRepository.getActiveProfileOrNull() ?: return@launch
            if (profile.triggers.size >= MacroConstants.MAX_TRIGGERS) return@launch
            val number = (profile.triggers.maxOfOrNull { it.triggerNumber } ?: 0) + 1
            val trigger = configRepository.createDefaultTrigger(number)
            configRepository.upsertTrigger(trigger)
            launch(Dispatchers.Main) { addOrUpdateTrigger(trigger) }
        }
    }

    fun addTargetAtCenter() {
        scope.launch(Dispatchers.IO) {
            val metrics = CoordinateUtils.getUsableScreenMetrics(context)
            val profile = configRepository.getActiveProfileOrNull() ?: return@launch
            val number = (profile.targets.maxOfOrNull { it.number } ?: 0) + 1
            val target = configRepository.createDefaultTarget(
                number,
                metrics.width / 2f,
                metrics.height / 2f
            )
            configRepository.upsertTarget(target)
            launch(Dispatchers.Main) { addOrUpdateTarget(target) }
        }
    }

    fun ensureDefaultTriggerIfEmpty() {
        scope.launch(Dispatchers.IO) {
            val profile = configRepository.getActiveProfileOrNull() ?: return@launch
            if (profile.triggers.isNotEmpty()) {
                launch(Dispatchers.Main) { showAllFromMemory() }
                return@launch
            }
            val trigger = configRepository.createDefaultTrigger(1)
            val metrics = CoordinateUtils.getUsableScreenMetrics(context)
            val target = configRepository.createDefaultTarget(
                1,
                metrics.width * 0.5f,
                metrics.height * 0.5f
            )
            val linked = trigger.copy(targetId = target.id, triggerMode = MacroTriggerMode.ONE_TAP)
            configRepository.upsertTarget(target)
            configRepository.upsertTrigger(linked)
            launch(Dispatchers.Main) { showAllFromMemory() }
        }
    }

    private val triggerListener = object : FloatingTriggerView.Listener {
        override fun onTap(triggerId: String, motionEventTimeNanos: Long) {
            val trigger = configRepository.triggersById[triggerId] ?: return
            if (configRepository.editMode) return
            dispatchTrigger(trigger, motionEventTimeNanos, pressed = false)
        }

        override fun onLongPress(triggerId: String) {
            if (configRepository.editMode) {
                Toast.makeText(context, "Edit trigger in Manage Triggers", Toast.LENGTH_SHORT).show()
            }
        }

        override fun onHoldStart(triggerId: String, motionEventTimeNanos: Long) {
            val trigger = configRepository.triggersById[triggerId] ?: return
            dispatchTrigger(trigger, motionEventTimeNanos, pressed = true)
        }

        override fun onHoldEnd(triggerId: String) {
            engine.notifyHoldReleased()
        }

        override fun onDragEnd(triggerId: String, rawX: Int, rawY: Int) {
            val current = configRepository.triggersById[triggerId] ?: return
            val metrics = CoordinateUtils.getUsableScreenMetrics(context)
            val (cx, cy) = CoordinateUtils.clampToScreen(
                rawX,
                rawY,
                dp(current.widthDp),
                dp(current.heightDp),
                metrics
            )
            val (nx, ny) = CoordinateUtils.normalize(cx.toFloat(), cy.toFloat(), metrics)
            val updated = current.copy(
                positionX = cx,
                positionY = cy,
                normalizedX = nx,
                normalizedY = ny,
                screenWidthWhenSaved = metrics.width,
                screenHeightWhenSaved = metrics.height,
                orientationWhenSaved = metrics.orientation
            )
            scope.launch(Dispatchers.IO) {
                configRepository.upsertTrigger(updated)
            }
            (triggerHandles[triggerId]?.view as? FloatingTriggerView)?.config = updated
        }

        override fun onSelected(triggerId: String) {
            Toast.makeText(context, "Selected trigger", Toast.LENGTH_SHORT).show()
        }
    }

    private val targetListener = object : TargetMarkerView.Listener {
        override fun onDragEnd(targetId: String, centerX: Float, centerY: Float) {
            val current = configRepository.targetsById[targetId] ?: return
            val metrics = CoordinateUtils.getUsableScreenMetrics(context)
            val x = centerX.coerceIn(0f, metrics.width.toFloat())
            val y = centerY.coerceIn(0f, metrics.height.toFloat())
            val (nx, ny) = CoordinateUtils.normalize(x, y, metrics)
            val updated = current.copy(
                absoluteX = x,
                absoluteY = y,
                normalizedX = nx,
                normalizedY = ny,
                screenWidthWhenSaved = metrics.width,
                screenHeightWhenSaved = metrics.height,
                orientationWhenSaved = metrics.orientation
            )
            scope.launch(Dispatchers.IO) {
                configRepository.upsertTarget(updated)
                // Keep assigned triggers pointing at updated coordinate through target id.
            }
            addOrUpdateTarget(updated)
        }

        override fun onSelected(targetId: String) {
            Toast.makeText(context, "Selected target", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dispatchTrigger(
        trigger: TriggerConfig,
        motionEventNanos: Long,
        pressed: Boolean
    ) {
        val service = ClickAccessibilityService.instance
        if (service == null) {
            Toast.makeText(context, "Accessibility service not connected", Toast.LENGTH_SHORT).show()
            return
        }

        when (trigger.triggerMode) {
            MacroTriggerMode.ONE_TAP,
            MacroTriggerMode.DOUBLE_TAP,
            MacroTriggerMode.LONG_PRESS,
            MacroTriggerMode.REPEATED_TAPS -> {
                performDirectTap(trigger, motionEventNanos)
            }
            MacroTriggerMode.TOGGLE -> {
                val running = toggleRunning[trigger.id] == true
                if (running) {
                    engine.emergencyStop("Toggle stop")
                    toggleRunning[trigger.id] = false
                } else {
                    startAssignedMacro(trigger, motionEventNanos)
                    toggleRunning[trigger.id] = true
                }
            }
            MacroTriggerMode.PAUSE_RESUME -> {
                val phase = pauseResumePhase[trigger.id] ?: 0
                when (phase % 3) {
                    0 -> {
                        startAssignedMacro(trigger, motionEventNanos)
                        pauseResumePhase[trigger.id] = 1
                    }
                    1 -> {
                        engine.pause()
                        pauseResumePhase[trigger.id] = 2
                    }
                    else -> {
                        engine.resume()
                        pauseResumePhase[trigger.id] = 1
                    }
                }
            }
            MacroTriggerMode.HOLD_TO_RUN -> {
                if (pressed) startAssignedMacro(trigger, motionEventNanos)
            }
            MacroTriggerMode.RUN_ONCE,
            MacroTriggerMode.FIXED_REPEAT,
            MacroTriggerMode.INFINITE_REPEAT -> {
                startAssignedMacro(trigger, motionEventNanos)
            }
        }
    }

    private fun startAssignedMacro(trigger: TriggerConfig, motionEventNanos: Long) {
        val macroId = trigger.macroId
        val macro: MacroConfig? = if (macroId != null) {
            configRepository.macrosById[macroId]
        } else {
            null
        }
        if (macro != null) {
            engine.start(
                MacroRunRequest(
                    macro = macro,
                    triggerId = trigger.id,
                    motionEventNanos = motionEventNanos,
                    mode = trigger.triggerMode,
                    fixedRepeatCount = trigger.fixedMacroRepeatCount
                )
            )
            return
        }
        // Fallback: single tap at assigned target for triggers without macros.
        performDirectTap(trigger, motionEventNanos)
    }

    private fun performDirectTap(trigger: TriggerConfig, motionEventNanos: Long) {
        val targetId = trigger.targetId ?: return
        val target = configRepository.targetsById[targetId] ?: return
        val metrics = CoordinateUtils.getUsableScreenMetrics(context)
        val (x, y) = CoordinateUtils.denormalize(target.normalizedX, target.normalizedY, metrics)
        val service = ClickAccessibilityService.instance ?: return
        val dispatchStart = TimeUtils.monoNanos()
        service.tap(
            x,
            y,
            MacroConstants.DEFAULT_TAP_DURATION_MS,
            object : GestureCallback {
                override fun onDispatched(dispatchNanos: Long) {
                    if (!configRepository.performanceMode) {
                        val latency = TimeUtils.nanosToMillis(dispatchNanos - motionEventNanos)
                        android.util.Log.i(
                            "FastTrigger",
                            "trigger-to-dispatch=${"%.3f".format(latency)}ms wakeDelta=${
                                "%.3f".format(TimeUtils.nanosToMillis(dispatchStart - motionEventNanos))
                            }ms"
                        )
                    }
                }

                override fun onCompleted(completionNanos: Long) = Unit
                override fun onCancelled(completionNanos: Long) = Unit
                override fun onFailedToDispatch(reason: String) {
                    Toast.makeText(context, "Tap failed: $reason", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun baseParams(width: Int, height: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            width,
            height,
            type,
            standardFlags(),
            PixelFormat.TRANSLUCENT
        )
    }

    private fun standardFlags(): Int {
        return WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}
