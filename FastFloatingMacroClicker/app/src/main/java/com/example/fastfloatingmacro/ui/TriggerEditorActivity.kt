package com.example.fastfloatingmacro.ui

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.fastfloatingmacro.FastFloatingMacroApp
import com.example.fastfloatingmacro.databinding.ActivityTriggerEditorBinding
import com.example.fastfloatingmacro.model.MacroTriggerMode
import com.example.fastfloatingmacro.model.TriggerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TriggerEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTriggerEditorBinding
    private var trigger: TriggerConfig? = null
    private var targetIds: List<String?> = emptyList()
    private var macroIds: List<String?> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTriggerEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "Trigger Editor"

        val modes = MacroTriggerMode.entries
        binding.spinnerMode.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            modes.map { it.name }
        )

        lifecycleScope.launch {
            val repo = FastFloatingMacroApp.instance.configRepository
            withContext(Dispatchers.IO) { repo.load() }
            val profile = repo.getActiveProfileOrNull()
            val triggerId = intent.getStringExtra(EXTRA_TRIGGER_ID)
            trigger = profile?.triggers?.firstOrNull { it.id == triggerId }
            if (trigger == null) {
                Toast.makeText(this@TriggerEditorActivity, "Trigger not found", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            val current = trigger!!
            binding.inputName.setText(current.name)
            binding.inputLabel.setText(current.label)
            binding.inputWidth.setText(current.widthDp.toString())
            binding.inputHeight.setText(current.heightDp.toString())
            binding.inputOpacity.setText(current.opacity.toString())
            binding.inputFixedRepeat.setText(current.fixedMacroRepeatCount.toString())
            binding.switchLocked.isChecked = current.locked
            binding.switchVisible.isChecked = current.visible
            binding.switchVibration.isChecked = current.vibrationEnabled
            binding.spinnerMode.setSelection(modes.indexOf(current.triggerMode).coerceAtLeast(0))

            val targets = listOf<String?>(null) + (profile?.targets?.map { it.id } ?: emptyList())
            targetIds = targets
            binding.spinnerTarget.adapter = ArrayAdapter(
                this@TriggerEditorActivity,
                android.R.layout.simple_spinner_dropdown_item,
                targets.map { id ->
                    if (id == null) "(none)" else profile?.targets?.firstOrNull { it.id == id }?.name ?: id
                }
            )
            binding.spinnerTarget.setSelection(targets.indexOf(current.targetId).coerceAtLeast(0))

            val macros = listOf<String?>(null) + (profile?.macros?.map { it.id } ?: emptyList())
            macroIds = macros
            binding.spinnerMacro.adapter = ArrayAdapter(
                this@TriggerEditorActivity,
                android.R.layout.simple_spinner_dropdown_item,
                macros.map { id ->
                    if (id == null) "(none)" else profile?.macros?.firstOrNull { it.id == id }?.name ?: id
                }
            )
            binding.spinnerMacro.setSelection(macros.indexOf(current.macroId).coerceAtLeast(0))
        }

        binding.buttonSave.setOnClickListener { save() }
    }

    private fun save() {
        val current = trigger ?: return
        val opacity = binding.inputOpacity.text.toString().toFloatOrNull() ?: current.opacity
        if (opacity < 0.1f || opacity > 1f) {
            Toast.makeText(this, "Opacity must be between 0.1 and 1.0", Toast.LENGTH_SHORT).show()
            return
        }
        val mode = MacroTriggerMode.entries[binding.spinnerMode.selectedItemPosition]
        if (mode == MacroTriggerMode.INFINITE_REPEAT) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Enable infinite repeat?")
                .setMessage("Infinite repeat runs until stopped by trigger, floating stop, notification stop, safety runtime or accessibility disconnect.")
                .setPositiveButton("Enable") { _, _ -> persist(current, mode, opacity) }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            persist(current, mode, opacity)
        }
    }

    private fun persist(current: TriggerConfig, mode: MacroTriggerMode, opacity: Float) {
        val updated = current.copy(
            name = binding.inputName.text.toString().ifBlank { current.name },
            label = binding.inputLabel.text.toString().ifBlank { current.label },
            widthDp = binding.inputWidth.text.toString().toIntOrNull() ?: current.widthDp,
            heightDp = binding.inputHeight.text.toString().toIntOrNull() ?: current.heightDp,
            opacity = opacity,
            locked = binding.switchLocked.isChecked,
            visible = binding.switchVisible.isChecked,
            vibrationEnabled = binding.switchVibration.isChecked,
            triggerMode = mode,
            targetId = targetIds.getOrNull(binding.spinnerTarget.selectedItemPosition),
            macroId = macroIds.getOrNull(binding.spinnerMacro.selectedItemPosition),
            fixedMacroRepeatCount = binding.inputFixedRepeat.text.toString().toIntOrNull()
                ?: current.fixedMacroRepeatCount
        )
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                FastFloatingMacroApp.instance.configRepository.upsertTrigger(updated)
            }
            Toast.makeText(this@TriggerEditorActivity, "Trigger saved", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        const val EXTRA_TRIGGER_ID = "trigger_id"
    }
}
