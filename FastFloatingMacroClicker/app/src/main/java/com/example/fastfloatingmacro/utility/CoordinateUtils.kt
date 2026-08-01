package com.example.fastfloatingmacro.utility

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.WindowMetrics

data class ScreenMetrics(
    val width: Int,
    val height: Int,
    val orientation: Int
)

object CoordinateUtils {

    fun getUsableScreenMetrics(context: Context): ScreenMetrics {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics: WindowMetrics = windowManager.currentWindowMetrics
            val bounds: Rect = metrics.bounds
            val insets = metrics.windowInsets
            val systemBars = insets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.systemBars()
            )
            val width = (bounds.width() - systemBars.left - systemBars.right).coerceAtLeast(1)
            val height = (bounds.height() - systemBars.top - systemBars.bottom).coerceAtLeast(1)
            ScreenMetrics(
                width = width,
                height = height,
                orientation = context.resources.configuration.orientation
            )
        } else {
            val displayMetrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(displayMetrics)
            ScreenMetrics(
                width = displayMetrics.widthPixels.coerceAtLeast(1),
                height = displayMetrics.heightPixels.coerceAtLeast(1),
                orientation = context.resources.configuration.orientation
            )
        }
    }

    fun normalize(absoluteX: Float, absoluteY: Float, metrics: ScreenMetrics): Pair<Float, Float> {
        val nx = (absoluteX / metrics.width.toFloat()).coerceIn(0f, 1f)
        val ny = (absoluteY / metrics.height.toFloat()).coerceIn(0f, 1f)
        return nx to ny
    }

    fun denormalize(normalizedX: Float, normalizedY: Float, metrics: ScreenMetrics): Pair<Float, Float> {
        val ax = (normalizedX * metrics.width).coerceIn(0f, metrics.width.toFloat().coerceAtLeast(1f))
        val ay = (normalizedY * metrics.height).coerceIn(0f, metrics.height.toFloat().coerceAtLeast(1f))
        return ax to ay
    }

    fun clampToScreen(x: Int, y: Int, width: Int, height: Int, metrics: ScreenMetrics): Pair<Int, Int> {
        val maxX = (metrics.width - width).coerceAtLeast(0)
        val maxY = (metrics.height - height).coerceAtLeast(0)
        return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
    }

    fun orientationName(orientation: Int): String {
        return when (orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> "landscape"
            Configuration.ORIENTATION_PORTRAIT -> "portrait"
            else -> "undefined"
        }
    }
}
