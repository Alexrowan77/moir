package com.example.fastfloatingmacro.macro

import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.CoordinateMode
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.model.RepeatBlockMode

/**
 * Validates macros before they are saved, before they run and before an import is activated.
 *
 * An interval below [MacroConstants.MINIMUM_MACRO_INTERVAL_MS] is reported as invalid. It is never
 * silently replaced with a larger value.
 */
object MacroValidator {

    enum class Severity { ERROR, WARNING }

    data class Issue(val actionId: String?, val message: String, val severity: Severity)

    data class Result(val issues: List<Issue>) {
        val errors: List<Issue> get() = issues.filter { it.severity == Severity.ERROR }
        val warnings: List<Issue> get() = issues.filter { it.severity == Severity.WARNING }
        val isValid: Boolean get() = errors.isEmpty()

        fun issuesFor(actionId: String): List<Issue> = issues.filter { it.actionId == actionId }

        fun summary(): String {
            if (issues.isEmpty()) return "No problems found."
            return issues.joinToString("\n") { issue ->
                val prefix = if (issue.severity == Severity.ERROR) "Error" else "Warning"
                "$prefix: ${issue.message}"
            }
        }
    }

    fun validateMacro(
        macro: MacroConfig,
        macrosById: Map<String, MacroConfig>,
        knownTargetIds: Set<String>
    ): Result {
        val issues = ArrayList<Issue>()
        if (macro.name.isBlank()) {
            issues += Issue(null, "The macro needs a name", Severity.ERROR)
        }
        if (macro.actions.isEmpty()) {
            issues += Issue(null, "The macro has no actions", Severity.WARNING)
        }
        if (macro.actions.size > MacroConstants.MAXIMUM_ACTIONS_PER_MACRO) {
            issues += Issue(
                null,
                "A macro accepts at most ${MacroConstants.MAXIMUM_ACTIONS_PER_MACRO} actions",
                Severity.ERROR
            )
        }
        checkInterval(issues, null, macro.defaultIntervalMs, "Default interval")
        checkInterval(issues, null, macro.delayAfterEachLoopMs, "Delay after each loop")
        if (macro.initialDelayMs < 0L) {
            issues += Issue(null, "The initial delay cannot be negative", Severity.ERROR)
        }
        if (macro.defaultTapDurationMs < MacroConstants.MINIMUM_TAP_DURATION_MS) {
            issues += Issue(
                null,
                "The default tap duration must be at least " +
                    "${MacroConstants.MINIMUM_TAP_DURATION_MS} ms",
                Severity.ERROR
            )
        }
        if (macro.repeatCount < 1 || macro.repeatCount > MacroConstants.MAXIMUM_REPEAT_COUNT) {
            issues += Issue(
                null,
                "The repeat count must be between 1 and ${MacroConstants.MAXIMUM_REPEAT_COUNT}",
                Severity.ERROR
            )
        }
        if (macro.maximumRuntimeMs <= 0L ||
            macro.maximumRuntimeMs > MacroConstants.MAXIMUM_ALLOWED_RUNTIME_MS
        ) {
            issues += Issue(
                null,
                "The maximum runtime must be between 1 ms and " +
                    "${MacroConstants.MAXIMUM_ALLOWED_RUNTIME_MS} ms",
                Severity.ERROR
            )
        }
        if (macro.repeatForever) {
            issues += Issue(
                null,
                "Infinite repeat is on. The macro stops on the trigger, the floating stop, the " +
                    "notification stop, the maximum runtime or an accessibility service loss.",
                Severity.WARNING
            )
        }
        if (macro.retryCount < 0 || macro.retryCount > MacroConstants.MAXIMUM_RETRY_COUNT) {
            issues += Issue(
                null,
                "The retry count must be between 0 and ${MacroConstants.MAXIMUM_RETRY_COUNT}",
                Severity.ERROR
            )
        }
        validateActions(
            actions = macro.actions,
            issues = issues,
            macrosById = macrosById,
            knownTargetIds = knownTargetIds,
            depth = 1,
            visitedMacroIds = setOf(macro.id)
        )
        return Result(issues)
    }

