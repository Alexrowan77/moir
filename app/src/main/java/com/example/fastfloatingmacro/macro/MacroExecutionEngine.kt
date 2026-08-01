package com.example.fastfloatingmacro.macro

import android.content.Context
import android.graphics.PointF
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import com.example.fastfloatingmacro.accessibility.ClickAccessibilityService
import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.AppSettings
import com.example.fastfloatingmacro.model.CoordinateMode
import com.example.fastfloatingmacro.model.FailureBehaviour
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.LateActionBehaviour
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.MacroTimingMode
import com.example.fastfloatingmacro.model.MacroTriggerMode
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.model.RepeatBlockMode
import com.example.fastfloatingmacro.model.TriggerBehaviour
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.utility.CoordinateUtils
import com.example.fastfloatingmacro.utility.PermissionUtils
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * The single macro execution queue.
 *
 * Everything that touches the screen runs on one dedicated [HandlerThread]. A trigger press only
 * posts a message to that thread: no storage access, no JSON parsing, no activity start.
 *
 * Every execution has a unique id. Stop invalidates the id, clears the queue and bumps the
 * executor generation, so a gesture callback that arrives afterwards cannot restart anything.
 */
class MacroExecutionEngine(
    private val appContext: Context,
    private val repository: ConfigRepository
) : ClickAccessibilityService.Listener {

    private val thread = HandlerThread("MacroExecution", Process.THREAD_PRIORITY_URGENT_DISPLAY)
    private val handler: Handler
    private val timing: MacroTimingController
    private val executor: MacroActionExecutor
    private val executionIds = AtomicLong(0L)

    private val statusState = MutableStateFlow(MacroExecutionStatus())
    val status: StateFlow<MacroExecutionStatus> = statusState

    private val reportFlow = MutableSharedFlow<TimingReport>(replay = 1, extraBufferCapacity = 16)
    val reports: SharedFlow<TimingReport> = reportFlow

    @Volatile
    var performanceMode: Boolean = false

    @Volatile
    private var cache = ExecutionCache()

    /** Only touched on the macro thread. */
    private var execution: Execution? = null

    @Volatile
    private var heldTriggerId: String? = null

    init {
        thread.start()
        handler = Handler(thread.looper)
        timing = MacroTimingController(handler)
        executor = MacroActionExecutor({ ClickAccessibilityService.dispatcher() }, handler, timing)
        ClickAccessibilityService.addListener(this)
    }

    val isBusy: Boolean get() = statusState.value.isActive

    // ------------------------------------------------------------------- cache

    /**
     * Rebuilds the in-memory execution data. Called whenever the configuration changes so that a
     * trigger press never has to resolve anything.
     */
    fun updateCache(profile: ProfileConfig, settings: AppSettings) {
        performanceMode = settings.performanceMode
        executor.allowGestureBatching = settings.performanceMode
        timing.highPrecision = settings.highPrecisionTiming
        val metrics = CoordinateUtils.screenMetrics(appContext)
        val points = profile.targets.associate { target ->
            target.id to PointF(target.absoluteX, target.absoluteY)
        }
        val macros = profile.macros.associateBy { it.id }
        val triggerMacros = HashMap<String, MacroConfig>(profile.triggers.size)
        profile.triggers.forEach { trigger ->
            val macro = macroForTrigger(trigger, macros)
            if (macro != null) triggerMacros[trigger.id] = macro
        }
        cache = ExecutionCache(
            triggerMacros = triggerMacros,
            macros = macros,
            points = points,
            screenWidth = metrics.widthPx,
            screenHeight = metrics.heightPx
        )
    }

    /**
     * Coordinate triggers run a small macro built once and kept in memory, so all trigger types
     * take exactly the same fast path through the engine.
     */
    private fun macroForTrigger(
        trigger: TriggerConfig,
        macros: Map<String, MacroConfig>
    ): MacroConfig? {
        if (trigger.behaviour == TriggerBehaviour.RUN_MACRO) {
            return trigger.macroId?.let { macros[it] }
        }
        val targetId = trigger.targetId ?: return null
        val target = ActionTarget(targetId = targetId, coordinateMode = CoordinateMode.ABSOLUTE)
        val action: MacroAction = when (trigger.behaviour) {
            TriggerBehaviour.SINGLE_TAP -> MacroAction.TapAction(
                id = trigger.id + ":tap",
                label = trigger.name,
                target = target,
                tapDurationMs = trigger.tapDurationMs,
                delayAfterMs = 0L
            )

            TriggerBehaviour.DOUBLE_TAP -> MacroAction.DoubleTapAction(
                id = trigger.id + ":doubleTap",
                label = trigger.name,
                target = target,
                firstTapDurationMs = trigger.tapDurationMs,
                intervalMs = trigger.doubleTapIntervalMs,
                secondTapDurationMs = trigger.tapDurationMs,
                delayAfterMs = 0L
            )

            TriggerBehaviour.LONG_PRESS -> MacroAction.LongPressAction(
                id = trigger.id + ":longPress",
                label = trigger.name,
                target = target,
                holdDurationMs = trigger.longPressDurationMs,
                delayAfterMs = 0L
            )

            TriggerBehaviour.REPEATED_TAP -> MacroAction.RepeatedTapAction(
                id = trigger.id + ":repeatedTap",
                label = trigger.name,
                target = target,
                tapCount = trigger.repeatedTapCount,
                tapDurationMs = trigger.tapDurationMs,
                intervalMs = trigger.repeatedTapIntervalMs,
                delayAfterMs = 0L
            )

            TriggerBehaviour.RUN_MACRO -> return null
        }
        return MacroConfig(
            id = trigger.id + ":builtin",
            name = trigger.name,
            actions = listOf(action),
            triggerMode = trigger.triggerMode,
            defaultIntervalMs = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
            repeatCount = 1,
            maximumRuntimeMs = MacroConstants.DEFAULT_MAXIMUM_RUNTIME_MS
        )
    }

    // ---------------------------------------------------------- trigger presses

    /** Fast path. Runs on the thread that received the touch and only posts a message. */
    fun onTriggerPressed(trigger: TriggerConfig, pressNanos: Long) {
        val macro = cache.triggerMacros[trigger.id]
        if (macro == null) {
            publishMessage("Trigger ${trigger.triggerNumber} has no target or macro assigned")
            return
        }
        when (trigger.triggerMode) {
            MacroTriggerMode.RUN_ONCE -> startMacro(macro, trigger.id, 1, false, pressNanos)
            MacroTriggerMode.FIXED_REPEAT -> startMacro(
                macro,
                trigger.id,
                trigger.macroRepeatCount,
                false,
                pressNanos
            )

            MacroTriggerMode.HOLD_TO_RUN -> {
                heldTriggerId = trigger.id
                startMacro(macro, trigger.id, Int.MAX_VALUE, true, pressNanos)
            }

            MacroTriggerMode.TOGGLE -> {
                val current = statusState.value
                if (current.isActive && current.triggerId == trigger.id) {
                    stopAll(StopReason.TRIGGER_PRESSED_AGAIN)
                } else {
                    startMacro(macro, trigger.id, macro.repeatCount, macro.repeatForever, pressNanos)
                }
            }

            MacroTriggerMode.START_PAUSE_RESUME -> {
                val current = statusState.value
                when {
                    !current.isActive ->
                        startMacro(macro, trigger.id, macro.repeatCount, macro.repeatForever, pressNanos)

                    current.state == MacroExecutionState.PAUSED -> resume()
                    else -> pause()
                }
            }

            MacroTriggerMode.INFINITE_REPEAT -> {
                val current = statusState.value
                if (current.isActive && current.triggerId == trigger.id) {
                    stopAll(StopReason.TRIGGER_PRESSED_AGAIN)
                } else {
                    startMacro(macro, trigger.id, Int.MAX_VALUE, true, pressNanos)
                }
            }
        }
    }

    fun onTriggerReleased(trigger: TriggerConfig) {
        if (heldTriggerId == trigger.id) {
            heldTriggerId = null
            stopAll(StopReason.TRIGGER_RELEASED)
        }
    }

    /** Used by the macro editor test buttons and by the floating controller. */
    fun startMacroById(macroId: String, repeatCount: Int? = null, startAtIndex: Int = 0) {
        val macro = cache.macros[macroId] ?: return
        startMacro(
            macro = macro,
            triggerId = null,
            repeatCount = repeatCount ?: macro.repeatCount,
            repeatForever = repeatCount == null && macro.repeatForever,
            pressNanos = TimeUtils.nowNanos(),
            startAtIndex = startAtIndex
        )
    }

    fun startMacro(
        macro: MacroConfig,
        triggerId: String?,
        repeatCount: Int,
        repeatForever: Boolean,
        pressNanos: Long,
        startAtIndex: Int = 0
    ) {
        handler.post {
            beginExecution(macro, triggerId, repeatCount, repeatForever, pressNanos, startAtIndex)
        }
    }

    fun pause() {
        handler.post {
            val exec = execution ?: return@post
            if (exec.paused) return@post
            exec.paused = true
            timing.highPrecision = false
            timing.cancelPending()
            publishState(MacroExecutionState.PAUSED, exec)
        }
    }

    fun resume() {
        handler.post {
            val exec = execution ?: return@post
            if (!exec.paused) return@post
            exec.paused = false
            timing.highPrecision = repository.snapshot.settings.highPrecisionTiming
            publishState(MacroExecutionState.RUNNING, exec)
            if (exec.advancePending) {
                exec.advancePending = false
                advance(exec, exec.pendingIntervalMs)
            } else {
                scheduleStep(exec, 0L)
            }
        }
    }

    fun togglePause() {
        if (statusState.value.state == MacroExecutionState.PAUSED) resume() else pause()
    }

    /**
     * Emergency stop. Invalidates the execution id first so that any callback still in flight is
     * ignored, then clears the queue.
     */
    fun stopAll(reason: StopReason) {
        heldTriggerId = null
        timing.running = false
        timing.highPrecision = false
        executor.cancel()
        timing.cancelPending()
        handler.removeCallbacksAndMessages(null)
        handler.post { finish(reason) }
    }

    fun shutdown() {
        stopAll(StopReason.SERVICE_TERMINATED)
        ClickAccessibilityService.removeListener(this)
        handler.post { thread.quitSafely() }
    }

    override fun onAccessibilityServiceDisconnected() {
        if (statusState.value.isActive) stopAll(StopReason.ACCESSIBILITY_SERVICE_LOST)
    }

    // ------------------------------------------------------------- engine core

    private fun beginExecution(
        macro: MacroConfig,
        triggerId: String?,
        repeatCount: Int,
        repeatForever: Boolean,
        pressNanos: Long,
        startAtIndex: Int
    ) {
        if (execution != null) {
            publishMessage("Another macro is already running")
            return
        }
        val actions = macro.actions.filter { it.enabled }
        if (actions.isEmpty()) {
            publishMessage("Macro \"${macro.name}\" has no enabled actions")
            return
        }
        if (!ClickAccessibilityService.isConnected) {
            publishMessage("Enable the accessibility service before running a macro")
            return
        }
        if (!PermissionUtils.hasOverlayPermission(appContext)) {
            publishMessage("The draw over other apps permission was removed")
            return
        }
        val executionId = executionIds.incrementAndGet()
        val startNanos = TimeUtils.nowNanos()
        val loops = when {
            repeatForever -> Int.MAX_VALUE
            else -> repeatCount.coerceIn(1, MacroConstants.MAXIMUM_REPEAT_COUNT)
        }
        val statistics = MacroTimingStatistics(
            executionId = executionId,
            macroId = macro.id,
            macroName = macro.name,
            requestedIntervalMs = macro.defaultIntervalMs,
            triggerPressNanos = pressNanos,
            startNanos = startNanos,
            startWallClockMs = TimeUtils.nowWallClockMillis()
        )
        val frame = Frame(
            actions = actions,
            totalLoops = loops,
            delayAfterLoopMs = macro.delayAfterEachLoopMs,
            index = startAtIndex.coerceIn(0, actions.size - 1)
        )
        val exec = Execution(
            id = executionId,
            macro = macro,
            triggerId = triggerId,
            startNanos = startNanos,
            statistics = statistics,
            points = cache.points
        )
        exec.frames.addLast(frame)
        execution = exec
        timing.running = true
        timing.highPrecision = repository.snapshot.settings.highPrecisionTiming
        publishState(MacroExecutionState.PREPARING, exec)
        publishState(MacroExecutionState.RUNNING, exec)
        exec.statistics.addRequestedDuration(macro.initialDelayMs)
        exec.scheduleStartNanos = TimeUtils.nowNanos()
        exec.plannedStartNanos = TimeUtils.nowNanos() +
            TimeUtils.millisToNanos(macro.initialDelayMs)
        timing.scheduleDelay(macro.initialDelayMs) { step(executionId) }
    }

    private fun scheduleStep(exec: Execution, delayMs: Long) {
        exec.pendingIntervalMs = delayMs
        exec.scheduleStartNanos = TimeUtils.nowNanos()
        exec.statistics.addRequestedDuration(delayMs)
        val id = exec.id
        timing.scheduleDelay(delayMs) { step(id) }
    }

    private fun step(executionId: Long) {
        val exec = execution ?: return
        if (exec.id != executionId) return
        if (exec.stopRequested) {
            finish(exec.stopReason ?: StopReason.USER_STOP)
            return
        }
        if (exec.paused) {
            exec.stepPending = true
            return
        }
        val runtimeMs = TimeUtils.nanosToMillis(TimeUtils.nowNanos() - exec.startNanos)
        val limit = exec.macro.maximumRuntimeMs.coerceAtMost(MacroConstants.MAXIMUM_ALLOWED_RUNTIME_MS)
        if (limit > 0L && runtimeMs >= limit) {
            finish(StopReason.MAXIMUM_RUNTIME_REACHED)
            return
        }
        val frame = exec.frames.lastOrNull()
        if (frame == null) {
            finish(StopReason.COMPLETED)
            return
        }
        if (frame.index >= frame.actions.size) {
            onFrameEnd(exec, frame)
            return
        }
        val action = frame.actions[frame.index]
        publishProgress(exec, frame)
        runAction(exec, frame, action)
    }

    private fun onFrameEnd(exec: Execution, frame: Frame) {
        frame.loop++
        if (moreLoopsWanted(frame)) {
            if (!PermissionUtils.hasOverlayPermission(appContext)) {
                finish(StopReason.OVERLAY_PERMISSION_LOST)
                return
            }
            frame.index = 0
            scheduleStep(exec, frame.delayAfterLoopMs + frame.delayBeforeLoopMs)
            return
        }
        exec.frames.removeLast()
        frame.calledMacroId?.let { exec.macroStack.remove(it) }
        if (exec.frames.isEmpty()) {
            finish(StopReason.COMPLETED)
        } else {
            val parent = exec.frames.last()
            parent.index++
            scheduleStep(exec, frame.parentDelayAfterMs)
        }
    }

    private fun moreLoopsWanted(frame: Frame): Boolean {
        if (TimeUtils.nowNanos() >= frame.deadlineNanos) return false
        return when (frame.mode) {
            null, RepeatBlockMode.FIXED_LOOPS -> frame.loop < frame.totalLoops
            RepeatBlockMode.FOR_DURATION -> true
            RepeatBlockMode.UNTIL_STOPPED,
            RepeatBlockMode.WHILE_TRIGGER_HELD,
            RepeatBlockMode.UNTIL_TRIGGER_PRESSED_AGAIN -> true
        }
    }

    private fun runAction(exec: Execution, frame: Frame, action: MacroAction) {
        val scheduled = exec.macro.timingMode == MacroTimingMode.SCHEDULED_START
        val plannedStartNanos = if (scheduled) {
            exec.plannedStartNanos + TimeUtils.millisToNanos(action.delayBeforeMs)
        } else {
            TimeUtils.nowNanos() + TimeUtils.millisToNanos(action.delayBeforeMs)
        }
        exec.currentPlannedStartNanos = plannedStartNanos
        exec.statistics.addRequestedDuration(action.delayBeforeMs)
        exec.scheduleStartNanos = TimeUtils.nowNanos()
        val executionId = exec.id
        val onWake: (Long) -> Unit = { wakeNanos ->
            val current = execution
            if (current != null && current.id == executionId) {
                when {
                    current.stopRequested -> finish(current.stopReason ?: StopReason.USER_STOP)
                    current.paused -> current.stepPending = true
                    else -> {
                        val late = scheduled &&
                            wakeNanos > plannedStartNanos + LATE_TOLERANCE_NANOS
                        current.currentActionLate = late
                        val runNow = !late || handleLateAction(current, frame, action, wakeNanos)
                        if (runNow) {
                            when (action) {
                                is MacroAction.WaitAction ->
                                    executeWait(current, frame, action, wakeNanos)

                                is MacroAction.RepeatBlockAction ->
                                    enterRepeatBlock(current, frame, action)

                                is MacroAction.RunMacroAction ->
                                    enterNestedMacro(current, frame, action)

                                else -> executeGestureAction(
                                    current,
                                    frame,
                                    action,
                                    plannedStartNanos,
                                    wakeNanos
                                )
                            }
                        }
                    }
                }
            }
        }
        if (scheduled) {
            timing.scheduleAt(plannedStartNanos, onWake)
        } else {
            timing.scheduleDelay(action.delayBeforeMs, onWake)
        }
    }

    /**
     * Scheduled start mode only. Returns true when the action should still run, false when the
     * late policy already skipped it or stopped the macro.
     */
    private fun handleLateAction(
        exec: Execution,
        frame: Frame,
        action: MacroAction,
        wakeNanos: Long
    ): Boolean {
        val lateByMs = TimeUtils.nanosToMillis(wakeNanos - exec.currentPlannedStartNanos)
        return when (exec.macro.lateActionBehaviour) {
            LateActionBehaviour.WAIT_AND_MARK_LATE -> true

            LateActionBehaviour.SKIP_LATE_ACTION -> {
                exec.statistics.record(
                    ActionTimingRecord(
                        actionNumber = frame.index + 1,
                        actionType = action::class.simpleName ?: "Action",
                        plannedStartNanos = exec.currentPlannedStartNanos,
                        wakeUpNanos = wakeNanos,
                        dispatchNanos = 0L,
                        completionNanos = wakeNanos,
                        requestedDelayMs = action.delayBeforeMs,
                        requestedIntervalMs = 0L,
                        outcome = ActionOutcome.SKIPPED,
                        late = true,
                        actualDelayMs = lateByMs,
                        actualIntervalMs = 0.0,
                        actualCycleMs = 0.0
                    )
                )
                frame.index++
                advance(exec, intervalAfter(exec, action))
                false
            }

            LateActionBehaviour.STOP_MACRO -> {
                finish(StopReason.LATE_ACTION_STOP)
                false
            }

            LateActionBehaviour.CONTINUE_AT_NEXT_TIME -> {
                exec.plannedStartNanos = wakeNanos
                exec.currentPlannedStartNanos = wakeNanos
                true
            }
        }
    }

    /** Pushes a repeat block onto the execution stack. */
    private fun enterRepeatBlock(
        exec: Execution,
        frame: Frame,
        action: MacroAction.RepeatBlockAction
    ) {
        val children = action.actions.filter { it.enabled }
        if (children.isEmpty() || exec.frames.size >= MacroConstants.MAXIMUM_NESTED_MACRO_DEPTH) {
            if (children.isNotEmpty()) publishMessage("Nesting limit reached, block skipped")
            frame.index++
            advance(exec, intervalAfter(exec, action))
            return
        }
        val runtimeMs = when (action.mode) {
            RepeatBlockMode.FOR_DURATION -> action.loopDurationMs
            else -> action.maximumRuntimeMs
        }.coerceIn(1L, MacroConstants.MAXIMUM_ALLOWED_RUNTIME_MS)
        exec.frames.addLast(
            Frame(
                actions = children,
                totalLoops = if (action.mode == RepeatBlockMode.FIXED_LOOPS) {
                    action.loopCount.coerceIn(1, MacroConstants.MAXIMUM_REPEAT_COUNT)
                } else {
                    Int.MAX_VALUE
                },
                delayAfterLoopMs = action.delayAfterLoopMs,
                delayBeforeLoopMs = 0L,
                parentDelayAfterMs = intervalAfter(exec, action),
                mode = action.mode,
                deadlineNanos = TimeUtils.nowNanos() + TimeUtils.millisToNanos(runtimeMs)
            )
        )
        scheduleStep(exec, action.delayBeforeLoopMs)
    }

    /**
     * Pushes a called macro onto the execution stack. A macro that is already on the stack is
     * refused, which blocks self calls, circular references and runaway recursion.
     */
    private fun enterNestedMacro(
        exec: Execution,
        frame: Frame,
        action: MacroAction.RunMacroAction
    ) {
        val called = cache.macros[action.macroId]
        val depthReached = exec.macroStack.size + 1 >= MacroConstants.MAXIMUM_NESTED_MACRO_DEPTH
        val problem = when {
            called == null -> "The called macro no longer exists"
            action.macroId == exec.macro.id -> "A macro cannot call itself"
            exec.macroStack.contains(action.macroId) -> "Circular macro call refused"
            depthReached -> "Nesting deeper than " +
                "${MacroConstants.MAXIMUM_NESTED_MACRO_DEPTH} levels refused"

            called.actions.none { it.enabled } -> "The called macro has no enabled actions"
            else -> null
        }
        if (problem != null || called == null) {
            publishMessage(problem ?: "The called macro could not be started")
            if (exec.macro.stopOnFailure && action.onFailure == FailureBehaviour.STOP) {
                finish(StopReason.VALIDATION_FAILED)
                return
            }
            frame.index++
            advance(exec, intervalAfter(exec, action))
            return
        }
        exec.macroStack.add(action.macroId)
        exec.frames.addLast(
            Frame(
                actions = called.actions.filter { it.enabled },
                totalLoops = action.repeatCount.coerceIn(1, MacroConstants.MAXIMUM_REPEAT_COUNT),
                delayAfterLoopMs = called.delayAfterEachLoopMs,
                parentDelayAfterMs = intervalAfter(exec, action),
                calledMacroId = action.macroId
            )
        )
        scheduleStep(exec, called.initialDelayMs)
    }

    private fun executeWait(
        exec: Execution,
        frame: Frame,
        action: MacroAction.WaitAction,
        wakeNanos: Long
    ) {
        val requested = action.totalWaitMs.coerceAtLeast(MacroConstants.MINIMUM_WAIT_MS)
        exec.statistics.addRequestedDuration(requested)
        val startNanos = TimeUtils.nowNanos()
        val executionId = exec.id
        timing.scheduleDelay(requested) { finishedNanos ->
            val current = execution ?: return@scheduleDelay
            if (current.id != executionId) return@scheduleDelay
            current.statistics.record(
                ActionTimingRecord(
                    actionNumber = frame.index + 1,
                    actionType = "Wait",
                    plannedStartNanos = startNanos + TimeUtils.millisToNanos(requested),
                    wakeUpNanos = wakeNanos,
                    dispatchNanos = 0L,
                    completionNanos = finishedNanos,
                    requestedDelayMs = requested,
                    requestedIntervalMs = 0L,
                    outcome = ActionOutcome.SUCCESS,
                    late = false,
                    actualDelayMs = TimeUtils.nanosToMillis(finishedNanos - startNanos),
                    actualIntervalMs = 0.0,
                    actualCycleMs = 0.0
                )
            )
            frame.index++
            advance(current, intervalAfter(current, action))
        }
    }

    private fun executeGestureAction(
        exec: Execution,
        frame: Frame,
        action: MacroAction,
        plannedStartNanos: Long,
        wakeNanos: Long
    ) {
        val executionId = exec.id
        val actionNumber = frame.index + 1
        val callback = object : MacroActionExecutor.Callback {
            override fun onGestureMeasured(measurement: GestureMeasurement) {
                val current = execution ?: return
                if (current.id != executionId) return
                current.statistics.record(
                    buildRecord(current, actionNumber, action, measurement)
                )
            }

            override fun onActionFinished(success: Boolean, cancelled: Boolean, reason: String?) {
                val current = execution ?: return
                if (current.id != executionId) return
                if (success) {
                    current.consecutiveFailures = 0
                } else {
                    current.consecutiveFailures++
                    Log.w(TAG, "Action $actionNumber failed: $reason")
                    if (reason != null) publishMessage(reason)
                    val stopBecauseOfAction =
                        action.onFailure == FailureBehaviour.STOP
                    if (current.macro.stopOnFailure && stopBecauseOfAction) {
                        finish(StopReason.GESTURE_FAILURE_LIMIT)
                        return
                    }
                    if (current.consecutiveFailures >= MacroConstants.CONSECUTIVE_FAILURE_LIMIT) {
                        finish(StopReason.GESTURE_FAILURE_LIMIT)
                        return
                    }
                }
                frame.index++
                advance(current, intervalAfter(current, action))
            }
        }
        executor.execute(
            action = action,
            resolve = { target -> resolvePoint(exec, target) },
            plannedStartNanos = plannedStartNanos,
            wakeUpNanos = wakeNanos,
            callback = callback
        )
    }

    private fun advance(exec: Execution, intervalMs: Long) {
        if (exec.macro.timingMode == MacroTimingMode.SCHEDULED_START) {
            exec.plannedStartNanos = exec.currentPlannedStartNanos +
                TimeUtils.millisToNanos(intervalMs)
        }
        if (exec.paused) {
            exec.advancePending = true
            exec.pendingIntervalMs = intervalMs
            return
        }
        if (exec.stopRequested) {
            finish(exec.stopReason ?: StopReason.USER_STOP)
            return
        }
        scheduleStep(exec, intervalMs)
    }

    private fun intervalAfter(exec: Execution, action: MacroAction): Long =
        maxOf(action.delayAfterMs, exec.macro.defaultIntervalMs)
            .coerceAtLeast(0L)

    private fun buildRecord(
        exec: Execution,
        actionNumber: Int,
        action: MacroAction,
        measurement: GestureMeasurement
    ): ActionTimingRecord {
        val actualIntervalMs = if (exec.lastCompletionNanos > 0L && measurement.dispatchNanos > 0L) {
            TimeUtils.nanosToMillis(measurement.dispatchNanos - exec.lastCompletionNanos)
        } else {
            0.0
        }
        val actualCycleMs = if (exec.lastDispatchNanos > 0L && measurement.dispatchNanos > 0L) {
            TimeUtils.nanosToMillis(measurement.dispatchNanos - exec.lastDispatchNanos)
        } else {
            0.0
        }
        val actualDelayMs = if (exec.scheduleStartNanos > 0L) {
            TimeUtils.nanosToMillis(measurement.wakeUpNanos - exec.scheduleStartNanos)
        } else {
            0.0
        }
        if (measurement.dispatchNanos > 0L) exec.lastDispatchNanos = measurement.dispatchNanos
        if (measurement.completionNanos > 0L) exec.lastCompletionNanos = measurement.completionNanos
        val requestedInterval = if (actualIntervalMs > 0.0) {
            exec.pendingIntervalMs.coerceAtLeast(measurement.requestedIntervalMs)
        } else {
            measurement.requestedIntervalMs
        }
        return ActionTimingRecord(
            actionNumber = actionNumber,
            actionType = action::class.simpleName ?: "Action",
            plannedStartNanos = measurement.plannedStartNanos,
            wakeUpNanos = measurement.wakeUpNanos,
            dispatchNanos = measurement.dispatchNanos,
            completionNanos = measurement.completionNanos,
            requestedDelayMs = exec.pendingIntervalMs,
            requestedIntervalMs = requestedInterval,
            outcome = measurement.outcome,
            late = exec.currentActionLate,
            actualDelayMs = actualDelayMs,
            actualIntervalMs = actualIntervalMs,
            actualCycleMs = actualCycleMs
        )
    }

    private fun resolvePoint(exec: Execution, target: ActionTarget): PointF? {
        target.targetId?.let { id -> return exec.points[id] }
        return when (target.coordinateMode) {
            CoordinateMode.ABSOLUTE -> PointF(target.x, target.y)
            CoordinateMode.NORMALIZED -> PointF(
                target.x * cache.screenWidth,
                target.y * cache.screenHeight
            )
        }
    }

    private fun finish(reason: StopReason) {
        val exec = execution
        timing.running = false
        timing.highPrecision = false
        executor.cancel()
        timing.cancelPending()
        if (exec == null) {
            if (statusState.value.isActive) {
                statusState.value = MacroExecutionStatus(state = MacroExecutionState.IDLE)
            }
            return
        }
        execution = null
        val report = exec.statistics.build(reason, TimeUtils.nowNanos())
        val finalState = when (reason) {
            StopReason.COMPLETED -> MacroExecutionState.COMPLETED
            StopReason.GESTURE_FAILURE_LIMIT,
            StopReason.ACCESSIBILITY_SERVICE_LOST,
            StopReason.OVERLAY_PERMISSION_LOST,
            StopReason.VALIDATION_FAILED -> MacroExecutionState.ERROR

            else -> MacroExecutionState.CANCELLED
        }
        statusState.value = MacroExecutionStatus(
            state = finalState,
            executionId = exec.id,
            macroId = exec.macro.id,
            macroName = exec.macro.name,
            triggerId = exec.triggerId,
            actionNumber = 0,
            actionCount = exec.frames.firstOrNull()?.actions?.size ?: 0,
            elapsedMs = report.actualDurationMs.toLong(),
            message = reason.name
        )
        reportFlow.tryEmit(report)
        Log.i(TAG, "Execution ${exec.id} finished: ${report.toReadableText()}")
    }

    // ---------------------------------------------------------------- publishing

    private fun publishState(state: MacroExecutionState, exec: Execution) {
        statusState.value = statusState.value.copy(
            state = state,
            executionId = exec.id,
            macroId = exec.macro.id,
            macroName = exec.macro.name,
            triggerId = exec.triggerId,
            actionCount = exec.frames.firstOrNull()?.actions?.size ?: 0,
            elapsedMs = TimeUtils.nanosToMillis(TimeUtils.nowNanos() - exec.startNanos).toLong(),
            message = ""
        )
    }

    /**
     * Progress is rate limited on purpose. A macro at a requested 2 ms interval would otherwise
     * push hundreds of updates per second into the UI and the notification, which would cost more
     * than the automation itself.
     */
    private fun publishProgress(exec: Execution, frame: Frame) {
        val nowNanos = TimeUtils.nowNanos()
        val minimumGap = if (performanceMode) {
            PERFORMANCE_PROGRESS_INTERVAL_NANOS
        } else {
            PROGRESS_INTERVAL_NANOS
        }
        if (exec.lastPublishNanos != 0L && nowNanos - exec.lastPublishNanos < minimumGap) return
        exec.lastPublishNanos = nowNanos
        statusState.value = statusState.value.copy(
            state = MacroExecutionState.RUNNING,
            executionId = exec.id,
            macroId = exec.macro.id,
            macroName = exec.macro.name,
            triggerId = exec.triggerId,
            actionNumber = frame.index + 1,
            actionCount = frame.actions.size,
            loopNumber = frame.loop + 1,
            loopCount = if (frame.totalLoops == Int.MAX_VALUE) 0 else frame.totalLoops,
            elapsedMs = TimeUtils.nanosToMillis(nowNanos - exec.startNanos).toLong()
        )
    }

    private fun publishMessage(message: String) {
        statusState.value = statusState.value.copy(message = message)
        Log.i(TAG, message)
    }

    // -------------------------------------------------------------- inner types

    private class ExecutionCache(
        val triggerMacros: Map<String, MacroConfig> = emptyMap(),
        val macros: Map<String, MacroConfig> = emptyMap(),
        val points: Map<String, PointF> = emptyMap(),
        val screenWidth: Int = 0,
        val screenHeight: Int = 0
    )

    private class Frame(
        val actions: List<MacroAction>,
        val totalLoops: Int,
        val delayAfterLoopMs: Long,
        val delayBeforeLoopMs: Long = 0L,
        val parentDelayAfterMs: Long = 0L,
        val mode: RepeatBlockMode? = null,
        val deadlineNanos: Long = Long.MAX_VALUE,
        val calledMacroId: String? = null,
        var index: Int = 0,
        var loop: Int = 0
    )

    private class Execution(
        val id: Long,
        val macro: MacroConfig,
        val triggerId: String?,
        val startNanos: Long,
        val statistics: MacroTimingStatistics,
        val points: Map<String, PointF>
    ) {
        val frames = ArrayDeque<Frame>()
        val macroStack = ArrayList<String>()
        var paused = false
        var stopRequested = false
        var stopReason: StopReason? = null
        var stepPending = false
        var advancePending = false
        var pendingIntervalMs = 0L
        var scheduleStartNanos = 0L
        var plannedStartNanos = 0L
        var currentPlannedStartNanos = 0L
        var currentActionLate = false
        var lastDispatchNanos = 0L
        var lastCompletionNanos = 0L
        var consecutiveFailures = 0
        var lastPublishNanos = 0L
    }

    companion object {
        private const val TAG = "MacroExecutionEngine"
        private const val PROGRESS_INTERVAL_NANOS = 100_000_000L
        private const val PERFORMANCE_PROGRESS_INTERVAL_NANOS = 500_000_000L
        private const val LATE_TOLERANCE_NANOS = 1_000_000L
    }
}
