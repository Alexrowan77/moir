package com.example.fastfloatingmacro

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.CompoundButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import com.example.fastfloatingmacro.accessibility.AccessibilityUtils
import com.example.fastfloatingmacro.databinding.ActivityMainBinding
import com.example.fastfloatingmacro.model.AppSettings
import com.example.fastfloatingmacro.overlay.FloatingOverlayService
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.repository.ProfileRepository
import com.example.fastfloatingmacro.ui.MacroManagerActivity
import com.example.fastfloatingmacro.ui.ProfileManagerActivity
import com.example.fastfloatingmacro.ui.TimingReportActivity
import com.example.fastfloatingmacro.ui.TriggerManagerActivity
import com.example.fastfloatingmacro.utility.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val repository by lazy { ConfigRepository.get(this) }

    private val profileRepository by lazy { ProfileRepository.get(this) }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshStatus() }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { importConfiguration(it) } }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { exportConfiguration(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.buttonOverlaySettings.setOnClickListener {
            openSettings(PermissionUtils.overlaySettingsIntent(this))
        }
        binding.buttonAccessibilitySettings.setOnClickListener {
            openSettings(PermissionUtils.accessibilitySettingsIntent())
        }
        binding.buttonNotificationPermission.setOnClickListener { requestNotifications() }
        binding.buttonStartService.setOnClickListener { startFloatingControls() }
        binding.buttonStopService.setOnClickListener { stopFloatingControls() }
        binding.buttonRefreshStatus.setOnClickListener { refreshStatus() }
        binding.buttonEmergencyStop.setOnClickListener {
            FloatingOverlayService.requestEmergencyStop(this)
            toast(getString(R.string.toast_emergency_stop))
        }
        binding.buttonAddTrigger.setOnClickListener { addTrigger() }
        binding.buttonManageTriggers.setOnClickListener {
            startActivity(Intent(this, TriggerManagerActivity::class.java))
        }
        binding.buttonManageProfiles.setOnClickListener {
            startActivity(Intent(this, ProfileManagerActivity::class.java))
        }
        binding.buttonImportConfiguration.setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        binding.buttonExportConfiguration.setOnClickListener {
            exportLauncher.launch("fast_floating_macro_configuration.json")
        }
        binding.buttonTimingReport.setOnClickListener {
            startActivity(Intent(this, TimingReportActivity::class.java))
        }
        binding.buttonManageMacros.setOnClickListener {
            startActivity(Intent(this, MacroManagerActivity::class.java))
        }
        binding.buttonAddTarget.setOnClickListener { addTargetForNextTrigger() }
        binding.buttonShowTargets.setOnClickListener { repository.setAllTargetsVisible(true) }
        binding.buttonHideTargets.setOnClickListener { repository.setAllTargetsVisible(false) }
        binding.buttonLockAll.setOnClickListener { setAllTriggersLocked(true) }
        binding.buttonUnlockAll.setOnClickListener { setAllTriggersLocked(false) }
        binding.switchEditMode.bindSetting { settings, checked -> settings.copy(editMode = checked) }
        binding.switchPerformanceMode.bindSetting { settings, checked ->
            // Kept on the profile as well, because a profile carries its own presentation.
            repository.updateActiveProfile { it.copy(performanceMode = checked) }
            settings.copy(performanceMode = checked)
        }
        binding.switchTouchFeedback.bindSetting { settings, checked ->
            repository.updateActiveProfile { it.copy(showTouchFeedback = checked) }
            settings.copy(showTouchFeedback = checked)
        }
        binding.switchHighPrecision.bindSetting { settings, checked ->
            settings.copy(highPrecisionTiming = checked)
        }
        binding.switchShowController.bindSetting { settings, checked ->
            settings.copy(showController = checked)
        }
        binding.switchStartOnBoot.bindSetting { settings, checked ->
            settings.copy(startOnBoot = checked)
        }
        binding.switchStopOnScreenOff.bindSetting { settings, checked ->
            settings.copy(stopOnScreenOff = checked)
        }
        binding.switchStopOnLock.bindSetting { settings, checked ->
            settings.copy(stopOnDeviceLock = checked)
        }
        binding.switchHistory.bindSetting { settings, checked ->
            settings.copy(historyEnabled = checked)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                FloatingOverlayService.running.collect { refreshStatus() }
            }
        }
        lifecycleScope.launch {
            repository.load()
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.config.collect { config ->
                    val profile = config.activeProfile
                    binding.textTriggerCount.text = getString(
                        R.string.label_trigger_count,
                        profile?.triggers?.size ?: 0
                    )
                    binding.textTargetCount.text = getString(
                        R.string.label_target_count,
                        profile?.targets?.size ?: 0
                    )
                    val settings = config.settings
                    binding.switchEditMode.applyState(settings.editMode)
                    binding.switchPerformanceMode.applyState(settings.performanceMode)
                    binding.switchTouchFeedback.applyState(settings.showTouchFeedback)
                    binding.switchHighPrecision.applyState(settings.highPrecisionTiming)
                    binding.switchShowController.applyState(settings.showController)
                    binding.switchStartOnBoot.applyState(settings.startOnBoot)
                    binding.switchStopOnScreenOff.applyState(settings.stopOnScreenOff)
                    binding.switchStopOnLock.applyState(settings.stopOnDeviceLock)
                    binding.switchHistory.applyState(settings.historyEnabled)
                }
            }
        }
    }

    private fun addTrigger() {
        val created = repository.addNewTrigger()
        if (created == null) {
            toast(getString(R.string.toast_trigger_limit))
            return
        }
        toast(getString(R.string.toast_trigger_added, created.triggerNumber))
    }

    private fun addTargetForNextTrigger() {
        val profile = repository.activeProfile()
        val trigger = profile?.triggers?.firstOrNull { it.targetId == null }
            ?: profile?.triggers?.firstOrNull()
        if (trigger == null) {
            toast(getString(R.string.toast_no_trigger_for_target))
            return
        }
        val target = repository.addNewTarget(trigger.id) ?: return
        toast(getString(R.string.toast_target_added, target.number))
    }

    private fun setAllTriggersLocked(locked: Boolean) {
        repository.updateActiveProfile { profile ->
            profile.copy(triggers = profile.triggers.map { it.copy(locked = locked) })
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun startFloatingControls() {
        if (!PermissionUtils.hasOverlayPermission(this)) {
            toast(getString(R.string.toast_overlay_permission_required))
            openSettings(PermissionUtils.overlaySettingsIntent(this))
            return
        }
        if (!PermissionUtils.hasNotificationPermission(this)) {
            requestNotifications()
        }
        FloatingOverlayService.start(this)
        toast(getString(R.string.toast_service_started))
        refreshStatus()
    }

    private fun stopFloatingControls() {
        FloatingOverlayService.stop(this)
        toast(getString(R.string.toast_service_stopped))
        refreshStatus()
    }

    private fun requestNotifications() {
        if (PermissionUtils.requiresRuntimeNotificationPermission()) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openSettings(PermissionUtils.notificationSettingsIntent(this))
        }
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (error: ActivityNotFoundException) {
            toast(getString(R.string.toast_settings_unavailable))
        }
    }

    private fun refreshStatus() {
        applyStatus(
            binding.statusOverlay,
            PermissionUtils.hasOverlayPermission(this),
            R.string.status_granted,
            R.string.status_missing
        )
        applyStatus(
            binding.statusAccessibility,
            AccessibilityUtils.isServiceEnabled(this),
            R.string.status_enabled,
            R.string.status_disabled
        )
        applyStatus(
            binding.statusNotification,
            PermissionUtils.hasNotificationPermission(this),
            R.string.status_granted,
            R.string.status_missing
        )
        applyStatus(
            binding.statusService,
            FloatingOverlayService.isRunning,
            R.string.status_running,
            R.string.status_stopped
        )
    }

    private fun applyStatus(view: TextView, ok: Boolean, okText: Int, badText: Int) {
        view.setText(if (ok) okText else badText)
        view.setTextColor(
            ContextCompat.getColor(this, if (ok) R.color.status_ok else R.color.status_bad)
        )
    }

    private fun exportConfiguration(uri: Uri) {
        val json = profileRepository.exportConfiguration()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { it.write(json.encodeToByteArray()) }
                        ?: error("Cannot open the selected file")
                }.isSuccess
            }
            toast(getString(if (ok) R.string.toast_exported else R.string.toast_export_failed))
        }
    }

    private fun importConfiguration(uri: Uri) {
        lifecycleScope.launch {
            val json = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                }.getOrNull()
            }
            if (json == null) {
                toast(getString(R.string.toast_import_read_failed))
                return@launch
            }
            when (val result = profileRepository.importConfiguration(json)) {
                is ProfileRepository.ImportResult.Success ->
                    toast(getString(R.string.toast_imported, result.profileNames.joinToString()))

                is ProfileRepository.ImportResult.Invalid -> AlertDialog.Builder(this@MainActivity)
                    .setTitle(R.string.title_import_rejected)
                    .setMessage(result.problems.joinToString("\n"))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun CompoundButton.bindSetting(transform: (AppSettings, Boolean) -> AppSettings) {
        setOnCheckedChangeListener { view, checked ->
            if (!view.isPressed) return@setOnCheckedChangeListener
            repository.updateSettings { settings -> transform(settings, checked) }
        }
    }

    private fun CompoundButton.applyState(value: Boolean) {
        if (isChecked != value) isChecked = value
    }
}
