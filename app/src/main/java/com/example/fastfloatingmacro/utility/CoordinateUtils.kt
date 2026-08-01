package com.example.fastfloatingmacro.utility

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.view.WindowManager

/**
 * Screen geometry helper.
 *
 * [widthPx] and [heightPx] describe the whole display area of the current window, because an
 * accessibility gesture can be dispatched anywhere on the display. [insets] describes the
 * system bar area and is only used to keep draggable overlays inside a comfortable region.
 */
data class ScreenMetrics(
    val widthPx: Int,
    val heightPx: Int,
    val insets: Rect,
    val orientation: Int
) {
    val isLandscape: Boolean get() = orientation == Configuration.ORIENTATION_LANDSCAPE
}

object CoordinateUtils {

    fun screenMetrics(context: Context): ScreenMetrics {
        val windowManager = context.getSystemService(WindowManager::class.java)
        val orientation = context.resources.configuration.orientation
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowManager != null) {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val systemBars = metrics.windowInsets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.systemBars() or
                    android.view.WindowInsets.Type.displayCutout()
            )
            return ScreenMetrics(
                widthPx = bounds.width(),
                heightPx = bounds.height(),
                insets = Rect(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom),
                orientation = orientation
            )
        }
        val displayMetrics = context.resources.displayMetrics
        return ScreenMetrics(
            widthPx = displayMetrics.widthPixels,
            heightPx = displayMetrics.heightPixels,
            insets = Rect(0, 0, 0, 0),
            orientation = orientation
        )
    }

    fun normalize(absolute: Float, size: Int): Float {
        if (size <= 0) return 0f
        return (absolute / size).coerceIn(0f, 1f)
    }

    fun denormalize(normalized: Float, size: Int): Float =
        (normalized.coerceIn(0f, 1f) * size)

    fun clamp(value: Int, min: Int, max: Int): Int = value.coerceIn(min, maxOf(min, max))

    fun clamp(value: Float, min: Float, max: Float): Float = value.coerceIn(min, maxOf(min, max))

    fun dpToPx(context: Context, dp: Int): Int =
        (dp * context.resources.displayMetrics.density).toInt()

    fun pxToDp(context: Context, px: Int): Int =
        (px / context.resources.displayMetrics.density).toInt()
}
