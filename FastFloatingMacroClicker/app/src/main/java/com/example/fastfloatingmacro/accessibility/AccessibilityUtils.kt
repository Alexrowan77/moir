package com.example.fastfloatingmacro.accessibility

object AccessibilityUtils {
    fun isServiceConnected(): Boolean {
        return ClickAccessibilityService.instance != null
    }
}
