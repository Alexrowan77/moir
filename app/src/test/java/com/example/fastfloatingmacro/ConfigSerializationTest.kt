package com.example.fastfloatingmacro

import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.AndroidGlobalAction
import com.example.fastfloatingmacro.model.AppConfig
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.model.RepeatBlockMode
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.utility.JsonUtils
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The polymorphic action hierarchy is what storage, import and export all depend on, so a full
 * round trip of every action type is checked here.
 */
class ConfigSerializationTest {

    private fun sampleProfile(): ProfileConfig {
        val target = TargetConfig(id = "target-1", name = "Target 1", number = 1, absoluteX = 100f, absoluteY = 200f)
        val second = TargetConfig(id = "target-2", name = "Target 2", number = 2, absoluteX = 300f, absoluteY = 400f)
        val inner = listOf(
            MacroAction.TapAction(id = "a1", target = ActionTarget(targetId = target.id)),
            MacroAction.WaitAction(id = "a2", milliseconds = 2)
        )
        val called = MacroConfig(id = "macro-called", name = "Called", actions = inner)
        val main = MacroConfig(
            id = "macro-main",
            name = "Main",
            actions = listOf(
                MacroAction.TapAction(id = "b1", target = ActionTarget(targetId = target.id)),
                MacroAction.DoubleTapAction(id = "b2", target = ActionTarget(targetId = target.id)),
                MacroAction.RepeatedTapAction(id = "b3", target = ActionTarget(targetId = target.id), tapCount = 5),
                MacroAction.LongPressAction(id = "b4", target = ActionTarget(targetId = target.id)),
                MacroAction.SwipeAction(
                    id = "b5",
                    startTarget = ActionTarget(targetId = target.id),
                    endTarget = ActionTarget(targetId = second.id)
                ),
                MacroAction.WaitAction(id = "b6"),
                MacroAction.MultiPointTapAction(
                    id = "b7",
                    targets = listOf(
                        ActionTarget(targetId = target.id),
                        ActionTarget(targetId = second.id)
                    )
                ),
                MacroAction.RepeatBlockAction(
                    id = "b8",
                    actions = inner,
                    mode = RepeatBlockMode.FIXED_LOOPS,
                    loopCount = 3
                ),
                MacroAction.RunMacroAction(id = "b9", macroId = called.id),
                MacroAction.GlobalActionAction(id = "b10", globalAction = AndroidGlobalAction.HOME)
            )
        )
        return ProfileConfig(
            id = "profile-1",
            name = "Profile",
            triggers = listOf(
                TriggerConfig(id = "trigger-1", targetId = target.id, macroId = main.id)
            ),
            targets = listOf(target, second),
            macros = listOf(main, called)
        )
    }

    @Test
    fun `configuration survives a storage round trip`() {
        val config = AppConfig(activeProfileId = "profile-1", profiles = listOf(sampleProfile()))
        val json = JsonUtils.storage.encodeToString(AppConfig.serializer(), config)
        val restored = JsonUtils.storage.decodeFromString(AppConfig.serializer(), json)
        assertEquals(config, restored)
    }

    @Test
    fun `configuration survives an export round trip`() {
        val config = AppConfig(activeProfileId = "profile-1", profiles = listOf(sampleProfile()))
        val json = JsonUtils.export.encodeToString(AppConfig.serializer(), config)
        val restored = JsonUtils.export.decodeFromString(AppConfig.serializer(), json)
        assertEquals(config, restored)
    }

    @Test
    fun `wait action adds its parts up`() {
        val wait = MacroAction.WaitAction(hours = 1, minutes = 2, seconds = 3, milliseconds = 4)
        assertEquals(3_723_004L, wait.totalWaitMs)
    }

    @Test
    fun `defaults use the two millisecond minimum`() {
        assertEquals(2L, MacroConstants.MINIMUM_MACRO_INTERVAL_MS)
        assertEquals(2L, MacroConstants.DEFAULT_MACRO_INTERVAL_MS)
        assertEquals(1L, MacroConstants.MINIMUM_TAP_DURATION_MS)
        assertEquals(2L, MacroAction.RepeatedTapAction().intervalMs)
        assertEquals(2L, MacroAction.DoubleTapAction().intervalMs)
        assertEquals(2L, MacroAction.WaitAction().totalWaitMs)
        assertEquals(2L, MacroConfig().defaultIntervalMs)
        assertEquals(2L, MacroConfig().delayAfterEachLoopMs)
    }
}
