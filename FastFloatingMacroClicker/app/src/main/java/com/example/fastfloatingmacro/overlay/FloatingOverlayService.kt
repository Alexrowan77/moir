package com.example.fastfloatingmacro.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.fastfloatingmacro.MainActivity
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.utility.PermissionUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FloatingOverlayService : Service() {

    private lateinit var overlayManager: OverlayManager

    override fun onCreate() {
        super.onCreate()
        instance = this
        _isRunning.value = true
        isRunning = true
        createNotificationChannel()
        overlayManager = OverlayManager(this)
        Log.i(TAG, "FloatingOverlayService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_CONTROLS -> {
                stopSelfSafely()
                return START_NOT_STICKY
            }
            ACTION_EMERGENCY_STOP -> {
                emergencyStopAll()
                return START_STICKY
            }
            else -> {
                if (!PermissionUtils.canDrawOverlays(this)) {
                    Log.w(TAG, "Overlay permission missing; stopping service")
                    stopSelfSafely()
                    return START_NOT_STICKY
                }
                startAsForeground()
                overlayManager.ensureStageOnePlaceholder()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        overlayManager.removeAll()
        instance = null
        isRunning = false
        _isRunning.value = false
        Log.i(TAG, "FloatingOverlayService destroyed")
        super.onDestroy()
    }

    fun emergencyStopAll() {
        Log.i(TAG, "Emergency stop all")
        overlayManager.clearRunningIndicators()
        // Macro engine stop will be wired in later stages.
        val broadcast = Intent(ACTION_EMERGENCY_STOP_BROADCAST)
            .setPackage(packageName)
        sendBroadcast(broadcast)
    }

    private fun startAsForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopControlsIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingOverlayService::class.java).setAction(ACTION_STOP_CONTROLS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val emergencyIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, FloatingOverlayService::class.java).setAction(ACTION_EMERGENCY_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_text))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                R.drawable.ic_notification,
                getString(R.string.notification_action_stop),
                emergencyIntent
            )
            .addAction(
                R.drawable.ic_notification,
                getString(R.string.notification_action_stop_controls),
                stopControlsIntent
            )
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.overlay_notification_channel_description)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun stopSelfSafely() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val TAG = "FloatingOverlayService"
        const val CHANNEL_ID = "floating_controls"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP_CONTROLS = "com.example.fastfloatingmacro.action.STOP_CONTROLS"
        const val ACTION_EMERGENCY_STOP = "com.example.fastfloatingmacro.action.EMERGENCY_STOP"
        const val ACTION_EMERGENCY_STOP_BROADCAST =
            "com.example.fastfloatingmacro.action.EMERGENCY_STOP_BROADCAST"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var instance: FloatingOverlayService? = null
            private set

        private val _isRunning = MutableStateFlow(false)
        val runningState: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java)
            ContextCompatStartForeground(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java)
                .setAction(ACTION_STOP_CONTROLS)
            context.startService(intent)
        }

        fun requestEmergencyStop(context: Context) {
            if (isRunning) {
                val intent = Intent(context, FloatingOverlayService::class.java)
                    .setAction(ACTION_EMERGENCY_STOP)
                ContextCompatStartForeground(context, intent)
            } else {
                val broadcast = Intent(ACTION_EMERGENCY_STOP_BROADCAST)
                    .setPackage(context.packageName)
                context.sendBroadcast(broadcast)
            }
        }

        private fun ContextCompatStartForeground(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
