package com.example.fastfloatingmacro

import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.macro.MacroValidator
import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MacroConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroValidatorTest {

    private val targetId = "target-1"
    private val knownTargets = setOf(targetId)

    private fun macro(vararg actions: MacroAction): MacroConfig =
        MacroConfig(id = "macro-1", name = "Macro", actions = actions.toList())

    private fun validate(macro: MacroConfig, others: List<MacroConfig> = emptyList()) =
        MacroValidator.validateMacro(
            macro = macro,
            macrosById = (others + macro).associateBy { it.id },
            knownTargetIds = knownTargets
        )

    @Test
    fun `a two millisecond interval is accepted`() {
        val result = validate(
            macro(
                MacroAction.RepeatedTapAction(
                    target = ActionTarget(targetId = targetId),
                    intervalMs = MacroConstants.MINIMUM_MACRO_INTERVAL_MS
                )
            )
        )
        assertTrue(result.summary(), result.isValid)
    }

    @Test
    fun `an interval below two milliseconds is invalid and is not rewritten`() {
        val action = MacroAction.RepeatedTapAction(
            target = ActionTarget(targetId = targetId),
            intervalMs = 1L
        )
        val result = validate(macro(action))
        assertFalse(result.isValid)
        assertTrue(result.issuesFor(action.id).any { it.message.contains("minimum accepted") })
        // The action itself is untouched: reporting never repairs the value.
        assertTrue(action.intervalMs == 1L)
    }

    @Test
    fun `a tap duration below one millisecond is invalid`() {
        val result = validate(
            macro(
                MacroAction.TapAction(
                    target = ActionTarget(targetId = targetId),
                    tapDurationMs = 0L
                )
            )
        )
        assertFalse(result.isValid)
    }

    @Test
    fun `a negative delay is invalid`() {
        val result = validate(
            macro(
                MacroAction.TapAction(
                    target = ActionTarget(targetId = targetId),
                    delayBeforeMs = -5L
                )
            )
        )
        assertFalse(result.isValid)
    }

    @Test
    fun `a missing target marker is invalid`() {
        val result = validate(
            macro(MacroAction.TapAction(target = ActionTarget(targetId = "does-not-exist")))
        )
        assertFalse(result.isValid)
    }

    @Test
    fun `a manual coordinate outside zero to one is invalid in normalized mode`() {
        val result = validate(
            macro(
                MacroAction.TapAction(
                    target = ActionTarget(
                        targetId = null,
                        x = 1.5f,
                        y = 0.5f,
                        coordinateMode = com.example.fastfloatingmacro.model.CoordinateMode.NORMALIZED
                    )
                )
            )
        )
        assertFalse(result.isValid)
    }

    @Test
    fun `a macro that calls itself is invalid`() {
        val self = MacroConfig(
            id = "macro-1",
            name = "Self",
            actions = listOf(MacroAction.RunMacroAction(macroId = "macro-1"))
        )
        assertFalse(validate(self).isValid)
    }

    @Test
    fun `a circular macro call is invalid`() {
        val second = MacroConfig(
            id = "macro-2",
            name = "Second",
            actions = listOf(MacroAction.RunMacroAction(macroId = "macro-1"))
        )
        val first = MacroConfig(
            id = "macro-1",
            name = "First",
            actions = listOf(MacroAction.RunMacroAction(macroId = "macro-2"))
        )
        assertFalse(validate(first, listOf(second)).isValid)
    }

    @Test
    fun `a wait below two milliseconds is invalid`() {
        assertFalse(validate(macro(MacroAction.WaitAction(milliseconds = 1))).isValid)
    }

    @Test
    fun `an empty multi point tap is invalid`() {
        assertFalse(validate(macro(MacroAction.MultiPointTapAction())).isValid)
    }

    @Test
    fun `an excessive repeat count is invalid`() {
        val invalid = MacroConfig(
            id = "macro-1",
            name = "Macro",
            actions = listOf(MacroAction.TapAction(target = ActionTarget(targetId = targetId))),
            repeatCount = MacroConstants.MAXIMUM_REPEAT_COUNT + 1
        )
        assertFalse(validate(invalid).isValid)
    }

    @Test
    fun `infinite repeat produces a warning but stays valid`() {
        val forever = MacroConfig(
            id = "macro-1",
            name = "Macro",
            actions = listOf(MacroAction.TapAction(target = ActionTarget(targetId = targetId))),
            repeatForever = true
        )
        val result = validate(forever)
        assertTrue(result.isValid)
        assertTrue(result.warnings.isNotEmpty())
    }
}
