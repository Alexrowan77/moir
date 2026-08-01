package com.example.fastfloatingmacro.ui

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ActivityListScreenBinding
import com.example.fastfloatingmacro.macro.StopReason
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.overlay.FloatingOverlayService
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.repository.ProfileRepository
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MacroManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListScreenBinding
    private val repository by lazy { ConfigRepository.get(this) }
    private val profiles by lazy { ProfileRepository.get(this) }

    private var exportingMacroId: String? = null

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { readMacro(it) } }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { writeMacro(it) } }

    private val adapter = MacroListAdapter(
        onEdit = { macro -> startActivity(MacroEditorActivity.intent(this, macro.id)) },
        onTest = { macro -> testMacro(macro) },
        onMore = { macro -> showMore(macro) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.title_macro_manager)

        binding.buttonPrimary.setText(R.string.action_new_macro)
        binding.buttonPrimary.setOnClickListener { promptName() }
        binding.buttonSecondary.visibility = View.VISIBLE
        binding.buttonSecondary.setText(R.string.action_import_macro)
        binding.buttonSecondary.setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        binding.buttonTertiary.visibility = View.VISIBLE
        binding.buttonTertiary.setText(R.string.action_stop)
        binding.buttonTertiary.setOnClickListener {
            FloatingOverlayService.engineReference?.stopAll(StopReason.USER_STOP)
        }
        binding.textEmpty.setText(R.string.empty_macro_list)
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        lifecycleScope.launch {
            repository.load()
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.config.collect { config ->
                    val profile = config.activeProfile
                    adapter.submit(profile)
                    binding.textEmpty.visibility =
                        if (profile?.macros.isNullOrEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun promptName() {
        val input = EditText(this).apply {
            setText(getString(R.string.default_macro_name))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.action_new_macro)
            .setView(input)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save) { _, _ ->
                val name = input.text.toString().ifBlank { getString(R.string.default_macro_name) }
                val macro = repository.createMacro(name)
                startActivity(MacroEditorActivity.intent(this, macro.id))
            }
            .show()
    }

    private fun testMacro(macro: MacroConfig) {
        val engine = FloatingOverlayService.engineReference
        if (engine == null) {
            toast(getString(R.string.toast_start_service_first))
            return
        }
        engine.startMacro(
            macro = macro,
            triggerId = null,
            repeatCount = 1,
            repeatForever = false,
            pressNanos = TimeUtils.nowNanos()
        )
    }

    private fun showMore(macro: MacroConfig) {
        val options = arrayOf(
            getString(R.string.action_rename),
            getString(R.string.action_duplicate),
            getString(
                if (macro.enabled) R.string.action_disable else R.string.action_enable
            ),
            getString(R.string.action_assign_to_trigger),
            getString(R.string.action_unassign),
            getString(R.string.action_export_macro),
            getString(R.string.action_delete)
        )
        AlertDialog.Builder(this)
            .setTitle(macro.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> rename(macro)
                    1 -> repository.duplicateMacro(macro.id)
                    2 -> repository.upsertMacro(macro.copy(enabled = !macro.enabled))
                    3 -> assign(macro)
                    4 -> repository.unassignMacroFromTriggers(macro.id)
                    5 -> {
                        exportingMacroId = macro.id
                        exportLauncher.launch(macro.name.replace(' ', '_') + ".json")
                    }

                    6 -> confirmDelete(macro)
                }
            }
            .show()
    }

    private fun rename(macro: MacroConfig) {
        val input = EditText(this).apply { setText(macro.name) }
        AlertDialog.Builder(this)
            .setTitle(R.string.action_rename)
            .setView(input)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save) { _, _ ->
                val name = input.text.toString().ifBlank { macro.name }
                repository.upsertMacro(
                    macro.copy(name = name, updatedAt = TimeUtils.nowWallClockMillis())
                )
            }
            .show()
    }

    private fun assign(macro: MacroConfig) {
        val triggers = repository.activeProfile()?.triggers?.sortedBy { it.triggerNumber }.orEmpty()
        if (triggers.isEmpty()) {
            toast(getString(R.string.toast_no_trigger_for_target))
            return
        }
        val labels = triggers.map { "${it.triggerNumber}: ${it.name}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.action_assign_to_trigger)
            .setItems(labels) { _, which ->
                repository.assignMacroToTrigger(macro.id, triggers[which].id)
                toast(getString(R.string.toast_assigned, triggers[which].triggerNumber))
            }
            .show()
    }

    private fun confirmDelete(macro: MacroConfig) {
        AlertDialog.Builder(this)
            .setTitle(R.string.action_delete)
            .setMessage(getString(R.string.confirm_delete, macro.name))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                repository.deleteMacro(macro.id)
            }
            .show()
    }

    private fun writeMacro(uri: Uri) {
        val macroId = exportingMacroId ?: return
        val json = profiles.exportMacro(macroId) ?: return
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

    private fun readMacro(uri: Uri) {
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
            when (val result = profiles.importMacro(json)) {
                is ProfileRepository.ImportResult.Success ->
                    toast(getString(R.string.toast_imported, result.profileNames.joinToString()))

                is ProfileRepository.ImportResult.Invalid -> AlertDialog.Builder(this@MacroManagerActivity)
                    .setTitle(R.string.title_import_rejected)
                    .setMessage(
                        getString(R.string.message_macro_import_rejected) + "\n\n" +
                            result.problems.joinToString("\n")
                    )
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
