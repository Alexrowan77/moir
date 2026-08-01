package com.example.fastfloatingmacro.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.fastfloatingmacro.R

/**
 * Stage 1: keeps a tiny non-interactive status chip so the foreground service
 * has a visible overlay presence without blocking underlying touches.
 * Real floating triggers arrive in Stage 2.
 */
class OverlayManager(private val context: Context) {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var statusView: TextView? = null

    fun ensureStageOnePlaceholder() {
        if (statusView != null) {
            return
        }
        val view = TextView(context).apply {
            text = "FFMC"
            setTextColor(ContextCompat.getColor(context, android.R.color.white))
            setBackgroundColor(ContextCompat.getColor(context, R.color.primary))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            textSize = 12f
            alpha = 0.85f
        }
        val params = baseParams(
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(8)
            y = dp(80)
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        windowManager.addView(view, params)
        statusView = view
    }

    fun clearRunningIndicators() {
        // Stage 1 has no running indicators beyond the placeholder.
    }

    fun removeAll() {
        statusView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        statusView = null
    }

    private fun baseParams(width: Int, height: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            width,
            height,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}
