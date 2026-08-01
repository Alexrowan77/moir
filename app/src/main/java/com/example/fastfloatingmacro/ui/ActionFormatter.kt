package com.example.fastfloatingmacro.ui

import android.content.Context
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.CoordinateMode
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.ProfileConfig

/** Turns a macro action into the short strings shown in the editor list. */
object ActionFormatter {

    fun typeName(context: Context, action: MacroAction): String {
        val names = context.resources.getStringArray(R.array.macro_action_types)
        return names.getOrElse(typeIndex(action)) { "Action" }
    }

    fun typeIndex(action: MacroAction): Int = when (action) {
        is MacroAction.TapAction -> 0
        is MacroAction.DoubleTapAction -> 1
        is MacroAction.RepeatedTapAction -> 2
        is MacroAction.LongPressAction -> 3
        is MacroAction.SwipeAction -> 4
        is MacroAction.WaitAction -> 5
        is MacroAction.MultiPointTapAction -> 6
        is MacroAction.RepeatBlockAction -> 7
        is MacroAction.RunMacroAction -> 8
        is MacroAction.GlobalActionAction -> 9
    }

    fun targetText(context: Context, action: MacroAction, profile: ProfileConfig?): String =
        when (action) {
            is MacroAction.TapAction -> describe(context, action.target, profile)
            is MacroAction.DoubleTapAction -> describe(context, action.target, profile)
            is MacroAction.RepeatedTapAction ->
                "${describe(context, action.target, profile)}, ${action.tapCount} taps"

            is MacroAction.LongPressAction -> describe(context, action.target, profile)
            is MacroAction.SwipeAction -> describe(context, action.startTarget, profile) +
                " to " + describe(context, action.endTarget, profile)

            is MacroAction.WaitAction -> "${action.totalWaitMs} ms"
            is MacroAction.MultiPointTapAction -> action.targets.joinToString(" + ") {
                describe(context, it, profile)
            }.ifBlank { context.getString(R.string.none) }

            is MacroAction.RepeatBlockAction -> context.getString(
                R.string.summary_repeat_block,
                action.actions.size,
                action.mode.name
            )

            is MacroAction.RunMacroAction ->
                profile?.macro(action.macroId)?.name ?: context.getString(R.string.none)

            is MacroAction.GlobalActionAction -> context.getString(
                R.string.summary_global_action,
                action.globalAction.name
            )
        }

    fun timingText(context: Context, action: MacroAction): String {
        val duration = when (action) {
            is MacroAction.TapAction -> action.tapDurationMs
            is MacroAction.DoubleTapAction -> action.firstTapDurationMs
            is MacroAction.RepeatedTapAction -> action.tapDurationMs
            is MacroAction.LongPressAction -> action.holdDurationMs
            is MacroAction.SwipeAction -> action.swipeDurationMs
            is MacroAction.MultiPointTapAction -> action.tapDurationMs
            else -> 0L
        }
        val interval = when (action) {
            is MacroAction.DoubleTapAction -> action.intervalMs
            is MacroAction.RepeatedTapAction -> action.intervalMs
            is MacroAction.RepeatBlockAction -> action.delayAfterLoopMs
            else -> 0L
        }
        return context.getString(
            R.string.summary_timing,
            action.delayBeforeMs,
            duration,
            interval,
            action.delayAfterMs
        )
    }

    private fun describe(
        context: Context,
        target: ActionTarget,
        profile: ProfileConfig?
    ): String {
        val targetId = target.targetId
        if (targetId != null) {
            val marker = profile?.target(targetId)
                ?: return context.getString(R.string.summary_missing_target)
            return context.getString(
                R.string.summary_marker,
                marker.number,
                marker.absoluteX.toInt(),
                marker.absoluteY.toInt()
            )
        }
        return when (target.coordinateMode) {
            CoordinateMode.ABSOLUTE -> "${target.x.toInt()}, ${target.y.toInt()}"
            CoordinateMode.NORMALIZED -> String.format(
                java.util.Locale.US,
                "%.3f, %.3f (normalized)",
                target.x,
                target.y
            )
        }
    }
}
