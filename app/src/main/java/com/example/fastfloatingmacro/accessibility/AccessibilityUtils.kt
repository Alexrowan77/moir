package com.example.fastfloatingmacro.accessibility

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.text.TextUtils

object AccessibilityUtils {

    /**
     * Reports whether the user enabled this application's accessibility service.
     *
     * Android intentionally does not allow an application to enable its own accessibility
     * service, so the user has to do it in Android settings.
     */
    fun isServiceEnabled(context: Context): Boolean {
        if (ClickAccessibilityService.isConnected) return true
        val expected = ComponentName(context, ClickAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        )
        if (TextUtils.isEmpty(enabledServices)) return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val candidate = ComponentName.unflattenFromString(splitter.next())
            if (candidate != null && candidate == expected) return true
        }
        return false
    }

    fun isServiceConnected(): Boolean = ClickAccessibilityService.isConnected
}
