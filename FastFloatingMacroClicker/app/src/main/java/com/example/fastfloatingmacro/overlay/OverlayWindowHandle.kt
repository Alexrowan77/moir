package com.example.fastfloatingmacro.overlay

import android.view.View
import android.view.WindowManager

class OverlayWindowHandle(
    val view: View,
    val params: WindowManager.LayoutParams,
    private val windowManager: WindowManager
) {
    fun updatePositionByDelta(dx: Int, dy: Int) {
        params.x += dx
        params.y += dy
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    fun setPosition(x: Int, y: Int) {
        params.x = x
        params.y = y
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    fun updateFlags(flags: Int) {
        params.flags = flags
        runCatching { windowManager.updateViewLayout(view, params) }
    }
}