    fun validateProfile(profile: ProfileConfig): Result {
        val issues = ArrayList<Issue>()
        val macrosById = profile.macros.associateBy { it.id }
        val targetIds = profile.targets.map { it.id }.toSet()
        profile.targets.forEach { target ->
            if (target.absoluteX < 0f || target.absoluteY < 0f) {
                issues += Issue(null, "Target ${target.number} has a negative coordinate", Severity.ERROR)
            }
            if (target.normalizedX < 0f || target.normalizedX > 1f ||
                target.normalizedY < 0f || target.normalizedY > 1f
            ) {
                issues += Issue(
                    null,
                    "Target ${target.number} has a normalized coordinate outside 0 to 1",
                    Severity.ERROR
                )
            }
            if (target.opacity <= 0f || target.opacity > 1f) {
                issues += Issue(null, "Target ${target.number} has an invalid opacity", Severity.ERROR)
            }
            if (target.markerSizeDp < 8 || target.markerSizeDp > 300) {
                issues += Issue(null, "Target ${target.number} has an invalid marker size", Severity.ERROR)
            }
        }
        profile.triggers.forEach { trigger ->
            if (trigger.opacity <= 0f || trigger.opacity > 1f) {
                issues += Issue(null, "Trigger ${trigger.triggerNumber} has an invalid opacity", Severity.ERROR)
            }
            if (trigger.widthDp < 16 || trigger.widthDp > 400 ||
                trigger.heightDp < 16 || trigger.heightDp > 400
            ) {
                issues += Issue(null, "Trigger ${trigger.triggerNumber} has an invalid size", Severity.ERROR)
            }
            if (trigger.targetId != null && !targetIds.contains(trigger.targetId)) {
                issues += Issue(
                    null,
                    "Trigger ${trigger.triggerNumber} points at a target that does not exist",
                    Severity.ERROR
                )
            }
            if (trigger.macroId != null && !macrosById.containsKey(trigger.macroId)) {
                issues += Issue(
                    null,
                    "Trigger ${trigger.triggerNumber} points at a macro that does not exist",
                    Severity.ERROR
                )
            }
            checkInterval(issues, null, trigger.repeatedTapIntervalMs, "Trigger ${trigger.triggerNumber} repeated tap interval")
            checkInterval(issues, null, trigger.doubleTapIntervalMs, "Trigger ${trigger.triggerNumber} double tap interval")
            if (trigger.tapDurationMs < MacroConstants.MINIMUM_TAP_DURATION_MS) {
                issues += Issue(
                    null,
                    "Trigger ${trigger.triggerNumber} has a tap duration below " +
                        "${MacroConstants.MINIMUM_TAP_DURATION_MS} ms",
                    Severity.ERROR
                )
            }
        }
        profile.macros.forEach { macro ->
            issues += validateMacro(macro, macrosById, targetIds).issues
        }
        return Result(issues)
    }

