package com.example.fastfloatingmacro.model

import com.example.fastfloatingmacro.macro.MacroConstants
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed class MacroAction {
    abstract val id: String
    abstract val enabled: Boolean
    abstract val label: String
    abstract val delayBeforeMs: Long
    abstract val delayAfterMs: Long
    abstract val failureBehaviour: FailureBehaviour
}

@Serializable
@SerialName("tap")
data class TapAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Tap",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.STOP,
    val targetId: String? = null,
    val manualX: Float? = null,
    val manualY: Float? = null,
    val coordinateMode: CoordinateMode = CoordinateMode.ABSOLUTE,
    val tapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS,
    val retryCount: Int = 0
) : MacroAction()

@Serializable
@SerialName("double_tap")
data class DoubleTapAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Double Tap",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.STOP,
    val targetId: String? = null,
    val manualX: Float? = null,
    val manualY: Float? = null,
    val firstTapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS,
    val intervalBetweenTapsMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val secondTapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS
) : MacroAction()

@Serializable
@SerialName("repeated_tap")
data class RepeatedTapAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Repeated Tap",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.STOP,
    val targetId: String? = null,
    val manualX: Float? = null,
    val manualY: Float? = null,
    val tapCount: Int = 2,
    val startDelayMs: Long = 0L,
    val tapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS,
    val intervalBetweenTapsMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val stopOnFailure: Boolean = true,
    val maximumExecutionTimeMs: Long = 60_000L
) : MacroAction()

@Serializable
@SerialName("long_press")
data class LongPressAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Long Press",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.STOP,
    val targetId: String? = null,
    val manualX: Float? = null,
    val manualY: Float? = null,
    val holdDurationMs: Long = MacroConstants.DEFAULT_LONG_PRESS_DURATION_MS
) : MacroAction()

@Serializable
@SerialName("swipe")
data class SwipeAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Swipe",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.STOP,
    val startTargetId: String? = null,
    val endTargetId: String? = null,
    val startX: Float? = null,
    val startY: Float? = null,
    val endX: Float? = null,
    val endY: Float? = null,
    val swipeDurationMs: Long = 200L
) : MacroAction()

@Serializable
@SerialName("wait")
data class WaitAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Wait",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.CONTINUE,
    val hours: Int = 0,
    val minutes: Int = 0,
    val seconds: Int = 0,
    val milliseconds: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS
) : MacroAction() {
    fun totalWaitMs(): Long {
        return hours * 3_600_000L +
            minutes * 60_000L +
            seconds * 1_000L +
            milliseconds
    }
}

@Serializable
@SerialName("multi_point_tap")
data class MultiPointTapAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Multi-Point Tap",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.STOP,
    val targetIds: List<String> = emptyList(),
    val tapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS
) : MacroAction()

@Serializable
@SerialName("repeat_block")
data class RepeatBlockAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Repeat Block",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.STOP,
    val mode: RepeatBlockMode = RepeatBlockMode.FIXED_LOOPS,
    val loopCount: Int = 2,
    val delayBeforeEachLoopMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val delayAfterEachLoopMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
    val maximumRuntimeMs: Long = 60_000L,
    val stopImmediately: Boolean = true,
    val finishCurrentActionBeforeStopping: Boolean = false,
    val childActionIds: List<String> = emptyList()
) : MacroAction()

@Serializable
@SerialName("run_macro")
data class RunMacroAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Run Macro",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.STOP,
    val macroId: String
) : MacroAction()

@Serializable
@SerialName("global_action")
data class GlobalAction(
    override val id: String,
    override val enabled: Boolean = true,
    override val label: String = "Android Global Action",
    override val delayBeforeMs: Long = 0L,
    override val delayAfterMs: Long = 0L,
    override val failureBehaviour: FailureBehaviour = FailureBehaviour.STOP,
    val globalAction: AndroidGlobalAction = AndroidGlobalAction.BACK
) : MacroAction()
