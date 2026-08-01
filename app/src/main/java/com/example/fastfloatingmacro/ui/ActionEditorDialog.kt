package com.example.fastfloatingmacro.ui

import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.DialogActionEditorBinding
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.AndroidGlobalAction
import com.example.fastfloatingmacro.model.CoordinateMode
import com.example.fastfloatingmacro.model.FailureBehaviour
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.model.RepeatBlockMode
import com.example.fastfloatingmacro.model.TargetConfig

/**
 * One dialog that edits every action type. Fields that do not belong to the selected type are
 * hidden instead of being duplicated across ten separate screens.
 */
class ActionEditorDialog(
    private val activity: AppCompatActivity,
    private val profile: ProfileConfig?,
    private val existing: MacroAction?,
    private val onSave: (MacroAction) -> Unit,
    private val onTest: (MacroAction) -> Unit,
    private val onUnwrap: ((MacroAction.RepeatBlockAction) -> Unit)? = null
) {

    private val binding = DialogActionEditorBinding.inflate(activity.layoutInflater)
    private val targets: List<TargetConfig> = profile?.targets?.sortedBy { it.number } ?: emptyList()
    private val macros = profile?.macros ?: emptyList()
    private val multiTargetBoxes = ArrayList<CheckBox>()

    fun show() {
        bindTargetSpinners()
        bindMacroSpinner()
        bindPresets()
        bindMultiTargets()

        binding.spinnerType.setSelection(existing?.let { ActionFormatter.typeIndex(it) } ?: 0)
        binding.spinnerType.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyTypeVisibility(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        populate()
        applyTypeVisibility(binding.spinnerType.selectedItemPosition)

        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (existing == null) R.string.action_add_action else R.string.action_edit_action)
            .setView(binding.root)
            .setPositiveButton(R.string.action_save, null)
            .setNegativeButton(R.string.action_cancel, null)
            .create()

        binding.buttonTestAction.setOnClickListener {
            build()?.let { action -> onTest(action) }
        }
        binding.buttonUnwrapBlock.setOnClickListener {
            val block = existing as? MacroAction.RepeatBlockAction ?: return@setOnClickListener
            onUnwrap?.invoke(block)
            dialog.dismiss()
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val action = build()
                if (action != null) {
                    onSave(action)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    // ------------------------------------------------------------------ binding

    private fun bindTargetSpinners() {
        val labels = listOf(activity.getString(R.string.option_manual_coordinate)) +
            targets.map { target ->
                activity.getString(
                    R.string.option_target_entry,
                    target.number,
                    target.name,
                    target.absoluteX.toInt(),
                    target.absoluteY.toInt()
                )
            }
        val adapter = ArrayAdapter(
            activity,
            android.R.layout.simple_spinner_dropdown_item,
            labels
        )
        binding.spinnerTarget.adapter = adapter
        binding.spinnerEndTarget.adapter = ArrayAdapter(
            activity,
            android.R.layout.simple_spinner_dropdown_item,
            labels
        )
    }

    private fun bindMacroSpinner() {
        binding.spinnerCalledMacro.adapter = ArrayAdapter(
            activity,
            android.R.layout.simple_spinner_dropdown_item,
            if (macros.isEmpty()) {
                listOf(activity.getString(R.string.option_no_macro))
            } else {
                macros.map { it.name }
            }
        )
    }

    private fun bindPresets() {
        MacroConstants.INTERVAL_PRESETS_MS.forEachIndexed { index, preset ->
            val button = Button(activity).apply {
                text = activity.getString(R.string.preset_ms, preset)
                minWidth = 0
                minimumWidth = 0
                textSize = 12f
                setOnClickListener { binding.inputInterval.setText(preset.toString()) }
            }
            val container = if (index < 5) binding.containerPresets else binding.containerPresetsSecondRow
            container.addView(button)
        }
    }

    private fun bindMultiTargets() {
        binding.containerMultiTargets.removeAllViews()
        multiTargetBoxes.clear()
        val selected = (existing as? MacroAction.MultiPointTapAction)
            ?.targets
            ?.mapNotNull { it.targetId }
            ?.toSet()
            .orEmpty()
        targets.forEach { target ->
            val box = CheckBox(activity).apply {
                text = activity.getString(
                    R.string.option_target_entry,
                    target.number,
                    target.name,
                    target.absoluteX.toInt(),
                    target.absoluteY.toInt()
                )
                tag = target.id
                isChecked = selected.contains(target.id)
            }
            multiTargetBoxes.add(box)
            binding.containerMultiTargets.addView(box)
        }
    }

    private fun populate() {
        val action = existing ?: MacroAction.TapAction()
        binding.inputLabel.setText(action.label)
        binding.switchEnabled.isChecked = action.enabled
        binding.inputDelayBefore.setText(action.delayBeforeMs.toString())
        binding.inputDelayAfter.setText(action.delayAfterMs.toString())
        binding.spinnerFailure.setSelection(action.onFailure.ordinal)

        // Sensible defaults for the fields that the selected type does not carry.
        binding.inputDuration.setText(MacroConstants.DEFAULT_TAP_DURATION_MS.toString())
        binding.inputSecondDuration.setText(MacroConstants.DEFAULT_TAP_DURATION_MS.toString())
        binding.inputInterval.setText(MacroConstants.DEFAULT_MACRO_INTERVAL_MS.toString())
        binding.inputCount.setText(MacroConstants.DEFAULT_REPEATED_TAP_COUNT.toString())
        binding.inputStartDelay.setText("0")
        binding.inputMaxTime.setText(MacroConstants.DEFAULT_MAXIMUM_RUNTIME_MS.toString())
        binding.inputRetryCount.setText(MacroConstants.DEFAULT_RETRY_COUNT.toString())
        binding.inputRetryInterval.setText(MacroConstants.DEFAULT_RETRY_INTERVAL_MS.toString())
        binding.switchStopOnFailure.isChecked = true
        binding.inputHours.setText("0")
        binding.inputMinutes.setText("0")
        binding.inputSeconds.setText("0")
        binding.inputMilliseconds.setText(MacroConstants.DEFAULT_WAIT_MS.toString())
        binding.inputDelayBeforeLoop.setText(MacroConstants.DEFAULT_LOOP_INTERVAL_MS.toString())
        binding.inputDelayAfterLoop.setText(MacroConstants.DEFAULT_LOOP_INTERVAL_MS.toString())
        binding.switchStopImmediately.isChecked = true
        binding.inputX.setText("0")
        binding.inputY.setText("0")
        binding.inputEndX.setText("0")
        binding.inputEndY.setText("0")

        when (action) {
            is MacroAction.TapAction -> {
                applyTarget(action.target, binding.spinnerTarget, binding.inputX, binding.inputY)
                binding.inputDuration.setText(action.tapDurationMs.toString())
                binding.inputRetryCount.setText(action.retryCount.toString())
                binding.inputRetryInterval.setText(action.retryIntervalMs.toString())
            }

            is MacroAction.DoubleTapAction -> {
                applyTarget(action.target, binding.spinnerTarget, binding.inputX, binding.inputY)
                binding.inputDuration.setText(action.firstTapDurationMs.toString())
                binding.inputSecondDuration.setText(action.secondTapDurationMs.toString())
                binding.inputInterval.setText(action.intervalMs.toString())
            }

            is MacroAction.RepeatedTapAction -> {
                applyTarget(action.target, binding.spinnerTarget, binding.inputX, binding.inputY)
                binding.inputDuration.setText(action.tapDurationMs.toString())
                binding.inputInterval.setText(action.intervalMs.toString())
                binding.inputCount.setText(action.tapCount.toString())
                binding.inputStartDelay.setText(action.startDelayMs.toString())
                binding.inputMaxTime.setText(action.maximumExecutionTimeMs.toString())
                binding.switchStopOnFailure.isChecked = action.stopOnFailure
            }

            is MacroAction.LongPressAction -> {
                applyTarget(action.target, binding.spinnerTarget, binding.inputX, binding.inputY)
                binding.inputDuration.setText(action.holdDurationMs.toString())
            }

            is MacroAction.SwipeAction -> {
                applyTarget(action.startTarget, binding.spinnerTarget, binding.inputX, binding.inputY)
                applyTarget(action.endTarget, binding.spinnerEndTarget, binding.inputEndX, binding.inputEndY)
                binding.inputDuration.setText(action.swipeDurationMs.toString())
            }

            is MacroAction.WaitAction -> {
                binding.inputHours.setText(action.hours.toString())
                binding.inputMinutes.setText(action.minutes.toString())
                binding.inputSeconds.setText(action.seconds.toString())
                binding.inputMilliseconds.setText(action.milliseconds.toString())
            }

            is MacroAction.MultiPointTapAction -> {
                binding.inputStartDelay.setText(action.commonStartDelayMs.toString())
                binding.inputDuration.setText(action.tapDurationMs.toString())
            }

            is MacroAction.RepeatBlockAction -> {
                binding.spinnerRepeatMode.setSelection(action.mode.ordinal)
                binding.inputCount.setText(action.loopCount.toString())
                binding.inputMaxTime.setText(action.maximumRuntimeMs.toString())
                binding.inputDelayBeforeLoop.setText(action.delayBeforeLoopMs.toString())
                binding.inputDelayAfterLoop.setText(action.delayAfterLoopMs.toString())
                binding.switchStopImmediately.isChecked = action.stopImmediately
            }

            is MacroAction.RunMacroAction -> {
                val index = macros.indexOfFirst { it.id == action.macroId }
                if (index >= 0) binding.spinnerCalledMacro.setSelection(index)
                binding.inputCount.setText(action.repeatCount.toString())
            }

            is MacroAction.GlobalActionAction ->
                binding.spinnerGlobalAction.setSelection(action.globalAction.ordinal)
        }
    }

    private fun applyTarget(
        target: ActionTarget,
        spinner: android.widget.Spinner,
        xField: EditText,
        yField: EditText
    ) {
        val index = targets.indexOfFirst { it.id == target.targetId }
        spinner.setSelection(if (index >= 0) index + 1 else 0)
        binding.spinnerCoordinateMode.setSelection(target.coordinateMode.ordinal)
        xField.setText(target.x.toString())
        yField.setText(target.y.toString())
    }

    private fun applyTypeVisibility(type: Int) {
        binding.groupTarget.visibility = visibleIf(type in listOf(0, 1, 2, 3, 4))
        binding.groupSwipeEnd.visibility = visibleIf(type == 4)
        binding.groupMultiPoint.visibility = visibleIf(type == 6)
        binding.groupDuration.visibility = visibleIf(type in listOf(0, 1, 2, 3, 4, 6))
        binding.groupSecondDuration.visibility = visibleIf(type == 1)
        binding.groupInterval.visibility = visibleIf(type in listOf(1, 2))
        binding.groupCount.visibility = visibleIf(type in listOf(2, 7, 8))
        binding.groupStartDelay.visibility = visibleIf(type in listOf(2, 6))
        binding.groupMaxTime.visibility = visibleIf(type in listOf(2, 7))
        binding.groupRetry.visibility = visibleIf(type == 0)
        binding.switchStopOnFailure.visibility = visibleIf(type == 2)
        binding.groupWait.visibility = visibleIf(type == 5)
        binding.groupRepeatBlock.visibility = visibleIf(type == 7)
        binding.groupRunMacro.visibility = visibleIf(type == 8)
        binding.groupGlobalAction.visibility = visibleIf(type == 9)
        binding.buttonUnwrapBlock.visibility =
            visibleIf(type == 7 && existing is MacroAction.RepeatBlockAction)

        binding.labelDuration.setText(
            when (type) {
                3 -> R.string.field_hold_duration
                4 -> R.string.field_swipe_duration
                1 -> R.string.field_first_tap_duration
                else -> R.string.field_gesture_duration
            }
        )
        binding.labelInterval.setText(
            if (type == 1) R.string.field_double_tap_interval else R.string.field_interval
        )
        binding.labelCount.setText(
            when (type) {
                7 -> R.string.field_loop_count
                8 -> R.string.field_macro_repeat_count
                else -> R.string.field_tap_count
            }
        )
        binding.labelMaxTime.setText(
            if (type == 7) R.string.field_max_runtime else R.string.field_max_execution_time
        )
    }

    private fun visibleIf(condition: Boolean): Int = if (condition) View.VISIBLE else View.GONE

    // ------------------------------------------------------------------- saving

    private fun build(): MacroAction? {
        val type = binding.spinnerType.selectedItemPosition
        val id = existing?.id ?: java.util.UUID.randomUUID().toString()
        val label = binding.inputLabel.text.toString()
        val enabled = binding.switchEnabled.isChecked
        val delayBefore = binding.inputDelayBefore.longOrNull() ?: return invalidNumber()
        val delayAfter = binding.inputDelayAfter.longOrNull() ?: return invalidNumber()
        if (delayBefore < 0L || delayAfter < 0L) return reject(R.string.toast_negative_delay)
        val failure = FailureBehaviour.entries[binding.spinnerFailure.selectedItemPosition]

        val duration = binding.inputDuration.longOrNull() ?: MacroConstants.DEFAULT_TAP_DURATION_MS
        val secondDuration = binding.inputSecondDuration.longOrNull()
            ?: MacroConstants.DEFAULT_TAP_DURATION_MS
        val interval = binding.inputInterval.longOrNull() ?: MacroConstants.DEFAULT_MACRO_INTERVAL_MS
        val count = binding.inputCount.intOrNull() ?: 1
        val startDelay = binding.inputStartDelay.longOrNull() ?: 0L
        val maxTime = binding.inputMaxTime.longOrNull() ?: MacroConstants.DEFAULT_MAXIMUM_RUNTIME_MS

        val needsInterval = type == 1 || type == 2
        if (needsInterval && interval < MacroConstants.MINIMUM_MACRO_INTERVAL_MS) {
            Toast.makeText(
                activity,
                activity.getString(
                    R.string.toast_interval_too_small,
                    MacroConstants.MINIMUM_MACRO_INTERVAL_MS
                ),
                Toast.LENGTH_LONG
            ).show()
            return null
        }
        val needsDuration = type in listOf(0, 1, 2, 3, 4, 6)
        if (needsDuration && duration < MacroConstants.MINIMUM_TAP_DURATION_MS) {
            return reject(R.string.toast_duration_too_small)
        }

        val target = readTarget(binding.spinnerTarget, binding.inputX, binding.inputY)
        val endTarget = readTarget(binding.spinnerEndTarget, binding.inputEndX, binding.inputEndY)

        return when (type) {
            0 -> MacroAction.TapAction(
                id = id,
                enabled = enabled,
                label = label,
                delayBeforeMs = delayBefore,
                delayAfterMs = delayAfter,
                onFailure = failure,
                target = target,
                tapDurationMs = duration,
                retryCount = binding.inputRetryCount.intOrNull() ?: 0,
                retryIntervalMs = binding.inputRetryInterval.longOrNull()
                    ?: MacroConstants.DEFAULT_RETRY_INTERVAL_MS
            )

            1 -> MacroAction.DoubleTapAction(
                id = id,
                enabled = enabled,
                label = label,
                delayBeforeMs = delayBefore,
                delayAfterMs = delayAfter,
                onFailure = failure,
                target = target,
                firstTapDurationMs = duration,
                intervalMs = interval,
                secondTapDurationMs = secondDuration
            )

            2 -> MacroAction.RepeatedTapAction(
                id = id,
                enabled = enabled,
                label = label,
                delayBeforeMs = delayBefore,
                delayAfterMs = delayAfter,
                onFailure = failure,
                target = target,
                tapCount = count.coerceIn(1, MacroConstants.MAXIMUM_TAP_COUNT),
                startDelayMs = startDelay,
                tapDurationMs = duration,
                intervalMs = interval,
                stopOnFailure = binding.switchStopOnFailure.isChecked,
                maximumExecutionTimeMs = maxTime
            )

            3 -> MacroAction.LongPressAction(
                id = id,
                enabled = enabled,
                label = label,
                delayBeforeMs = delayBefore,
                delayAfterMs = delayAfter,
                onFailure = failure,
                target = target,
                holdDurationMs = duration
            )

            4 -> MacroAction.SwipeAction(
                id = id,
                enabled = enabled,
                label = label,
                delayBeforeMs = delayBefore,
                delayAfterMs = delayAfter,
                onFailure = failure,
                startTarget = target,
                endTarget = endTarget,
                swipeDurationMs = duration
            )

            5 -> {
                val hours = binding.inputHours.intOrNull() ?: 0
                val minutes = binding.inputMinutes.intOrNull() ?: 0
                val seconds = binding.inputSeconds.intOrNull() ?: 0
                val millis = binding.inputMilliseconds.intOrNull() ?: 0
                val waitAction = MacroAction.WaitAction(
                    id = id,
                    enabled = enabled,
                    label = label,
                    delayBeforeMs = delayBefore,
                    delayAfterMs = delayAfter,
                    onFailure = failure,
                    hours = hours,
                    minutes = minutes,
                    seconds = seconds,
                    milliseconds = millis
                )
                if (waitAction.totalWaitMs < MacroConstants.MINIMUM_WAIT_MS) {
                    Toast.makeText(
                        activity,
                        activity.getString(
                            R.string.toast_interval_too_small,
                            MacroConstants.MINIMUM_WAIT_MS
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                    return null
                }
                waitAction
            }

            6 -> {
                val selectedTargets = multiTargetBoxes
                    .filter { it.isChecked }
                    .map { ActionTarget(targetId = it.tag as String) }
                if (selectedTargets.isEmpty()) return reject(R.string.toast_select_targets)
                MacroAction.MultiPointTapAction(
                    id = id,
                    enabled = enabled,
                    label = label,
                    delayBeforeMs = delayBefore,
                    delayAfterMs = delayAfter,
                    onFailure = failure,
                    targets = selectedTargets,
                    commonStartDelayMs = startDelay,
                    tapDurationMs = duration
                )
            }

            7 -> MacroAction.RepeatBlockAction(
                id = id,
                enabled = enabled,
                label = label.ifBlank { activity.getString(R.string.default_repeat_block_label) },
                delayBeforeMs = delayBefore,
                delayAfterMs = delayAfter,
                onFailure = failure,
                actions = (existing as? MacroAction.RepeatBlockAction)?.actions ?: emptyList(),
                mode = RepeatBlockMode.entries[binding.spinnerRepeatMode.selectedItemPosition],
                loopCount = count.coerceAtLeast(1),
                loopDurationMs = maxTime,
                delayBeforeLoopMs = binding.inputDelayBeforeLoop.longOrNull()
                    ?: MacroConstants.DEFAULT_LOOP_INTERVAL_MS,
                delayAfterLoopMs = binding.inputDelayAfterLoop.longOrNull()
                    ?: MacroConstants.DEFAULT_LOOP_INTERVAL_MS,
                maximumRuntimeMs = maxTime,
                stopImmediately = binding.switchStopImmediately.isChecked
            )

            8 -> {
                if (macros.isEmpty()) return reject(R.string.toast_no_macro_to_call)
                val called = macros[binding.spinnerCalledMacro.selectedItemPosition]
                MacroAction.RunMacroAction(
                    id = id,
                    enabled = enabled,
                    label = label,
                    delayBeforeMs = delayBefore,
                    delayAfterMs = delayAfter,
                    onFailure = failure,
                    macroId = called.id,
                    repeatCount = count.coerceAtLeast(1)
                )
            }

            else -> MacroAction.GlobalActionAction(
                id = id,
                enabled = enabled,
                label = label,
                delayBeforeMs = delayBefore,
                delayAfterMs = delayAfter,
                onFailure = failure,
                globalAction = AndroidGlobalAction.entries[
                    binding.spinnerGlobalAction.selectedItemPosition
                ]
            )
        }
    }

    private fun readTarget(
        spinner: android.widget.Spinner,
        xField: EditText,
        yField: EditText
    ): ActionTarget {
        val position = spinner.selectedItemPosition
        if (position > 0) {
            val target = targets.getOrNull(position - 1)
            if (target != null) return ActionTarget(targetId = target.id)
        }
        return ActionTarget(
            targetId = null,
            x = xField.text.toString().toFloatOrNull() ?: 0f,
            y = yField.text.toString().toFloatOrNull() ?: 0f,
            coordinateMode = CoordinateMode.entries[
                binding.spinnerCoordinateMode.selectedItemPosition
            ]
        )
    }

    private fun invalidNumber(): MacroAction? = reject(R.string.toast_invalid_number)

    private fun reject(messageId: Int): MacroAction? {
        Toast.makeText(activity, messageId, Toast.LENGTH_LONG).show()
        return null
    }

    private fun EditText.longOrNull(): Long? = text.toString().trim().toLongOrNull()

    private fun EditText.intOrNull(): Int? = text.toString().trim().toIntOrNull()
}
