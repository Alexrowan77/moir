package com.example.fastfloatingmacro.model

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * One complete floating layout: the triggers, their targets, the macros they run and the
 * presentation settings that belong to them.
 */
@Serializable
data class ProfileConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Default profile",
    val triggers: List<TriggerConfig> = emptyList(),
    val targets: List<TargetConfig> = emptyList(),
    val macros: List<MacroConfig> = emptyList(),
    val performanceMode: Boolean = false,
    val showTouchFeedback: Boolean = true,
    val controllerX: Int = 24,
    val controllerY: Int = 120,
    val controllerCollapsed: Boolean = false,
    val controllerOpacity: Float = 0.9f,
    val controllerScale: Float = 1f,
    val controllerLocked: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    fun trigger(id: String): TriggerConfig? = triggers.firstOrNull { it.id == id }
    fun target(id: String): TargetConfig? = targets.firstOrNull { it.id == id }
    fun macro(id: String): MacroConfig? = macros.firstOrNull { it.id == id }
}
