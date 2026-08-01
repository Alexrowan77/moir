package com.example.fastfloatingmacro

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.fastfloatingmacro.databinding.ActivityMainBinding
import com.example.fastfloatingmacro.overlay.FloatingOverlayService
import com.example.fastfloatingmacro.ui.CoordinateCaptureActivity
import com.example.fastfloatingmacro.ui.ExecutionReportActivity
import com.example.fastfloatingmacro.ui.MacroManagerActivity
import com.example.fastfloatingmacro.ui.ProfileManagerActivity
import com.example.fastfloatingmacro.ui.TriggerListActivity
import com.example.fastfloatingmacro.utility.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshStatus()
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }
            if (text.isNullOrBlank()) {
                Toast.makeText(this@MainActivity, "Import failed", Toast.LENGTH_SHORT).show()
                return@launch
            }
            runCatching {
                withContext(Dispatchers.IO) {
                    FastFloatingMacroApp.instance.configRepository.importFullConfigJson(text)
                }
                Toast.makeText(this@MainActivity, "Configuration imported", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(
                    this@MainActivity,
                    "Invalid import: ${it.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        bindClicks()
        observeSettings()
        lifecycleScope.launch(Dispatchers.IO) {
            FastFloatingMacroApp.instance.configRepository.load()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "Capture Coordinates")
        menu.add(0, 2, 1, "Execution Report")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            1 -> {
                startActivity(Intent(this, CoordinateCaptureActivity::class.java))
                true
            }
            2 -> {
                startActivity(Intent(this, ExecutionReportActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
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
                withContext(Dispatchers.IO) {
                    FastFloatingMacroApp.instance.configRepository.setPerformanceMode(isChecked)
                }
            }
        }
        binding.switchShowTouchFeedback.setOnCheckedChangeListener { _, isChecked ->
            lifecycleScope.launch {
                FastFloatingMacroApp.instance.settingsRepository.setShowTouchFeedback(isChecked)
                withContext(Dispatchers.IO) {
                    FastFloatingMacroApp.instance.configRepository.setShowTouchFeedback(isChecked)
                }
            }
        }

        binding.buttonAddTrigger.setOnClickListener {
            val service = FloatingOverlayService.instance
            if (service != null) {
                service.addTriggerFromUi()
                Toast.makeText(this, "Trigger added", Toast.LENGTH_SHORT).show()
            } else {
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        val repo = FastFloatingMacroApp.instance.configRepository
                        repo.load()
                        val profile = repo.getActiveProfileOrNull() ?: return@withContext
                        val number = (profile.triggers.maxOfOrNull { it.triggerNumber } ?: 0) + 1
                        repo.upsertTrigger(repo.createDefaultTrigger(number))
                    }
                    Toast.makeText(
                        this@MainActivity,
                        "Trigger saved. Start Floating Controls to show it.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        binding.buttonManageTriggers.setOnClickListener {
            startActivity(Intent(this, TriggerListActivity::class.java))
        }
        binding.buttonManageMacros.setOnClickListener {
            startActivity(Intent(this, MacroManagerActivity::class.java))
        }
        binding.buttonManageProfiles.setOnClickListener {
            startActivity(Intent(this, ProfileManagerActivity::class.java))
        }
        binding.buttonImportConfiguration.setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "text/*"))
        }
        binding.buttonExportConfiguration.setOnClickListener {
            lifecycleScope.launch {
                val json = withContext(Dispatchers.IO) {
                    FastFloatingMacroApp.instance.configRepository.exportFullConfigJson()
                }
                val file = withContext(Dispatchers.IO) {
                    val out = File(cacheDir, "ffmc-config-export.json")
                    out.writeText(json)
                    out
                }
                val uri = FileProvider.getUriForFile(
                    this@MainActivity,
                    "${packageName}.fileprovider",
                    file
                )
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(share, "Export Configuration"))
            }
        }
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
