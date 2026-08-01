package com.example.fastfloatingmacro.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class MarkerStyle { NUMBERED_CIRCLE, CROSSHAIR }

/**
 * A saved click coordinate.
 *
 * The absolute coordinate is what gets dispatched. The normalized coordinate plus the screen
 * size and orientation that were current when the target was saved allow the position to be
 * recalculated after a rotation or a display size change.
 */
@Serializable
data class TargetConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Target",
    val number: Int = 1,
    val absoluteX: Float = 0f,
    val absoluteY: Float = 0f,
    val normalizedX: Float = 0f,
    val normalizedY: Float = 0f,
    val savedScreenWidth: Int = 0,
    val savedScreenHeight: Int = 0,
    val savedOrientation: Int = 0,
    val markerSizeDp: Int = 44,
    val opacity: Float = 0.85f,
    val markerStyle: MarkerStyle = MarkerStyle.NUMBERED_CIRCLE,
    val color: Long = 0xCCEF6C00L,
    val locked: Boolean = false,
    val visible: Boolean = true,
    val showCoordinates: Boolean = true
)
