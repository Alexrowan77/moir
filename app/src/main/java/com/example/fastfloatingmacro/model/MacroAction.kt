package com.example.fastfloatingmacro.model

import com.example.fastfloatingmacro.macro.MacroConstants
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class FailureBehaviour { CONTINUE, STOP }

@Serializable
enum class CoordinateMode { ABSOLUTE, NORMALIZED }

@Serializable
enum class RepeatBlockMode {
    FIXED_LOOPS,
    FOR_DURATION,
    UNTIL_STOPPED,
    WHILE_TRIGGER_HELD,
    UNTIL_TRIGGER_PRESSED_AGAIN
}

@Serializable
enum class AndroidGlobalAction { BACK, HOME, RECENT_APPS, NOTIFICATIONS, QUICK_SETTINGS }

/**
 * Where an action clicks. Either a saved target marker or a coordinate typed by the user.
 * Absolute coordinates are pixels, normalized coordinates are fractions of the screen.
 */
@Serializable
data class ActionTarget(
    val targetId: String? = null,
    val x: Float = 0f,
    val y: Float = 0f,
    val coordinateMode: CoordinateMode = CoordinateMode.ABSOLUTE
) {
    val usesMarker: Boolean get() = targetId != null
}

@Serializable
sealed class MacroAction {
    abstract val id: String
    abstract val enabled: Boolean
    abstract val label: String
    abstract val delayBeforeMs: Long
    abstract val delayAfterMs: Long
    abstract val onFailure: FailureBehaviour

    @Serializable
    @SerialName("tap")
    data class TapAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        override val onFailure: FailureBehaviour = FailureBehaviour.STOP,
        val target: ActionTarget = ActionTarget(),
        val tapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS,
        val retryCount: Int = MacroConstants.DEFAULT_RETRY_COUNT,
        val retryIntervalMs: Long = MacroConstants.DEFAULT_RETRY_INTERVAL_MS
    ) : MacroAction()

    @Serializable
    @SerialName("doubleTap")
    data class DoubleTapAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        override val onFailure: FailureBehaviour = FailureBehaviour.STOP,
        val target: ActionTarget = ActionTarget(),
        val firstTapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS,
        val intervalMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        val secondTapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS
    ) : MacroAction()

    @Serializable
    @SerialName("repeatedTap")
    data class RepeatedTapAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        override val onFailure: FailureBehaviour = FailureBehaviour.STOP,
        val target: ActionTarget = ActionTarget(),
        val tapCount: Int = MacroConstants.DEFAULT_REPEATED_TAP_COUNT,
        val startDelayMs: Long = 0L,
        val tapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS,
        val intervalMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        val stopOnFailure: Boolean = true,
        val maximumExecutionTimeMs: Long = MacroConstants.DEFAULT_MAXIMUM_RUNTIME_MS
    ) : MacroAction()

    @Serializable
    @SerialName("longPress")
    data class LongPressAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        override val onFailure: FailureBehaviour = FailureBehaviour.STOP,
        val target: ActionTarget = ActionTarget(),
        val holdDurationMs: Long = MacroConstants.DEFAULT_LONG_PRESS_DURATION_MS
    ) : MacroAction()

    @Serializable
    @SerialName("swipe")
    data class SwipeAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        override val onFailure: FailureBehaviour = FailureBehaviour.STOP,
        val startTarget: ActionTarget = ActionTarget(),
        val endTarget: ActionTarget = ActionTarget(),
        val swipeDurationMs: Long = MacroConstants.DEFAULT_SWIPE_DURATION_MS
    ) : MacroAction()

    @Serializable
    @SerialName("wait")
    data class WaitAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = 0L,
        override val onFailure: FailureBehaviour = FailureBehaviour.CONTINUE,
        val hours: Int = 0,
        val minutes: Int = 0,
        val seconds: Int = 0,
        val milliseconds: Int = MacroConstants.DEFAULT_WAIT_MS.toInt()
    ) : MacroAction() {
        val totalWaitMs: Long
            get() = hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + milliseconds
    }

    @Serializable
    @SerialName("multiPointTap")
    data class MultiPointTapAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        override val onFailure: FailureBehaviour = FailureBehaviour.STOP,
        val targets: List<ActionTarget> = emptyList(),
        val commonStartDelayMs: Long = 0L,
        val tapDurationMs: Long = MacroConstants.DEFAULT_TAP_DURATION_MS
    ) : MacroAction()

    @Serializable
    @SerialName("repeatBlock")
    data class RepeatBlockAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "Repeat block",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = 0L,
        override val onFailure: FailureBehaviour = FailureBehaviour.STOP,
        val actions: List<MacroAction> = emptyList(),
        val mode: RepeatBlockMode = RepeatBlockMode.FIXED_LOOPS,
        val loopCount: Int = 2,
        val loopDurationMs: Long = MacroConstants.DEFAULT_MAXIMUM_RUNTIME_MS,
        val delayBeforeLoopMs: Long = MacroConstants.DEFAULT_LOOP_INTERVAL_MS,
        val delayAfterLoopMs: Long = MacroConstants.DEFAULT_LOOP_INTERVAL_MS,
        val maximumRuntimeMs: Long = MacroConstants.DEFAULT_MAXIMUM_RUNTIME_MS,
        val stopImmediately: Boolean = true
    ) : MacroAction()

    @Serializable
    @SerialName("runMacro")
    data class RunMacroAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        override val onFailure: FailureBehaviour = FailureBehaviour.STOP,
        val macroId: String = "",
        val repeatCount: Int = 1
    ) : MacroAction()

    @Serializable
    @SerialName("globalAction")
    data class GlobalActionAction(
        override val id: String = UUID.randomUUID().toString(),
        override val enabled: Boolean = true,
        override val label: String = "",
        override val delayBeforeMs: Long = 0L,
        override val delayAfterMs: Long = MacroConstants.DEFAULT_MACRO_INTERVAL_MS,
        override val onFailure: FailureBehaviour = FailureBehaviour.STOP,
        val globalAction: AndroidGlobalAction = AndroidGlobalAction.BACK
    ) : MacroAction()
}
