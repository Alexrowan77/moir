package com.example.fastfloatingmacro

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.fastfloatingmacro.databinding.ActivityMainBinding
import com.example.fastfloatingmacro.overlay.FloatingOverlayService
import com.example.fastfloatingmacro.utility.PermissionUtils
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        bindClicks()
        observeSettings()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun bindClicks() {
        binding.buttonOpenOverlaySettings.setOnClickListener {
            PermissionUtils.openOverlaySettings(this)
        }
        binding.buttonOpenAccessibilitySettings.setOnClickListener {
            PermissionUtils.openAccessibilitySettings(this)
        }
        binding.buttonRequestNotificationPermission.setOnClickListener {
            requestNotificationPermissionIfNeeded()
        }
        binding.buttonStartFloatingControls.setOnClickListener {
            startFloatingControls()
        }
        binding.buttonStopFloatingControls.setOnClickListener {
            FloatingOverlayService.stop(this)
            Toast.makeText(this, R.string.toast_controls_stopped, Toast.LENGTH_SHORT).show()
            binding.root.postDelayed({ refreshStatus() }, 250L)
        }
        binding.buttonEmergencyStopAll.setOnClickListener {
            FloatingOverlayService.requestEmergencyStop(this)
            Toast.makeText(this, R.string.toast_emergency_stop, Toast.LENGTH_SHORT).show()
        }
        binding.switchPerformanceMode.setOnCheckedChangeListener { _, isChecked ->
            lifecycleScope.launch {
                FastFloatingMacroApp.instance.settingsRepository.setPerformanceMode(isChecked)
            }
        }
        binding.switchShowTouchFeedback.setOnCheckedChangeListener { _, isChecked ->
            lifecycleScope.launch {
                FastFloatingMacroApp.instance.settingsRepository.setShowTouchFeedback(isChecked)
            }
        }

        val later = {
            Toast.makeText(this, R.string.toast_stage_later, Toast.LENGTH_SHORT).show()
        }
        binding.buttonAddTrigger.setOnClickListener { later() }
        binding.buttonManageTriggers.setOnClickListener { later() }
        binding.buttonManageMacros.setOnClickListener { later() }
        binding.buttonManageProfiles.setOnClickListener { later() }
        binding.buttonImportConfiguration.setOnClickListener { later() }
        binding.buttonExportConfiguration.setOnClickListener { later() }
    }

    private fun observeSettings() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    FastFloatingMacroApp.instance.settingsRepository.performanceMode.collect { enabled ->
                        if (binding.switchPerformanceMode.isChecked != enabled) {
                            binding.switchPerformanceMode.isChecked = enabled
                        }
                    }
                }
                launch {
                    FastFloatingMacroApp.instance.settingsRepository.showTouchFeedback.collect { enabled ->
                        if (binding.switchShowTouchFeedback.isChecked != enabled) {
                            binding.switchShowTouchFeedback.isChecked = enabled
                        }
                    }
                }
                launch {
                    FloatingOverlayService.runningState.collect {
                        refreshStatus()
                    }
                }
            }
        }
    }

    private fun startFloatingControls() {
        if (!PermissionUtils.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.toast_overlay_required, Toast.LENGTH_LONG).show()
            PermissionUtils.openOverlaySettings(this)
            return
        }
        if (!PermissionUtils.isAccessibilityServiceEnabled(this)) {
            Toast.makeText(this, R.string.toast_accessibility_required, Toast.LENGTH_LONG).show()
            PermissionUtils.openAccessibilitySettings(this)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !PermissionUtils.hasNotificationPermission(this)
        ) {
            requestNotificationPermissionIfNeeded()
        }
        FloatingOverlayService.start(this)
        Toast.makeText(this, R.string.toast_controls_started, Toast.LENGTH_SHORT).show()
        binding.root.postDelayed({ refreshStatus() }, 250L)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            refreshStatus()
            return
        }
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            refreshStatus()
            return
        }
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun refreshStatus() {
        val overlayOk = PermissionUtils.canDrawOverlays(this)
        val a11yOk = PermissionUtils.isAccessibilityServiceEnabled(this)
        val notificationOk = PermissionUtils.hasNotificationPermission(this)
        val serviceRunning = PermissionUtils.isFloatingOverlayServiceRunning(this)

        binding.textOverlayStatus.text = statusLine(
            getString(R.string.overlay_permission),
            overlayOk
        )
        binding.textOverlayStatus.setTextColor(statusColor(overlayOk))

        binding.textAccessibilityStatus.text = statusLine(
            getString(R.string.accessibility_permission),
            a11yOk
        )
        binding.textAccessibilityStatus.setTextColor(statusColor(a11yOk))

        binding.textNotificationStatus.text = statusLine(
            getString(R.string.notification_permission),
            notificationOk
        )
        binding.textNotificationStatus.setTextColor(statusColor(notificationOk))

        val serviceLabel = if (serviceRunning) {
            getString(R.string.status_running)
        } else {
            getString(R.string.status_stopped)
        }
        binding.textForegroundServiceStatus.text =
            "${getString(R.string.foreground_service_status)}: $serviceLabel"
        binding.textForegroundServiceStatus.setTextColor(statusColor(serviceRunning))
    }

    private fun statusLine(label: String, granted: Boolean): String {
        val value = if (granted) {
            getString(R.string.status_granted)
        } else {
            getString(R.string.status_denied)
        }
        return "$label: $value"
    }

    private fun statusColor(ok: Boolean): Int {
        return ContextCompat.getColor(
            this,
            if (ok) R.color.status_ok else R.color.status_bad
        )
    }
}