    private fun validateActions(
        actions: List<MacroAction>,
        issues: MutableList<Issue>,
        macrosById: Map<String, MacroConfig>,
        knownTargetIds: Set<String>,
        depth: Int,
        visitedMacroIds: Set<String>
    ) {
        if (depth > MacroConstants.MAXIMUM_NESTED_MACRO_DEPTH) {
            issues += Issue(
                null,
                "Nesting is deeper than ${MacroConstants.MAXIMUM_NESTED_MACRO_DEPTH} levels",
                Severity.ERROR
            )
            return
        }
        actions.forEach { action ->
            if (action.delayBeforeMs < 0L || action.delayAfterMs < 0L) {
                issues += Issue(action.id, "Delays cannot be negative", Severity.ERROR)
            }
            when (action) {
                is MacroAction.TapAction -> {
                    checkTarget(issues, action.id, action.target, knownTargetIds)
                    checkTapDuration(issues, action.id, action.tapDurationMs)
                    if (action.retryCount < 0 ||
                        action.retryCount > MacroConstants.MAXIMUM_RETRY_COUNT
                    ) {
                        issues += Issue(action.id, "Invalid retry count", Severity.ERROR)
                    }
                    if (action.retryCount > 0) {
                        checkInterval(issues, action.id, action.retryIntervalMs, "Retry interval")
                    }
                }

                is MacroAction.DoubleTapAction -> {
                    checkTarget(issues, action.id, action.target, knownTargetIds)
                    checkTapDuration(issues, action.id, action.firstTapDurationMs)
                    checkTapDuration(issues, action.id, action.secondTapDurationMs)
                    checkInterval(issues, action.id, action.intervalMs, "Double tap interval")
                }

                is MacroAction.RepeatedTapAction -> {
                    checkTarget(issues, action.id, action.target, knownTargetIds)
                    checkTapDuration(issues, action.id, action.tapDurationMs)
                    checkInterval(issues, action.id, action.intervalMs, "Repeated tap interval")
                    if (action.tapCount < 1 || action.tapCount > MacroConstants.MAXIMUM_TAP_COUNT) {
                        issues += Issue(
                            action.id,
                            "The tap count must be between 1 and ${MacroConstants.MAXIMUM_TAP_COUNT}",
                            Severity.ERROR
                        )
                    }
                    if (action.startDelayMs < 0L) {
                        issues += Issue(action.id, "The start delay cannot be negative", Severity.ERROR)
                    }
                    if (action.maximumExecutionTimeMs < 0L) {
                        issues += Issue(
                            action.id,
                            "The maximum execution time cannot be negative",
                            Severity.ERROR
                        )
                    }
                }

                is MacroAction.LongPressAction -> {
                    checkTarget(issues, action.id, action.target, knownTargetIds)
                    checkTapDuration(issues, action.id, action.holdDurationMs)
                }

                is MacroAction.SwipeAction -> {
                    checkTarget(issues, action.id, action.startTarget, knownTargetIds)
                    checkTarget(issues, action.id, action.endTarget, knownTargetIds)
                    checkTapDuration(issues, action.id, action.swipeDurationMs)
                }

                is MacroAction.WaitAction -> {
                    if (action.hours < 0 || action.minutes < 0 || action.seconds < 0 ||
                        action.milliseconds < 0
                    ) {
                        issues += Issue(action.id, "A wait cannot be negative", Severity.ERROR)
                    }
                    if (action.totalWaitMs < MacroConstants.MINIMUM_WAIT_MS) {
                        issues += Issue(
                            action.id,
                            "The minimum wait is ${MacroConstants.MINIMUM_WAIT_MS} ms",
                            Severity.ERROR
                        )
                    }
                }

                is MacroAction.MultiPointTapAction -> {
                    if (action.targets.isEmpty()) {
                        issues += Issue(action.id, "Select at least one target", Severity.ERROR)
                    }
                    action.targets.forEach { checkTarget(issues, action.id, it, knownTargetIds) }
                    checkTapDuration(issues, action.id, action.tapDurationMs)
                    if (action.commonStartDelayMs < 0L) {
                        issues += Issue(action.id, "The start delay cannot be negative", Severity.ERROR)
                    }
                }

                is MacroAction.RepeatBlockAction -> {
                    checkInterval(issues, action.id, action.delayBeforeLoopMs, "Delay before each loop")
                    checkInterval(issues, action.id, action.delayAfterLoopMs, "Delay after each loop")
                    if (action.mode == RepeatBlockMode.FIXED_LOOPS &&
                        (action.loopCount < 1 || action.loopCount > MacroConstants.MAXIMUM_REPEAT_COUNT)
                    ) {
                        issues += Issue(
                            action.id,
                            "The loop count must be between 1 and " +
                                "${MacroConstants.MAXIMUM_REPEAT_COUNT}",
                            Severity.ERROR
                        )
                    }
                    if (action.maximumRuntimeMs <= 0L ||
                        action.maximumRuntimeMs > MacroConstants.MAXIMUM_ALLOWED_RUNTIME_MS
                    ) {
                        issues += Issue(action.id, "Invalid maximum runtime for the block", Severity.ERROR)
                    }
                    if (action.actions.isEmpty()) {
                        issues += Issue(action.id, "The repeat block is empty", Severity.WARNING)
                    }
                    validateActions(
                        actions = action.actions,
                        issues = issues,
                        macrosById = macrosById,
                        knownTargetIds = knownTargetIds,
                        depth = depth + 1,
                        visitedMacroIds = visitedMacroIds
                    )
                }

                is MacroAction.RunMacroAction -> {
                    val called = macrosById[action.macroId]
                    when {
                        action.macroId.isBlank() || called == null ->
                            issues += Issue(action.id, "The called macro does not exist", Severity.ERROR)

                        visitedMacroIds.contains(action.macroId) ->
                            issues += Issue(
                                action.id,
                                "\"${called.name}\" would call itself, which is a circular reference",
                                Severity.ERROR
                            )

                        else -> validateActions(
                            actions = called.actions,
                            issues = issues,
                            macrosById = macrosById,
                            knownTargetIds = knownTargetIds,
                            depth = depth + 1,
                            visitedMacroIds = visitedMacroIds + action.macroId
                        )
                    }
                    if (action.repeatCount < 1 ||
                        action.repeatCount > MacroConstants.MAXIMUM_REPEAT_COUNT
                    ) {
                        issues += Issue(action.id, "Invalid repeat count", Severity.ERROR)
                    }
                }

                is MacroAction.GlobalActionAction -> Unit
            }
        }
    }

    private fun checkTarget(
        issues: MutableList<Issue>,
        actionId: String,
        target: ActionTarget,
        knownTargetIds: Set<String>
    ) {
        val targetId = target.targetId
        if (targetId != null) {
            if (!knownTargetIds.contains(targetId)) {
                issues += Issue(actionId, "The selected target marker does not exist", Severity.ERROR)
            }
            return
        }
        when (target.coordinateMode) {
            CoordinateMode.ABSOLUTE -> if (target.x < 0f || target.y < 0f) {
                issues += Issue(actionId, "The coordinate cannot be negative", Severity.ERROR)
            }

            CoordinateMode.NORMALIZED -> if (target.x < 0f || target.x > 1f ||
                target.y < 0f || target.y > 1f
            ) {
                issues += Issue(
                    actionId,
                    "A normalized coordinate must be between 0 and 1",
                    Severity.ERROR
                )
            }
        }
    }

    private fun checkTapDuration(issues: MutableList<Issue>, actionId: String, durationMs: Long) {
        if (durationMs < MacroConstants.MINIMUM_TAP_DURATION_MS) {
            issues += Issue(
                actionId,
                "The minimum gesture duration is ${MacroConstants.MINIMUM_TAP_DURATION_MS} ms",
                Severity.ERROR
            )
        }
    }

    private fun checkInterval(
        issues: MutableList<Issue>,
        actionId: String?,
        intervalMs: Long,
        fieldName: String
    ) {
        if (intervalMs < MacroConstants.MINIMUM_MACRO_INTERVAL_MS) {
            issues += Issue(
                actionId,
                "$fieldName is $intervalMs ms. The minimum accepted value is " +
                    "${MacroConstants.MINIMUM_MACRO_INTERVAL_MS} ms.",
                Severity.ERROR
            )
        }
    }
}
