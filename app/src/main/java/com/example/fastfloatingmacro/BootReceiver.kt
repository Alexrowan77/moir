package com.example.fastfloatingmacro

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.fastfloatingmacro.overlay.FloatingOverlayService
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.utility.PermissionUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Optional and off by default. The floating controls only start after a reboot when the user
 * turned *Start floating controls after reboot* on and the overlay permission is still granted.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val config = ConfigRepository.get(appContext).load()
                if (config.settings.startOnBoot &&
                    PermissionUtils.hasOverlayPermission(appContext)
                ) {
                    // Android can still refuse a foreground service start after a reboot.
                    runCatching { FloatingOverlayService.start(appContext) }
                        .onFailure { Log.w(TAG, "Boot start refused by Android", it) }
                } else {
                    Log.i(TAG, "Boot start is off or the overlay permission is missing")
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
