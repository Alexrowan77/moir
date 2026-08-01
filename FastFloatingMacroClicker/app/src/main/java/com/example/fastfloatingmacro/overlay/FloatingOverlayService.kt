package com.example.fastfloatingmacro.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.fastfloatingmacro.FastFloatingMacroApp
import com.example.fastfloatingmacro.MainActivity
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.macro.MacroExecutionEngine
import com.example.fastfloatingmacro.macro.MacroExecutionState
import com.example.fastfloatingmacro.utility.PermissionUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FloatingOverlayService : Service() {

    private lateinit var overlayManager: OverlayManager
    private lateinit var engine: MacroExecutionEngine
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF,
                Intent.ACTION_USER_PRESENT -> {
                    // Optional automatic stopping of macros on lock/screen-off.
                    engine.emergencyStop("Screen off / lock detected")
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        _isRunning.value = true
        isRunning = true
        createNotificationChannel()

        val app = application as FastFloatingMacroApp
        engine = MacroExecutionEngine(
            appContext = applicationContext,
            macrosByIdProvider = { app.configRepository.macrosById },
            targetsByIdProvider = { app.configRepository.targetsById },
            performanceModeProvider = { app.configRepository.performanceMode }
        )
        app.macroExecutionEngine = engine
        overlayManager = OverlayManager(this, app.configRepository, engine)

        scope.launch(Dispatchers.IO) {
            app.configRepository.load()
            launch(Dispatchers.Main) {
                overlayManager.ensureDefaultTriggerIfEmpty()
            }
        }
        stateJob = scope.launch {
            launch {
                engine.state.collect { snapshot ->
                    val text = buildString {
                        append(snapshot.state.name)
                        snapshot.macroName?.let { append(" · ").append(it) }
                        append(" · action ").append(snapshot.actionIndex + 1)
                        append(" · loop ").append(snapshot.loopCount)
                        append(" · ").append(snapshot.elapsedMs).append(" ms")
                    }
                    overlayManager.updateMacroControllerStatus(text)
                    if (snapshot.state == MacroExecutionState.IDLE ||
                        snapshot.state == MacroExecutionState.COMPLETED ||
                        snapshot.state == MacroExecutionState.CANCELLED ||
                        snapshot.state == MacroExecutionState.ERROR
                    ) {
                        overlayManager.clearRunningIndicators()
                    }
                }
            }
            launch {
                engine.reports.collect { stats ->
                    withContext(Dispatchers.IO) {
                        app.historyRepository.add(stats)
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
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
            ACTION_PAUSE -> {
                engine.pause()
                return START_STICKY
            }
            ACTION_RESUME -> {
                engine.resume()
                return START_STICKY
            }
            else -> {
                if (!PermissionUtils.canDrawOverlays(this)) {
                    Log.w(TAG, "Overlay permission missing; stopping service")
                    stopSelfSafely()
                    return START_NOT_STICKY
                }
                startAsForeground()
                scope.launch(Dispatchers.IO) {
                    (application as FastFloatingMacroApp).configRepository.load()
                    launch(Dispatchers.Main) {
                        overlayManager.showAllFromMemory()
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        stateJob?.cancel()
        engine.emergencyStop("Foreground service terminated")
        engine.shutdown()
        overlayManager.removeAll()
        (application as? FastFloatingMacroApp)?.macroExecutionEngine = null
        scope.cancel()
        instance = null
        isRunning = false
        _isRunning.value = false
        Log.i(TAG, "FloatingOverlayService destroyed")
        super.onDestroy()
    }

    fun emergencyStopAll() {
        Log.i(TAG, "Emergency stop all")
        engine.emergencyStop("Emergency stop")
        overlayManager.clearRunningIndicators()
        val broadcast = Intent(ACTION_EMERGENCY_STOP_BROADCAST).setPackage(packageName)
        sendBroadcast(broadcast)
    }

    fun refreshOverlays() {
        scope.launch(Dispatchers.IO) {
            (application as FastFloatingMacroApp).configRepository.load()
            launch(Dispatchers.Main) {
                overlayManager.showAllFromMemory()
            }
        }
    }

    fun addTriggerFromUi() {
        overlayManager.addTrigger()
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
        const val ACTION_PAUSE = "com.example.fastfloatingmacro.action.PAUSE"
        const val ACTION_RESUME = "com.example.fastfloatingmacro.action.RESUME"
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
            startForegroundCompat(context, intent)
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
                startForegroundCompat(context, intent)
            } else {
                val broadcast = Intent(ACTION_EMERGENCY_STOP_BROADCAST)
                    .setPackage(context.packageName)
                context.sendBroadcast(broadcast)
            }
        }

        private fun startForegroundCompat(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
