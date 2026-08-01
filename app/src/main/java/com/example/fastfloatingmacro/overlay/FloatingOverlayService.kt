package com.example.fastfloatingmacro.overlay

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.CombinedVibration
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.example.fastfloatingmacro.MainActivity
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.accessibility.ClickAccessibilityService
import com.example.fastfloatingmacro.macro.MacroExecutionEngine
import com.example.fastfloatingmacro.macro.MacroExecutionState
import com.example.fastfloatingmacro.macro.MacroExecutionStatus
import com.example.fastfloatingmacro.macro.StopReason
import com.example.fastfloatingmacro.model.AppConfig
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.ui.TriggerEditorActivity
import com.example.fastfloatingmacro.utility.CoordinateUtils
import com.example.fastfloatingmacro.utility.PermissionUtils
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Foreground service that owns every floating overlay window and, from stage 5 on, the macro
 * execution engine. A persistent notification is always visible while it runs, so automation
 * can never happen without a visible indicator.
 */
class FloatingOverlayService :
    LifecycleService(),
    FloatingTriggerView.Listener,
    TargetMarkerView.Listener {

    private lateinit var repository: ConfigRepository
    private lateinit var overlayManager: OverlayManager
    private lateinit var engine: MacroExecutionEngine

    override fun onCreate() {
        super.onCreate()
        repository = ConfigRepository.get(this)
        overlayManager = OverlayManager(this, repository, this, this)
        engine = MacroExecutionEngine(this, repository)
        engineReference = engine
        runningState.value = true
        startForegroundWithNotification(getString(R.string.notification_text_idle))
        lifecycleScope.launch {
            repository.load()
            repository.config.collect { applyConfig(it) }
        }
        lifecycleScope.launch {
            engine.status.collect { status -> onExecutionStatus(status) }
        }
        lifecycleScope.launch {
            engine.reports.collect { report ->
                Log.i(TAG, "Timing report\n" + report.toReadableText())
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!PermissionUtils.hasOverlayPermission(this)) {
            Log.w(TAG, "Overlay permission missing, stopping service")
            stopSelfSafely()
            return START_NOT_STICKY
        }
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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val profile = repository.activeProfile() ?: return
        overlayManager.onScreenGeometryChanged(profile)
    }

    override fun onDestroy() {
        runningState.value = false
        engine.shutdown()
        engineReference = null
        overlayManager.removeAll()
        super.onDestroy()
    }

    private fun applyConfig(app: AppConfig) {
        overlayManager.performanceMode = app.settings.performanceMode
        overlayManager.editMode = app.settings.editMode
        val profile = app.activeProfile ?: return
        overlayManager.syncTriggers(profile)
        overlayManager.syncTargets(profile)
        engine.updateCache(profile, app.settings)
    }

    private fun stopSelfSafely() {
        onEmergencyStopRequested()
        overlayManager.removeAll()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun onEmergencyStopRequested() {
        Log.i(TAG, "Emergency stop requested")
        if (::engine.isInitialized) engine.stopAll(StopReason.EMERGENCY_STOP)
    }

    private fun onExecutionStatus(status: MacroExecutionStatus) {
        val text = when {
            status.state == MacroExecutionState.RUNNING && status.actionCount > 0 -> getString(
                R.string.notification_text_running,
                status.macroName,
                status.actionNumber,
                status.actionCount
            )

            status.state == MacroExecutionState.PAUSED -> getString(
                R.string.notification_text_paused,
                status.macroName
            )

            else -> getString(R.string.notification_text_idle)
        }
        updateNotification(text)
    }

    // ------------------------------------------------------- trigger callbacks

    override fun onTriggerPressed(
        view: FloatingTriggerView,
        trigger: TriggerConfig,
        pressNanos: Long
    ) {
        engine.onTriggerPressed(trigger, pressNanos)
        if (!ClickAccessibilityService.isConnected) {
            Toast.makeText(this, getString(R.string.toast_accessibility_required), Toast.LENGTH_LONG)
                .show()
            return
        }
        if (!overlayManager.performanceMode && trigger.vibrateOnPress) vibrate()
    }

    override fun onTriggerReleased(view: FloatingTriggerView, trigger: TriggerConfig) {
        engine.onTriggerReleased(trigger)
    }

    override fun onTriggerEditTap(view: FloatingTriggerView, trigger: TriggerConfig) {
        overlayManager.selectedTriggerId = trigger.id
    }

    override fun onTriggerEditLongPress(view: FloatingTriggerView, trigger: TriggerConfig) {
        overlayManager.selectedTriggerId = trigger.id
        startActivity(
            TriggerEditorActivity.intent(this, trigger.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    override fun onTriggerDragged(
        view: FloatingTriggerView,
        trigger: TriggerConfig,
        x: Int,
        y: Int
    ) {
        overlayManager.moveTriggerWindow(view, x, y)
    }

    override fun onTriggerDragFinished(
        view: FloatingTriggerView,
        trigger: TriggerConfig,
        x: Int,
        y: Int
    ) {
        val metrics = CoordinateUtils.screenMetrics(this)
        repository.updateTriggerPosition(
            triggerId = trigger.id,
            positionX = x,
            positionY = y,
            normalizedX = CoordinateUtils.normalize(x.toFloat(), metrics.widthPx),
            normalizedY = CoordinateUtils.normalize(y.toFloat(), metrics.heightPx)
        )
    }

    // -------------------------------------------------------- marker callbacks

    override fun onMarkerDragged(view: TargetMarkerView, target: TargetConfig, x: Int, y: Int) {
        overlayManager.moveMarkerWindow(view, x, y)
    }

    override fun onMarkerDragFinished(
        view: TargetMarkerView,
        target: TargetConfig,
        x: Int,
        y: Int
    ) {
        val centre = overlayManager.markerCentre(view)
        val metrics = CoordinateUtils.screenMetrics(this)
        repository.updateTargetPosition(
            targetId = target.id,
            absoluteX = centre.x,
            absoluteY = centre.y,
            normalizedX = CoordinateUtils.normalize(centre.x, metrics.widthPx),
            normalizedY = CoordinateUtils.normalize(centre.y, metrics.heightPx),
            screenWidth = metrics.widthPx,
            screenHeight = metrics.heightPx,
            orientation = metrics.orientation
        )
    }

    override fun onMarkerTap(view: TargetMarkerView, target: TargetConfig) {
        val centre = overlayManager.markerCentre(view)
        Toast.makeText(
            this,
            getString(
                R.string.toast_marker_coordinate,
                target.number,
                centre.x.toInt(),
                centre.y.toInt()
            ),
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onMarkerLongPress(view: TargetMarkerView, target: TargetConfig) {
        repository.upsertTarget(target.copy(locked = !target.locked))
    }

    // -------------------------------------------------------------- feedback

    private fun vibrate() {
        val effect = VibrationEffect.createOneShot(15L, VibrationEffect.DEFAULT_AMPLITUDE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(VibratorManager::class.java) ?: return
            manager.vibrate(CombinedVibration.createParallel(effect))
        } else {
            @Suppress("DEPRECATION")
            val vibrator = getSystemService(Vibrator::class.java) ?: return
            vibrator.vibrate(effect)
        }
    }

    // ---------------------------------------------------------- notification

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

        /**
         * Set while the service lives so that activities can reach the running engine without
         * binding. Cleared in onDestroy.
         */
        @Volatile
        var engineReference: MacroExecutionEngine? = null
            private set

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
