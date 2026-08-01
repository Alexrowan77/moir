package com.example.fastfloatingmacro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ActivityTriggerEditorBinding
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.model.MacroTriggerMode
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.model.TriggerBehaviour
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.model.TriggerShape
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.utility.Palette

class TriggerEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTriggerEditorBinding
    private val repository by lazy { ConfigRepository.get(this) }

    private lateinit var triggerId: String
    private var targetOptions: List<TargetConfig?> = emptyList()
    private var macroOptions: List<String?> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTriggerEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.title_trigger_editor)

        triggerId = intent.getStringExtra(EXTRA_TRIGGER_ID).orEmpty()
        val trigger = repository.activeProfile()?.trigger(triggerId)
        if (trigger == null) {
            finish()
            return
        }

        binding.seekOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.labelOpacity.text = getString(R.string.field_opacity, progress)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })

        binding.buttonSave.setOnClickListener { save() }
        binding.buttonDelete.setOnClickListener { delete() }
        binding.buttonCreateTarget.setOnClickListener { createTarget() }

        bind(trigger)
    }

    private fun bind(trigger: TriggerConfig) {
        binding.inputName.setText(trigger.name)
        binding.inputLabel.setText(trigger.label)
        binding.inputNumber.setText(trigger.triggerNumber.toString())
        binding.inputWidth.setText(trigger.widthDp.toString())
        binding.inputHeight.setText(trigger.heightDp.toString())
        binding.seekOpacity.progress = (trigger.opacity * 100f).toInt().coerceIn(5, 100)
        binding.labelOpacity.text = getString(R.string.field_opacity, binding.seekOpacity.progress)
        binding.spinnerShape.setSelection(trigger.shape.ordinal)
        binding.spinnerBackground.setSelection(Palette.indexOf(trigger.backgroundColor))
        binding.spinnerTextColour.setSelection(Palette.indexOf(trigger.textColor))
        binding.switchLocked.isChecked = trigger.locked
        binding.switchVisible.isChecked = trigger.visible
        binding.switchVibrate.isChecked = trigger.vibrateOnPress
        binding.switchPressFeedback.isChecked = trigger.visualPressFeedback
        binding.spinnerBehaviour.setSelection(trigger.behaviour.ordinal)
        binding.spinnerTriggerMode.setSelection(trigger.triggerMode.ordinal)
        binding.inputMacroRepeat.setText(trigger.macroRepeatCount.toString())
        binding.inputTapDuration.setText(trigger.tapDurationMs.toString())
        binding.inputDoubleTapInterval.setText(trigger.doubleTapIntervalMs.toString())
        binding.inputLongPressDuration.setText(trigger.longPressDurationMs.toString())
        binding.inputRepeatedTapCount.setText(trigger.repeatedTapCount.toString())
        binding.inputRepeatedTapInterval.setText(trigger.repeatedTapIntervalMs.toString())
        bindTargetSpinner(trigger)
        bindMacroSpinner(trigger)
    }

    private fun bindTargetSpinner(trigger: TriggerConfig) {
        val targets = repository.activeProfile()?.targets?.sortedBy { it.number } ?: emptyList()
        targetOptions = listOf<TargetConfig?>(null) + targets
        val labels = targetOptions.map { target ->
            if (target == null) {
                getString(R.string.option_no_target)
            } else {
                getString(
                    R.string.option_target_entry,
                    target.number,
                    target.name,
                    target.absoluteX.toInt(),
                    target.absoluteY.toInt()
                )
            }
        }
        binding.spinnerTarget.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            labels
        )
        val index = targetOptions.indexOfFirst { it?.id == trigger.targetId }
        binding.spinnerTarget.setSelection(if (index >= 0) index else 0)
    }

    private fun bindMacroSpinner(trigger: TriggerConfig) {
        val macros = repository.activeProfile()?.macros ?: emptyList()
        macroOptions = listOf<String?>(null) + macros.map { it.id }
        val labels = listOf(getString(R.string.option_no_macro)) + macros.map { it.name }
        binding.spinnerMacro.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            labels
        )
        val index = macroOptions.indexOfFirst { it == trigger.macroId }
        binding.spinnerMacro.setSelection(if (index >= 0) index else 0)
    }

    private fun createTarget() {
        val target = repository.addNewTarget(triggerId) ?: return
        Toast.makeText(
            this,
            getString(R.string.toast_target_added, target.number),
            Toast.LENGTH_LONG
        ).show()
        repository.activeProfile()?.trigger(triggerId)?.let { bindTargetSpinner(it) }
    }

    private fun save() {
        val current = repository.activeProfile()?.trigger(triggerId) ?: return
        val number = binding.inputNumber.text.toString().toIntOrNull()
        val width = binding.inputWidth.text.toString().toIntOrNull()
        val height = binding.inputHeight.text.toString().toIntOrNull()
        val macroRepeat = binding.inputMacroRepeat.text.toString().toIntOrNull()
        val tapDuration = binding.inputTapDuration.text.toString().toLongOrNull()
        val doubleTapInterval = binding.inputDoubleTapInterval.text.toString().toLongOrNull()
        val longPressDuration = binding.inputLongPressDuration.text.toString().toLongOrNull()
        val repeatedTapCount = binding.inputRepeatedTapCount.text.toString().toIntOrNull()
        val repeatedTapInterval = binding.inputRepeatedTapInterval.text.toString().toLongOrNull()

        if (number == null || width == null || height == null || macroRepeat == null ||
            tapDuration == null || doubleTapInterval == null || longPressDuration == null ||
            repeatedTapCount == null || repeatedTapInterval == null
        ) {
            toast(getString(R.string.toast_invalid_number))
            return
        }
        if (tapDuration < MacroConstants.MINIMUM_TAP_DURATION_MS) {
            toast(
                getString(
                    R.string.toast_duration_too_small,
                    MacroConstants.MINIMUM_TAP_DURATION_MS
                )
            )
            return
        }
        if (doubleTapInterval < MacroConstants.MINIMUM_MACRO_INTERVAL_MS ||
            repeatedTapInterval < MacroConstants.MINIMUM_MACRO_INTERVAL_MS
        ) {
            toast(
                getString(
                    R.string.toast_interval_too_small,
                    MacroConstants.MINIMUM_MACRO_INTERVAL_MS
                )
            )
            return
        }

        val updated = current.copy(
            name = binding.inputName.text.toString().ifBlank { current.name },
            label = binding.inputLabel.text.toString().ifBlank { number.toString() },
            triggerNumber = number.coerceAtLeast(1),
            widthDp = width.coerceIn(24, 200),
            heightDp = height.coerceIn(24, 200),
            opacity = binding.seekOpacity.progress / 100f,
            shape = TriggerShape.entries[binding.spinnerShape.selectedItemPosition],
            backgroundColor = Palette.colorAt(binding.spinnerBackground.selectedItemPosition),
            textColor = Palette.colorAt(binding.spinnerTextColour.selectedItemPosition),
            locked = binding.switchLocked.isChecked,
            visible = binding.switchVisible.isChecked,
            vibrateOnPress = binding.switchVibrate.isChecked,
            visualPressFeedback = binding.switchPressFeedback.isChecked,
            targetId = targetOptions.getOrNull(binding.spinnerTarget.selectedItemPosition)?.id,
            macroId = macroOptions.getOrNull(binding.spinnerMacro.selectedItemPosition),
            behaviour = TriggerBehaviour.entries[binding.spinnerBehaviour.selectedItemPosition],
            triggerMode = MacroTriggerMode.entries[binding.spinnerTriggerMode.selectedItemPosition],
            macroRepeatCount = macroRepeat.coerceIn(1, MacroConstants.MAXIMUM_REPEAT_COUNT),
            tapDurationMs = tapDuration,
            doubleTapIntervalMs = doubleTapInterval,
            longPressDurationMs = longPressDuration.coerceAtLeast(
                MacroConstants.MINIMUM_TAP_DURATION_MS
            ),
            repeatedTapCount = repeatedTapCount.coerceIn(1, MacroConstants.MAXIMUM_TAP_COUNT),
            repeatedTapIntervalMs = repeatedTapInterval
        )
        repository.upsertTrigger(updated)
        toast(getString(R.string.toast_saved))
        finish()
    }

    private fun delete() {
        repository.deleteTrigger(triggerId)
        toast(getString(R.string.toast_deleted))
        finish()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_TRIGGER_ID = "trigger_id"

        fun intent(context: Context, triggerId: String): Intent =
            Intent(context, TriggerEditorActivity::class.java)
                .putExtra(EXTRA_TRIGGER_ID, triggerId)
    }
}
