package com.example.fastfloatingmacro.macro

import com.example.fastfloatingmacro.model.DoubleTapAction
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.MultiPointTapAction
import com.example.fastfloatingmacro.model.RepeatBlockAction
import com.example.fastfloatingmacro.model.RepeatedTapAction
import com.example.fastfloatingmacro.model.RunMacroAction
import com.example.fastfloatingmacro.model.SwipeAction
import com.example.fastfloatingmacro.model.TapAction
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.model.WaitAction

data class ValidationIssue(
    val actionId: String?,
    val message: String
)

object MacroValidator {

    fun validate(
        macro: MacroConfig,
        macrosById: Map<String, MacroConfig>,
        targetsById: Map<String, TargetConfig>,
        depth: Int = 0,
        visiting: MutableSet<String> = mutableSetOf()
    ): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        if (macro.defaultIntervalMs < MacroConstants.MINIMUM_MACRO_INTERVAL_MS) {
            issues += ValidationIssue(
                null,
                "Default interval ${macro.defaultIntervalMs} ms is below minimum ${MacroConstants.MINIMUM_MACRO_INTERVAL_MS} ms"
            )
        }
        if (macro.actions.isEmpty()) {
            issues += ValidationIssue(null, "Macro has no actions")
        }
        if (depth > MacroConstants.MAX_NESTED_MACRO_DEPTH) {
            issues += ValidationIssue(null, "Macro nesting exceeds ${MacroConstants.MAX_NESTED_MACRO_DEPTH}")
            return issues
        }
        if (!visiting.add(macro.id)) {
            issues += ValidationIssue(null, "Circular macro reference detected at ${macro.name}")
            return issues
        }
        macro.actions.forEach { action ->
            issues += validateAction(action, macrosById, targetsById, depth, visiting)
        }
        visiting.remove(macro.id)
        return issues
    }

    private fun validateAction(
        action: MacroAction,
        macrosById: Map<String, MacroConfig>,
        targetsById: Map<String, TargetConfig>,
        depth: Int,
        visiting: MutableSet<String>
    ): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        if (action.delayBeforeMs < 0 || action.delayAfterMs < 0) {
            issues += ValidationIssue(action.id, "Negative delay is not allowed")
        }
        when (action) {
            is TapAction -> {
                if (action.tapDurationMs < MacroConstants.MINIMUM_TAP_DURATION_MS) {
                    issues += ValidationIssue(action.id, "Tap duration below minimum")
                }
                issues += validateTarget(action.id, action.targetId, action.manualX, action.manualY, targetsById)
            }
            is DoubleTapAction -> {
                if (action.intervalBetweenTapsMs < MacroConstants.MINIMUM_MACRO_INTERVAL_MS) {
                    issues += ValidationIssue(action.id, "Double-tap interval below 2 ms")
                }
                issues += validateTarget(action.id, action.targetId, action.manualX, action.manualY, targetsById)
            }
            is RepeatedTapAction -> {
                if (action.intervalBetweenTapsMs < MacroConstants.MINIMUM_MACRO_INTERVAL_MS) {
                    issues += ValidationIssue(action.id, "Repeated-tap interval below 2 ms")
                }
                if (action.tapCount <= 0) {
                    issues += ValidationIssue(action.id, "Tap count must be positive")
                }
                issues += validateTarget(action.id, action.targetId, action.manualX, action.manualY, targetsById)
            }
            is WaitAction -> {
                if (action.totalWaitMs() < MacroConstants.MINIMUM_MACRO_INTERVAL_MS) {
                    issues += ValidationIssue(action.id, "Wait below 2 ms")
                }
            }
            is SwipeAction -> {
                val hasStart = action.startTargetId != null || (action.startX != null && action.startY != null)
                val hasEnd = action.endTargetId != null || (action.endX != null && action.endY != null)
                if (!hasStart || !hasEnd) {
                    issues += ValidationIssue(action.id, "Swipe requires start and end coordinates")
                }
                action.startTargetId?.let {
                    if (!targetsById.containsKey(it)) {
                        issues += ValidationIssue(action.id, "Missing swipe start target $it")
                    }
                }
                action.endTargetId?.let {
                    if (!targetsById.containsKey(it)) {
                        issues += ValidationIssue(action.id, "Missing swipe end target $it")
                    }
                }
            }
            is MultiPointTapAction -> {
                if (action.targetIds.isEmpty()) {
                    issues += ValidationIssue(action.id, "Multi-point tap needs targets")
                }
                action.targetIds.forEach { id ->
                    if (!targetsById.containsKey(id)) {
                        issues += ValidationIssue(action.id, "Missing multi-point target $id")
                    }
                }
            }
            is RepeatBlockAction -> {
                if (action.delayBeforeEachLoopMs < MacroConstants.MINIMUM_MACRO_INTERVAL_MS ||
                    action.delayAfterEachLoopMs < MacroConstants.MINIMUM_MACRO_INTERVAL_MS
                ) {
                    issues += ValidationIssue(action.id, "Repeat block loop delay below 2 ms")
                }
            }
            is RunMacroAction -> {
                if (action.macroId == visiting.firstOrNull()) {
                    issues += ValidationIssue(action.id, "Macro cannot call itself")
                }
                val nested = macrosById[action.macroId]
                if (nested == null) {
                    issues += ValidationIssue(action.id, "Missing nested macro ${action.macroId}")
                } else {
                    issues += validate(nested, macrosById, targetsById, depth + 1, visiting)
                }
            }
            else -> Unit
        }
        return issues
    }

    private fun validateTarget(
        actionId: String,
        targetId: String?,
        manualX: Float?,
        manualY: Float?,
        targetsById: Map<String, TargetConfig>
    ): List<ValidationIssue> {
        if (targetId != null) {
            if (!targetsById.containsKey(targetId)) {
                return listOf(ValidationIssue(actionId, "Missing target $targetId"))
            }
            return emptyList()
        }
        if (manualX == null || manualY == null || manualX < 0 || manualY < 0) {
            return listOf(ValidationIssue(actionId, "Invalid manual coordinates"))
        }
        return emptyList()
    }
}
