package com.example.fastfloatingmacro.macro

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.example.fastfloatingmacro.model.DoubleTapAction
import com.example.fastfloatingmacro.model.FailureBehaviour
import com.example.fastfloatingmacro.model.LateActionBehaviour
import com.example.fastfloatingmacro.model.LongPressAction
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.MacroTimingMode
import com.example.fastfloatingmacro.model.MacroTriggerMode
import com.example.fastfloatingmacro.model.RepeatBlockAction
import com.example.fastfloatingmacro.model.RepeatedTapAction
import com.example.fastfloatingmacro.model.RunMacroAction
import com.example.fastfloatingmacro.model.TapAction
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.model.WaitAction
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class MacroRunRequest(
    val macro: MacroConfig,
    val triggerId: String?,
    val motionEventNanos: Long?,
    val mode: MacroTriggerMode,
    val fixedRepeatCount: Int = 1
)

data class MacroExecutionSnapshot(
    val executionId: String?,
    val state: MacroExecutionState,
    val macroName: String?,
    val actionIndex: Int,
    val loopCount: Int,
    val elapsedMs: Long,
    val lastMessage: String?
)

class MacroExecutionEngine(
    private val appContext: Context,
    private val macrosByIdProvider: () -> Map<String, MacroConfig>,
    private val targetsByIdProvider: () -> Map<String, TargetConfig>,
    private val performanceModeProvider: () -> Boolean
) {
    private val thread = HandlerThread("MacroExecutionQueue").apply { start() }
    private val handler = Handler(thread.looper)
    private val timingController = MacroTimingController(handler)
    private val actionExecutor = MacroActionExecutor(targetsByIdProvider)

    private val executionIdGenerator = AtomicLong(1L)
    private val activeExecutionId = AtomicReference<String?>(null)
    private val pauseLatch = AtomicReference<CountDownLatch?>(null)
    private val stopRequested = AtomicBoolean(false)
    private val holdReleased = AtomicBoolean(false)

    private val _state = MutableStateFlow(
        MacroExecutionSnapshot(null, MacroExecutionState.IDLE, null, 0, 0, 0L, null)
    )
    val state: StateFlow<MacroExecutionSnapshot> = _state.asStateFlow()

    private val _reports = MutableSharedFlow<MacroTimingStatistics>(extraBufferCapacity = 8)
    val reports: SharedFlow<MacroTimingStatistics> = _reports.asSharedFlow()

    @Volatile
    var lastReport: MacroTimingStatistics? = null
        private set

    fun start(request: MacroRunRequest) {
        handler.post {
            val current = _state.value.state
            if (current == MacroExecutionState.RUNNING ||
                current == MacroExecutionState.PAUSED ||
                current == MacroExecutionState.PREPARING
            ) {
                publish(
                    MacroExecutionState.ERROR,
                    request.macro.name,
                    "Another macro is already running"
                )
                return@post
            }
            val executionId = "exec-${executionIdGenerator.getAndIncrement()}-${UUID.randomUUID()}"
            activeExecutionId.set(executionId)
            stopRequested.set(false)
            holdReleased.set(false)
            pauseLatch.set(null)
            timingController.highPrecisionEnabled = request.macro.highPrecisionTiming
            publish(MacroExecutionState.PREPARING, request.macro.name, "Preparing", executionId)
            runMacroInternal(executionId, request)
        }
    }

    fun pause() {
        handler.post {
            if (_state.value.state == MacroExecutionState.RUNNING) {
                pauseLatch.set(CountDownLatch(1))
                publish(MacroExecutionState.PAUSED, _state.value.macroName, "Paused")
            }
        }
    }

    fun resume() {
        handler.post {
            if (_state.value.state == MacroExecutionState.PAUSED) {
                pauseLatch.getAndSet(null)?.countDown()
                publish(MacroExecutionState.RUNNING, _state.value.macroName, "Resumed")
            }
        }
    }

    fun notifyHoldReleased() {
        holdReleased.set(true)
        emergencyStop("Hold released")
    }

    fun emergencyStop(reason: String = "Emergency stop") {
        stopRequested.set(true)
        timingController.highPrecisionEnabled = false
        timingController.clear(TOKEN)
        pauseLatch.getAndSet(null)?.countDown()
        activeExecutionId.set(null)
        handler.post {
            publish(MacroExecutionState.CANCELLED, _state.value.macroName, reason)
            publish(MacroExecutionState.IDLE, null, "Idle", null)
        }
    }

    fun shutdown() {
        emergencyStop("Engine shutdown")
        thread.quitSafely()
    }

    private fun runMacroInternal(executionId: String, request: MacroRunRequest) {
        val startNanos = TimeUtils.monoNanos()
        val records = mutableListOf<ActionTimingRecord>()
        var completed = 0
        var failed = 0
        var cancelled = 0
        var late = 0
        var firstDispatchNanos: Long? = null
        var loopCount = 0
        var stopReason = "Completed"
        var actionIndex = 0

        try {
            publish(MacroExecutionState.RUNNING, request.macro.name, "Running", executionId)
            if (request.macro.initialDelayMs > 0) {
                waitMs(request.macro.initialDelayMs, executionId)
            }

            val maxLoops = when {
                request.mode == MacroTriggerMode.INFINITE_REPEAT || request.macro.repeatForever ->
                    Int.MAX_VALUE
                request.mode == MacroTriggerMode.FIXED_REPEAT ->
                    request.fixedRepeatCount.coerceAtLeast(1)
                request.mode == MacroTriggerMode.HOLD_TO_RUN ->
                    Int.MAX_VALUE
                else -> request.macro.repeatCount.coerceAtLeast(1)
            }

            val deadlineMs = SystemClock.elapsedRealtime() + request.macro.maximumRuntimeMs
            var plannedStartMs = SystemClock.elapsedRealtime()
            var previousCompletionNanos: Long? = null

            while (loopCount < maxLoops && isActive(executionId)) {
                if (SystemClock.elapsedRealtime() > deadlineMs) {
                    stopReason = "Maximum runtime reached"
                    break
                }
                if (request.mode == MacroTriggerMode.HOLD_TO_RUN && holdReleased.get()) {
                    stopReason = "Hold released"
                    break
                }
                awaitPause(executionId)
                if (!isActive(executionId)) break

                val actions = expandActions(request.macro.actions)
                for ((index, action) in actions.withIndex()) {
                    actionIndex = index
                    if (!isActive(executionId)) break
                    awaitPause(executionId)
                    if (!action.enabled) continue

                    val nowMs = SystemClock.elapsedRealtime()
                    if (request.macro.timingMode == MacroTimingMode.SCHEDULED_START &&
                        nowMs > plannedStartMs
                    ) {
                        late++
                        when (request.macro.lateActionBehaviour) {
                            LateActionBehaviour.SKIP_LATE_ACTION -> {
                                plannedStartMs += actionInterval(action, request.macro)
                                continue
                            }
                            LateActionBehaviour.STOP_MACRO -> {
                                stopReason = "Stopped due to late action"
                                stopRequested.set(true)
                                break
                            }
                            LateActionBehaviour.CONTINUE_NEXT_AVAILABLE -> {
                                plannedStartMs = nowMs
                            }
                            LateActionBehaviour.WAIT_AND_MARK_LATE -> Unit
                        }
                    }

                    if (request.macro.timingMode == MacroTimingMode.SCHEDULED_START) {
                        val wait = (plannedStartMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                        waitMs(wait, executionId)
                    }

                    val wakeNanos = TimeUtils.monoNanos()
                    val plannedStartNanos = wakeNanos
                    val requestedDelay = action.delayBeforeMs
                    if (requestedDelay > 0) {
                        waitMs(requestedDelay, executionId)
                    }

                    val result = executeExpandedAction(action, executionId)
                    if (firstDispatchNanos == null) {
                        firstDispatchNanos = result.dispatchedNanos
                    }
                    val completionNanos = result.completedNanos ?: TimeUtils.monoNanos()
                    val actualInterval = if (previousCompletionNanos != null) {
                        TimeUtils.nanosToMillis(completionNanos - previousCompletionNanos)
                    } else {
                        0.0
                    }
                    val requestedInterval = actionInterval(action, request.macro)
                    val record = ActionTimingRecord(
                        actionId = action.id,
                        actionLabel = action.label,
                        plannedStartNanos = plannedStartNanos,
                        engineWakeNanos = wakeNanos,
                        gestureDispatchNanos = result.dispatchedNanos,
                        callbackCompletionNanos = result.completedNanos,
                        requestedDelayMs = requestedDelay,
                        actualDelayMs = TimeUtils.nanosToMillis(wakeNanos - plannedStartNanos),
                        requestedIntervalMs = requestedInterval,
                        actualIntervalMs = actualInterval,
                        differenceMs = actualInterval - requestedInterval,
                        success = !result.failed && !result.cancelled,
                        cancelled = result.cancelled,
                        failed = result.failed,
                        late = false
                    )
                    if (!performanceModeProvider()) {
                        records += record
                    }
                    previousCompletionNanos = completionNanos

                    when {
                        result.cancelled -> {
                            cancelled++
                            stopReason = "Gesture cancelled"
                            if (request.macro.stopOnFailure) {
                                stopRequested.set(true)
                                break
                            }
                        }
                        result.failed -> {
                            failed++
                            if (action.failureBehaviour == FailureBehaviour.STOP ||
                                request.macro.stopOnFailure
                            ) {
                                stopReason = result.failureReason ?: "Action failed"
                                stopRequested.set(true)
                                break
                            }
                        }
                        else -> completed++
                    }

                    if (action.delayAfterMs > 0) {
                        waitMs(action.delayAfterMs, executionId)
                    } else if (request.macro.timingMode == MacroTimingMode.COMPLETION_BASED) {
                        waitMs(request.macro.defaultIntervalMs, executionId)
                    }

                    plannedStartMs += requestedInterval
                    publish(
                        state = MacroExecutionState.RUNNING,
                        macroName = request.macro.name,
                        message = "Action ${index + 1}/${actions.size}",
                        executionId = executionId,
                        actionIndex = index,
                        loopCount = loopCount,
                        elapsedMs = TimeUtils.nanosToMillis(TimeUtils.monoNanos() - startNanos).toLong()
                    )
                }

                loopCount++
                if (request.macro.delayAfterEachLoopMs > 0 && loopCount < maxLoops) {
                    waitMs(request.macro.delayAfterEachLoopMs, executionId)
                }
            }

            if (stopRequested.get() && stopReason == "Completed") {
                stopReason = "Cancelled"
            }

            val endNanos = TimeUtils.monoNanos()
            val intervals = records.map { it.actualIntervalMs }.filter { it > 0 }
            val stats = MacroTimingStatistics(
                executionId = executionId,
                macroName = request.macro.name,
                startNanos = startNanos,
                endNanos = endNanos,
                stopReason = stopReason,
                requestedDurationMs = estimateRequestedDuration(request.macro, loopCount),
                actualDurationMs = TimeUtils.nanosToMillis(endNanos - startNanos),
                triggerToDispatchLatencyMs = if (request.motionEventNanos != null &&
                    firstDispatchNanos != null
                ) {
                    TimeUtils.nanosToMillis(firstDispatchNanos - request.motionEventNanos)
                } else {
                    null
                },
                completedActionCount = completed,
                failedActionCount = failed,
                cancelledActionCount = cancelled,
                lateActionCount = late,
                minActualIntervalMs = intervals.minOrNull(),
                maxActualIntervalMs = intervals.maxOrNull(),
                averageActualIntervalMs = if (intervals.isEmpty()) null else intervals.average(),
                medianActualIntervalMs = median(intervals),
                records = if (performanceModeProvider()) emptyList() else records
            )
            lastReport = stats
            _reports.tryEmit(stats)

            val finalState = when {
                stopRequested.get() -> MacroExecutionState.CANCELLED
                failed > 0 && request.macro.stopOnFailure -> MacroExecutionState.ERROR
                else -> MacroExecutionState.COMPLETED
            }
            publish(
                finalState,
                request.macro.name,
                stopReason,
                executionId,
                actionIndex,
                loopCount,
                TimeUtils.nanosToMillis(endNanos - startNanos).toLong()
            )
        } catch (error: Exception) {
            Log.e(TAG, "Macro execution error", error)
            publish(MacroExecutionState.ERROR, request.macro.name, error.message, executionId)
        } finally {
            if (activeExecutionId.get() == executionId) {
                activeExecutionId.set(null)
            }
            timingController.highPrecisionEnabled = false
            publish(MacroExecutionState.IDLE, null, "Idle", null)
        }
    }

    private fun executeExpandedAction(
        action: MacroAction,
        executionId: String
    ): MacroActionExecutor.GestureOutcome {
        val active = { isActive(executionId) }
        return when (action) {
            is WaitAction -> {
                waitMs(action.totalWaitMs(), executionId)
                MacroActionExecutor.GestureOutcome(null, TimeUtils.monoNanos(), false, false, null)
            }
            is DoubleTapAction -> {
                val first = actionExecutor.executeGestureAction(
                    TapAction(
                        id = action.id + "-1",
                        targetId = action.targetId,
                        manualX = action.manualX,
                        manualY = action.manualY,
                        tapDurationMs = action.firstTapDurationMs
                    ),
                    appContext,
                    active
                )
                if (first.failed || first.cancelled || !isActive(executionId)) return first
                waitMs(action.intervalBetweenTapsMs, executionId)
                actionExecutor.executeGestureAction(
                    TapAction(
                        id = action.id + "-2",
                        targetId = action.targetId,
                        manualX = action.manualX,
                        manualY = action.manualY,
                        tapDurationMs = action.secondTapDurationMs
                    ),
                    appContext,
                    active
                )
            }
            is RepeatedTapAction -> {
                var last = MacroActionExecutor.GestureOutcome(null, null, false, false, null)
                val start = SystemClock.elapsedRealtime()
                repeat(action.tapCount) { index ->
                    if (!isActive(executionId)) return last
                    if (SystemClock.elapsedRealtime() - start > action.maximumExecutionTimeMs) {
                        return MacroActionExecutor.GestureOutcome(
                            null,
                            null,
                            false,
                            true,
                            "Repeated tap max time"
                        )
                    }
                    if (index == 0 && action.startDelayMs > 0) {
                        waitMs(action.startDelayMs, executionId)
                    }
                    last = actionExecutor.executeGestureAction(
                        TapAction(
                            id = "${action.id}-$index",
                            targetId = action.targetId,
                            manualX = action.manualX,
                            manualY = action.manualY,
                            tapDurationMs = action.tapDurationMs
                        ),
                        appContext,
                        active
                    )
                    if ((last.failed || last.cancelled) && action.stopOnFailure) return last
                    if (index < action.tapCount - 1) {
                        waitMs(action.intervalBetweenTapsMs, executionId)
                    }
                }
                last
            }
            is RunMacroAction -> {
                val nested = macrosByIdProvider()[action.macroId]
                    ?: return MacroActionExecutor.GestureOutcome(
                        null,
                        null,
                        false,
                        true,
                        "Missing nested macro"
                    )
                var last = MacroActionExecutor.GestureOutcome(null, null, false, false, null)
                expandActions(nested.actions).forEach { nestedAction ->
                    if (!isActive(executionId)) return last
                    last = executeExpandedAction(nestedAction, executionId)
                    if (last.failed || last.cancelled) return last
                    waitMs(nested.defaultIntervalMs, executionId)
                }
                last
            }
            else -> actionExecutor.executeGestureAction(action, appContext, active)
        }
    }

    private fun expandActions(actions: List<MacroAction>): List<MacroAction> {
        val result = mutableListOf<MacroAction>()
        val byId = actions.associateBy { it.id }
        actions.forEach { action ->
            when (action) {
                is RepeatBlockAction -> {
                    val children = action.childActionIds.mapNotNull { byId[it] }
                    val loops = action.loopCount.coerceAtLeast(1)
                    repeat(loops) { result += children }
                }
                else -> result += action
            }
        }
        return result
    }

    private fun actionInterval(action: MacroAction, macro: MacroConfig): Long {
        return when (action) {
            is WaitAction -> action.totalWaitMs()
            is DoubleTapAction -> action.intervalBetweenTapsMs
            is RepeatedTapAction -> action.intervalBetweenTapsMs
            is LongPressAction -> action.holdDurationMs
            else -> macro.defaultIntervalMs
        }.coerceAtLeast(MacroConstants.MINIMUM_MACRO_INTERVAL_MS)
    }

    private fun estimateRequestedDuration(macro: MacroConfig, loops: Int): Double {
        val perLoop = macro.actions.sumOf { actionInterval(it, macro).toDouble() }
        return macro.initialDelayMs + perLoop * loops.coerceAtLeast(1)
    }

    private fun waitMs(ms: Long, executionId: String) {
        if (ms <= 0L || !isActive(executionId)) return
        val targetElapsed = SystemClock.elapsedRealtime() + ms
        while (isActive(executionId)) {
            awaitPause(executionId)
            val remaining = targetElapsed - SystemClock.elapsedRealtime()
            if (remaining <= 0L) {
                return
            }
            if (timingController.highPrecisionEnabled && remaining <= 2L) {
                timingController.waitUntil(TimeUtils.monoNanos() + remaining * 1_000_000L) {
                    isActive(executionId)
                }
                return
            }
            try {
                Thread.sleep(remaining.coerceAtMost(5L))
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun awaitPause(executionId: String) {
        while (isActive(executionId)) {
            val latch = pauseLatch.get() ?: return
            latch.await(20, TimeUnit.MILLISECONDS)
        }
    }

    private fun isActive(executionId: String): Boolean {
        return !stopRequested.get() && activeExecutionId.get() == executionId
    }

    private fun publish(
        state: MacroExecutionState,
        macroName: String?,
        message: String?,
        executionId: String? = activeExecutionId.get(),
        actionIndex: Int = _state.value.actionIndex,
        loopCount: Int = _state.value.loopCount,
        elapsedMs: Long = _state.value.elapsedMs
    ) {
        _state.value = MacroExecutionSnapshot(
            executionId = executionId,
            state = state,
            macroName = macroName,
            actionIndex = actionIndex,
            loopCount = loopCount,
            elapsedMs = elapsedMs,
            lastMessage = message
        )
    }

    private fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid]
        }
    }

    companion object {
        private const val TAG = "MacroExecutionEngine"
        private val TOKEN = Any()
    }
}
