package com.example.fastfloatingmacro

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.fastfloatingmacro.overlay.FloatingOverlayService
import com.example.fastfloatingmacro.utility.PermissionUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Optional boot restart. Only starts floating controls when the user has
 * explicitly enabled restart-on-boot and required permissions are present.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) {
            return
        }
        val app = context.applicationContext as? FastFloatingMacroApp ?: return
        val enabled = runBlocking {
            app.settingsRepository.restartOnBoot.first()
        }
        if (!enabled) {
            Log.i(TAG, "Restart on boot disabled")
            return
        }
        if (!PermissionUtils.canDrawOverlays(context)) {
            Log.w(TAG, "Cannot restart overlays: overlay permission missing")
            return
        }
        FloatingOverlayService.start(context)
        Log.i(TAG, "Requested floating controls restart after boot")
    }

    companion object {
        private const val TAG = "BootCompletedReceiver"
    }
}
