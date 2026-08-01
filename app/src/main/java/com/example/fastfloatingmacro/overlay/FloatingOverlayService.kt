package com.example.fastfloatingmacro.overlay

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import com.example.fastfloatingmacro.MainActivity
import com.example.fastfloatingmacro.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Foreground service that owns every floating overlay window and, from stage 5 on, the macro
 * execution engine. A persistent notification is always visible while it runs, so automation
 * can never happen without a visible indicator.
 */
class FloatingOverlayService : LifecycleService() {

    override fun onCreate() {
        super.onCreate()
        runningState.value = true
        startForegroundWithNotification(getString(R.string.notification_text_idle))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopSelfSafely()
                return START_NOT_STICKY
            }

            ACTION_STOP_MACROS -> onEmergencyStopRequested()
            else -> Log.d(TAG, "Service start command: ${intent?.action}")
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runningState.value = false
        super.onDestroy()
    }

    private fun stopSelfSafely() {
        onEmergencyStopRequested()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Stage 1 has no execution engine yet. Later stages stop the macro queue here. */
    private fun onEmergencyStopRequested() {
        Log.i(TAG, "Emergency stop requested")
    }

    private fun startForegroundWithNotification(text: String) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(text), type)
    }

    private fun updateNotification(text: String) {
        if (!runningState.value) return
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            REQUEST_CONTENT,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopMacrosIntent = PendingIntent.getService(
            this,
            REQUEST_STOP_MACROS,
            Intent(this, FloatingOverlayService::class.java).setAction(ACTION_STOP_MACROS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopServiceIntent = PendingIntent.getService(
            this,
            REQUEST_STOP_SERVICE,
            Intent(this, FloatingOverlayService::class.java).setAction(ACTION_STOP_SERVICE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.notification_action_stop_macros), stopMacrosIntent)
            .addAction(0, getString(R.string.notification_action_stop_service), stopServiceIntent)
            .build()
    }

    companion object {
        private const val TAG = "FloatingOverlayService"

        const val NOTIFICATION_CHANNEL_ID = "floating_automation"
        const val NOTIFICATION_ID = 1001

        private const val REQUEST_CONTENT = 10
        private const val REQUEST_STOP_MACROS = 11
        private const val REQUEST_STOP_SERVICE = 12

        const val ACTION_START_SERVICE = "com.example.fastfloatingmacro.action.START_SERVICE"
        const val ACTION_STOP_SERVICE = "com.example.fastfloatingmacro.action.STOP_SERVICE"
        const val ACTION_STOP_MACROS = "com.example.fastfloatingmacro.action.STOP_MACROS"

        private val runningState = MutableStateFlow(false)
        val running: StateFlow<Boolean> = runningState

        val isRunning: Boolean get() = runningState.value

        fun start(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java)
                .setAction(ACTION_START_SERVICE)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java)
                .setAction(ACTION_STOP_SERVICE)
            if (isRunning) {
                context.startService(intent)
            } else {
                context.stopService(Intent(context, FloatingOverlayService::class.java))
            }
        }

        fun requestEmergencyStop(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, FloatingOverlayService::class.java)
                .setAction(ACTION_STOP_MACROS)
            context.startService(intent)
        }
    }
}
