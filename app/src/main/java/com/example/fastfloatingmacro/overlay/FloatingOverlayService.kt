package com.example.fastfloatingmacro.overlay

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.example.fastfloatingmacro.MainActivity
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.accessibility.ClickAccessibilityService
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.macro.MacroExecutionEngine
import com.example.fastfloatingmacro.macro.MacroExecutionState
import com.example.fastfloatingmacro.macro.MacroExecutionStatus
import com.example.fastfloatingmacro.macro.StopReason
import com.example.fastfloatingmacro.macro.toHistoryEntry
import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.AppConfig
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.ui.TargetEditorActivity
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
    TargetMarkerView.Listener,
    FloatingControllerView.Listener,
    CoordinateCaptureView.Listener {

    private lateinit var repository: ConfigRepository
    private lateinit var overlayManager: OverlayManager
    private lateinit var engine: MacroExecutionEngine

    private var lastStatus = MacroExecutionStatus()
    private var lastNotificationText: String? = null
    private val capturedTargetIds = ArrayList<String>()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val settings = repository.snapshot.settings
            val stopBecauseScreenOff = intent?.action == Intent.ACTION_SCREEN_OFF &&
                settings.stopOnScreenOff
            val keyguard = getSystemService(KeyguardManager::class.java)
            val stopBecauseLocked = settings.stopOnDeviceLock &&
                keyguard?.isKeyguardLocked == true
            if (stopBecauseScreenOff || stopBecauseLocked) {
                engine.stopAll(StopReason.USER_STOP)
            }
        }
    }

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
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        lifecycleScope.launch {
            engine.status.collect { status -> onExecutionStatus(status) }
        }
        lifecycleScope.launch {
            engine.reports.collect { report ->
                Log.i(TAG, "Timing report\n" + report.toReadableText())
                repository.addHistoryEntry(report.toHistoryEntry())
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
            ACTION_TOGGLE_PAUSE -> engine.togglePause()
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
        runCatching { unregisterReceiver(screenReceiver) }
        engine.shutdown()
        engineReference = null
        overlayManager.removeAll()
        super.onDestroy()
    }

    private fun applyConfig(app: AppConfig) {
        val profile = app.activeProfile
        // A profile carries its own presentation settings, so either source can turn them on.
        overlayManager.performanceMode =
            app.settings.performanceMode || profile?.performanceMode == true
        overlayManager.showTouchFeedback =
            app.settings.showTouchFeedback && profile?.showTouchFeedback != false
        overlayManager.editMode = app.settings.editMode
        if (profile == null) return
        overlayManager.syncTriggers(profile)
        overlayManager.syncTargets(profile)
        engine.updateCache(profile, app.settings)
        if (app.settings.showController) {
            overlayManager.showController(profile, this)
            overlayManager.applyControllerConfig(profile)
            overlayManager.controllerView()?.bindStatus(lastStatus)
        } else {
            overlayManager.hideController()
        }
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
        lastStatus = status
        overlayManager.controllerView()?.bindStatus(status)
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
        if (text != lastNotificationText) {
            lastNotificationText = text
            updateNotification(text)
        }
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
        startActivity(
            TargetEditorActivity.intent(this, target.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    // ---------------------------------------------------- controller callbacks

    override fun onControllerMoved(x: Int, y: Int) {
        overlayManager.moveController(x, y)
    }

    override fun onControllerMoveFinished(x: Int, y: Int) {
        repository.updateActiveProfile { it.copy(controllerX = x, controllerY = y) }
    }

    override fun onControllerResized(width: Int, height: Int) {
        overlayManager.resizeController(width, height)
    }

    override fun onControllerResizeFinished(width: Int, height: Int) {
        val basePx = CoordinateUtils.dpToPx(this, 250).coerceAtLeast(1)
        repository.updateActiveProfile { it.copy(controllerScale = width.toFloat() / basePx) }
    }

    override fun onControllerLockChanged(locked: Boolean) {
        repository.updateActiveProfile { it.copy(controllerLocked = locked) }
    }

    override fun onControllerCollapsedChanged(collapsed: Boolean) {
        repository.updateActiveProfile { it.copy(controllerCollapsed = collapsed) }
    }

    override fun onControllerOpacityChanged(opacity: Float) {
        repository.updateActiveProfile { it.copy(controllerOpacity = opacity.coerceIn(0.1f, 1f)) }
    }

    override fun onControllerClosed() {
        repository.updateSettings { it.copy(showController = false) }
    }

    override fun onEditModeChanged(enabled: Boolean) {
        repository.updateSettings { it.copy(editMode = enabled) }
    }

    override fun onAddTrigger() {
        val created = repository.addNewTrigger()
        if (created == null) {
            toast(getString(R.string.toast_trigger_limit))
        } else {
            toast(getString(R.string.toast_trigger_added, created.triggerNumber))
        }
    }

    override fun onAddTarget() {
        val profile = repository.activeProfile()
        val trigger = profile?.triggers?.firstOrNull { it.targetId == null }
        val target = repository.addNewTarget(trigger?.id)
        if (target == null) {
            toast(getString(R.string.toast_no_trigger_for_target))
        } else {
            toast(getString(R.string.toast_target_added, target.number))
        }
    }

    override fun onShowAllTargets() {
        repository.setAllTargetsVisible(true)
    }

    override fun onHideAllTargets() {
        repository.setAllTargetsVisible(false)
    }

    override fun onLockAll() {
        repository.setAllLocked(true)
    }

    override fun onUnlockAll() {
        repository.setAllLocked(false)
    }

    override fun onSaveLayout() {
        saveCurrentLayout()
        toast(getString(R.string.toast_layout_saved))
    }

    override fun onStartCaptureMode() {
        capturedTargetIds.clear()
        overlayManager.showCapture(this)
        overlayManager.updateCaptureCount(0)
    }

    override fun onStartMacro() {
        val macroId = lastStatus.macroId
            ?: repository.activeProfile()?.macros?.firstOrNull { it.enabled }?.id
        if (macroId == null) {
            toast(getString(R.string.toast_no_macro_available))
            return
        }
        engine.startMacroById(macroId)
    }

    override fun onTogglePause() {
        engine.togglePause()
    }

    override fun onStopMacro() {
        engine.stopAll(StopReason.USER_STOP)
    }

    override fun onStopAllMacros() {
        engine.stopAll(StopReason.EMERGENCY_STOP)
    }

    /** Writes the current overlay window positions back into the active profile. */
    private fun saveCurrentLayout() {
        val profile = repository.activeProfile() ?: return
        val metrics = CoordinateUtils.screenMetrics(this)
        profile.triggers.forEach { trigger ->
            val view = overlayManager.triggerView(trigger.id) ?: return@forEach
            repository.updateTriggerPosition(
                triggerId = trigger.id,
                positionX = view.windowX,
                positionY = view.windowY,
                normalizedX = CoordinateUtils.normalize(view.windowX.toFloat(), metrics.widthPx),
                normalizedY = CoordinateUtils.normalize(view.windowY.toFloat(), metrics.heightPx)
            )
        }
        profile.targets.forEach { target ->
            val view = overlayManager.markerView(target.id) ?: return@forEach
            val centre = overlayManager.markerCentre(view)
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
    }

    // ------------------------------------------------------- capture callbacks

    override fun onCoordinateCaptured(x: Float, y: Float) {
        val metrics = CoordinateUtils.screenMetrics(this)
        val target = repository.addNewTarget(null) ?: return
        repository.updateTargetPosition(
            targetId = target.id,
            absoluteX = x,
            absoluteY = y,
            normalizedX = CoordinateUtils.normalize(x, metrics.widthPx),
            normalizedY = CoordinateUtils.normalize(y, metrics.heightPx),
            screenWidth = metrics.widthPx,
            screenHeight = metrics.heightPx,
            orientation = metrics.orientation
        )
        capturedTargetIds.add(target.id)
        overlayManager.updateCaptureCount(capturedTargetIds.size)
    }

    override fun onUndoLastCapture() {
        val last = capturedTargetIds.removeLastOrNull() ?: return
        repository.deleteTarget(last)
        overlayManager.updateCaptureCount(capturedTargetIds.size)
    }

    override fun onClearCaptures() {
        capturedTargetIds.forEach { repository.deleteTarget(it) }
        capturedTargetIds.clear()
        overlayManager.updateCaptureCount(0)
    }

    /** Replays the captured coordinates once so the user can check the order. */
    override fun onPreviewCaptures() {
        if (capturedTargetIds.isEmpty()) {
            toast(getString(R.string.toast_nothing_captured))
            return
        }
        val profile = repository.activeProfile() ?: return
        val actions = capturedTargetIds.mapNotNull { id ->
            profile.target(id)?.let { target ->
                MacroAction.TapAction(
                    target = ActionTarget(targetId = target.id),
                    tapDurationMs = MacroConstants.DEFAULT_TAP_DURATION_MS,
                    delayAfterMs = 150L
                )
            }
        }
        if (actions.isEmpty()) return
        engine.startMacro(
            macro = MacroConfig(
                id = "capture:preview",
                name = getString(R.string.name_capture_preview),
                actions = actions,
                repeatCount = 1
            ),
            triggerId = null,
            repeatCount = 1,
            repeatForever = false,
            pressNanos = TimeUtils.nowNanos()
        )
    }

    override fun onFinishCapture() {
        overlayManager.hideCapture()
        toast(getString(R.string.toast_capture_finished, capturedTargetIds.size))
        capturedTargetIds.clear()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            // The service keeps running with its original notification; only updates are skipped.
            return
        }
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(text))
        }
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
        val pauseIntent = PendingIntent.getService(
            this,
            REQUEST_TOGGLE_PAUSE,
            Intent(this, FloatingOverlayService::class.java).setAction(ACTION_TOGGLE_PAUSE),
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
            .addAction(
                0,
                getString(
                    if (lastStatus.state == MacroExecutionState.PAUSED) {
                        R.string.notification_action_resume
                    } else {
                        R.string.notification_action_pause
                    }
                ),
                pauseIntent
            )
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
        private const val REQUEST_TOGGLE_PAUSE = 13

        const val ACTION_START_SERVICE = "com.example.fastfloatingmacro.action.START_SERVICE"
        const val ACTION_STOP_SERVICE = "com.example.fastfloatingmacro.action.STOP_SERVICE"
        const val ACTION_STOP_MACROS = "com.example.fastfloatingmacro.action.STOP_MACROS"
        const val ACTION_TOGGLE_PAUSE = "com.example.fastfloatingmacro.action.TOGGLE_PAUSE"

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
