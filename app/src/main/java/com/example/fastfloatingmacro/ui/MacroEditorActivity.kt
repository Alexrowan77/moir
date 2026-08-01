package com.example.fastfloatingmacro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ActivityMacroEditorBinding
import com.example.fastfloatingmacro.databinding.DialogMacroSettingsBinding
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.macro.MacroValidator
import com.example.fastfloatingmacro.macro.StopReason
import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.LateActionBehaviour
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.MacroTimingMode
import com.example.fastfloatingmacro.model.MacroTriggerMode
import com.example.fastfloatingmacro.model.RepeatBlockMode
import com.example.fastfloatingmacro.overlay.FloatingOverlayService
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.utility.TimeUtils
import java.util.UUID

class MacroEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMacroEditorBinding
    private val repository by lazy { ConfigRepository.get(this) }

    private lateinit var working: MacroConfig
    private val undoStack = ArrayDeque<MacroConfig>()
    private val selection = LinkedHashSet<String>()
    private var clipboard: List<MacroAction> = emptyList()
    private var validation: MacroValidator.Result? = null

    private lateinit var adapter: MacroActionListAdapter
    private lateinit var touchHelper: ItemTouchHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMacroEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.title_macro_editor)

        val macroId = intent.getStringExtra(EXTRA_MACRO_ID).orEmpty()
        val existing = repository.activeProfile()?.macro(macroId)
        if (existing == null) {
            finish()
            return
        }
        working = existing

        adapter = MacroActionListAdapter(
            onEdit = { action -> editAction(action) },
            onToggleEnabled = { action, enabled -> setEnabled(listOf(action.id), enabled) },
            onSelectionChanged = { id, selected ->
                if (selected) selection.add(id) else selection.remove(id)
            },
            onStartDrag = { holder -> touchHelper.startDrag(holder) }
        )
        binding.recyclerActions.layoutManager = LinearLayoutManager(this)
        binding.recyclerActions.adapter = adapter
        touchHelper = ItemTouchHelper(dragCallback())
        touchHelper.attachToRecyclerView(binding.recyclerActions)

        binding.inputMacroName.setText(working.name)
        binding.buttonAddAction.setOnClickListener { addAction() }
        binding.buttonMacroSettings.setOnClickListener { showSettings() }
        binding.buttonValidate.setOnClickListener { showValidation() }
        binding.buttonSave.setOnClickListener { save() }
        binding.buttonUndo.setOnClickListener { undo() }
        binding.buttonTestMacro.setOnClickListener { testMacro(0) }
        binding.buttonRunFromSelected.setOnClickListener { runFromSelected() }
        binding.buttonStop.setOnClickListener {
            FloatingOverlayService.engineReference?.stopAll(StopReason.USER_STOP)
        }
        binding.buttonRecordOrder.setOnClickListener { showRecordDialog() }
        binding.buttonMoveUp.setOnClickListener { moveSelected(-1) }
        binding.buttonMoveDown.setOnClickListener { moveSelected(1) }
        binding.buttonDuplicate.setOnClickListener { duplicateSelected() }
        binding.buttonDeleteSelected.setOnClickListener { deleteSelected() }
        binding.buttonEnableSelected.setOnClickListener { setEnabled(selection.toList(), true) }
        binding.buttonDisableSelected.setOnClickListener { setEnabled(selection.toList(), false) }
        binding.buttonCopy.setOnClickListener { copySelected() }
        binding.buttonPaste.setOnClickListener { paste() }
        binding.buttonRepeatBlock.setOnClickListener { wrapSelectionInRepeatBlock() }

        refresh()
    }

    // ------------------------------------------------------------------ editing

    private fun pushUndo() {
        undoStack.addLast(working)
        if (undoStack.size > UNDO_LIMIT) undoStack.removeFirst()
    }

    private fun undo() {
        val previous = undoStack.removeLastOrNull()
        if (previous == null) {
            toast(getString(R.string.toast_nothing_to_undo))
            return
        }
        working = previous
        binding.inputMacroName.setText(working.name)
        refresh()
    }

    private fun mutate(block: (List<MacroAction>) -> List<MacroAction>) {
        pushUndo()
        working = working.copy(actions = block(working.actions))
        refresh()
    }

    private fun addAction() {
        ActionEditorDialog(
            activity = this,
            profile = repository.activeProfile(),
            existing = null,
            onSave = { action -> mutate { it + action } },
            onTest = { action -> testSingleAction(action) }
        ).show()
    }

    private fun editAction(action: MacroAction) {
        ActionEditorDialog(
            activity = this,
            profile = repository.activeProfile(),
            existing = action,
            onSave = { updated ->
                mutate { list -> list.map { if (it.id == updated.id) updated else it } }
            },
            onTest = { candidate -> testSingleAction(candidate) },
            onUnwrap = { block -> unwrapRepeatBlock(block) }
        ).show()
    }

    private fun setEnabled(ids: List<String>, enabled: Boolean) {
        if (ids.isEmpty()) {
            toast(getString(R.string.toast_select_actions))
            return
        }
        mutate { list ->
            list.map { action ->
                if (!ids.contains(action.id)) return@map action
                when (action) {
                    is MacroAction.TapAction -> action.copy(enabled = enabled)
                    is MacroAction.DoubleTapAction -> action.copy(enabled = enabled)
                    is MacroAction.RepeatedTapAction -> action.copy(enabled = enabled)
                    is MacroAction.LongPressAction -> action.copy(enabled = enabled)
                    is MacroAction.SwipeAction -> action.copy(enabled = enabled)
                    is MacroAction.WaitAction -> action.copy(enabled = enabled)
                    is MacroAction.MultiPointTapAction -> action.copy(enabled = enabled)
                    is MacroAction.RepeatBlockAction -> action.copy(enabled = enabled)
                    is MacroAction.RunMacroAction -> action.copy(enabled = enabled)
                    is MacroAction.GlobalActionAction -> action.copy(enabled = enabled)
                }
            }
        }
    }

    private fun deleteSelected() {
        if (selection.isEmpty()) {
            toast(getString(R.string.toast_select_actions))
            return
        }
        val ids = selection.toSet()
        selection.clear()
        mutate { list -> list.filterNot { ids.contains(it.id) } }
    }

    private fun duplicateSelected() {
        if (selection.isEmpty()) {
            toast(getString(R.string.toast_select_actions))
            return
        }
        val copies = working.actions.filter { selection.contains(it.id) }.map { withNewId(it) }
        mutate { it + copies }
    }

    private fun copySelected() {
        clipboard = working.actions.filter { selection.contains(it.id) }
        toast(getString(R.string.toast_copied, clipboard.size))
    }

    private fun paste() {
        if (clipboard.isEmpty()) {
            toast(getString(R.string.toast_clipboard_empty))
            return
        }
        val copies = clipboard.map { withNewId(it) }
        mutate { it + copies }
    }

    private fun moveSelected(offset: Int) {
        if (selection.size != 1) {
            toast(getString(R.string.toast_select_one_action))
            return
        }
        val id = selection.first()
        val index = working.actions.indexOfFirst { it.id == id }
        val target = index + offset
        if (index < 0 || target < 0 || target >= working.actions.size) return
        mutate { list ->
            val mutable = list.toMutableList()
            val item = mutable.removeAt(index)
            mutable.add(target, item)
            mutable
        }
    }

    private fun wrapSelectionInRepeatBlock() {
        if (selection.isEmpty()) {
            toast(getString(R.string.toast_select_actions))
            return
        }
        val ids = selection.toSet()
        val children = working.actions.filter { ids.contains(it.id) }
        val firstIndex = working.actions.indexOfFirst { ids.contains(it.id) }
        selection.clear()
        val block = MacroAction.RepeatBlockAction(
            label = getString(R.string.default_repeat_block_label),
            actions = children,
            mode = RepeatBlockMode.FIXED_LOOPS,
            loopCount = 2
        )
        mutate { list ->
            val remaining = list.filterNot { ids.contains(it.id) }.toMutableList()
            val insertAt = firstIndex.coerceIn(0, remaining.size)
            remaining.add(insertAt, block)
            remaining
        }
    }

    private fun unwrapRepeatBlock(block: MacroAction.RepeatBlockAction) {
        mutate { list ->
            val result = ArrayList<MacroAction>(list.size + block.actions.size)
            list.forEach { action ->
                if (action.id == block.id) result.addAll(block.actions) else result.add(action)
            }
            result
        }
    }

    private fun withNewId(action: MacroAction): MacroAction {
        val newId = UUID.randomUUID().toString()
        return when (action) {
            is MacroAction.TapAction -> action.copy(id = newId)
            is MacroAction.DoubleTapAction -> action.copy(id = newId)
            is MacroAction.RepeatedTapAction -> action.copy(id = newId)
            is MacroAction.LongPressAction -> action.copy(id = newId)
            is MacroAction.SwipeAction -> action.copy(id = newId)
            is MacroAction.WaitAction -> action.copy(id = newId)
            is MacroAction.MultiPointTapAction -> action.copy(id = newId)
            is MacroAction.RepeatBlockAction -> action.copy(id = newId)
            is MacroAction.RunMacroAction -> action.copy(id = newId)
            is MacroAction.GlobalActionAction -> action.copy(id = newId)
        }
    }

    private fun dragCallback() = object : ItemTouchHelper.SimpleCallback(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN,
        0
    ) {
        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder
        ): Boolean {
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
            mutate { list ->
                val mutable = list.toMutableList()
                val item = mutable.removeAt(from)
                mutable.add(to, item)
                mutable
            }
            return true
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun isLongPressDragEnabled(): Boolean = false
    }

    // ----------------------------------------------------------------- settings

    private fun showSettings() {
        val settingsBinding = DialogMacroSettingsBinding.inflate(layoutInflater)
        settingsBinding.inputInitialDelay.setText(working.initialDelayMs.toString())
        settingsBinding.inputDefaultInterval.setText(working.defaultIntervalMs.toString())
        settingsBinding.inputDefaultTapDuration.setText(working.defaultTapDurationMs.toString())
        settingsBinding.inputLoopDelay.setText(working.delayAfterEachLoopMs.toString())
        settingsBinding.inputRepeatCount.setText(working.repeatCount.toString())
        settingsBinding.switchRepeatForever.isChecked = working.repeatForever
        settingsBinding.inputMaxRuntime.setText(working.maximumRuntimeMs.toString())
        settingsBinding.inputMaxLoopCount.setText(working.maximumLoopCount.toString())
        settingsBinding.inputRetryCount.setText(working.retryCount.toString())
        settingsBinding.inputRetryInterval.setText(working.retryIntervalMs.toString())
        settingsBinding.switchStopOnFailure.isChecked = working.stopOnFailure
        settingsBinding.switchEnabled.isChecked = working.enabled
        settingsBinding.switchHighPrecision.isChecked = working.highPrecisionTiming
        settingsBinding.spinnerTimingMode.setSelection(working.timingMode.ordinal)
        settingsBinding.spinnerLateBehaviour.setSelection(working.lateActionBehaviour.ordinal)
        settingsBinding.spinnerTriggerMode.setSelection(working.triggerMode.ordinal)

        MacroConstants.INTERVAL_PRESETS_MS.forEachIndexed { index, preset ->
            val button = Button(this).apply {
                text = getString(R.string.preset_ms, preset)
                textSize = 12f
                minWidth = 0
                minimumWidth = 0
                setOnClickListener {
                    settingsBinding.inputDefaultInterval.setText(preset.toString())
                }
            }
            val container: LinearLayout = if (index < 5) {
                settingsBinding.containerIntervalPresets
            } else {
                settingsBinding.containerIntervalPresetsSecondRow
            }
            container.addView(button)
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.action_macro_settings)
            .setView(settingsBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save) { _, _ ->
                val interval = settingsBinding.inputDefaultInterval.text.toString().toLongOrNull()
                val loopDelay = settingsBinding.inputLoopDelay.text.toString().toLongOrNull()
                if (interval == null || loopDelay == null) {
                    toast(getString(R.string.toast_invalid_number))
                    return@setPositiveButton
                }
                if (interval < MacroConstants.MINIMUM_MACRO_INTERVAL_MS ||
                    loopDelay < MacroConstants.MINIMUM_MACRO_INTERVAL_MS
                ) {
                    toast(
                        getString(
                            R.string.toast_interval_too_small,
                            MacroConstants.MINIMUM_MACRO_INTERVAL_MS
                        )
                    )
                    return@setPositiveButton
                }
                val repeatForever = settingsBinding.switchRepeatForever.isChecked
                val apply = {
                    pushUndo()
                    working = working.copy(
                        initialDelayMs = settingsBinding.inputInitialDelay.text.toString()
                            .toLongOrNull()?.coerceAtLeast(0L) ?: working.initialDelayMs,
                        defaultIntervalMs = interval,
                        defaultTapDurationMs = settingsBinding.inputDefaultTapDuration.text
                            .toString().toLongOrNull()
                            ?.coerceAtLeast(MacroConstants.MINIMUM_TAP_DURATION_MS)
                            ?: working.defaultTapDurationMs,
                        delayAfterEachLoopMs = loopDelay,
                        repeatCount = settingsBinding.inputRepeatCount.text.toString()
                            .toIntOrNull()?.coerceIn(1, MacroConstants.MAXIMUM_REPEAT_COUNT)
                            ?: working.repeatCount,
                        repeatForever = repeatForever,
                        maximumRuntimeMs = settingsBinding.inputMaxRuntime.text.toString()
                            .toLongOrNull()
                            ?.coerceIn(1L, MacroConstants.MAXIMUM_ALLOWED_RUNTIME_MS)
                            ?: working.maximumRuntimeMs,
                        maximumLoopCount = settingsBinding.inputMaxLoopCount.text.toString()
                            .toIntOrNull()?.coerceAtLeast(1) ?: working.maximumLoopCount,
                        retryCount = settingsBinding.inputRetryCount.text.toString()
                            .toIntOrNull()?.coerceIn(0, MacroConstants.MAXIMUM_RETRY_COUNT)
                            ?: working.retryCount,
                        retryIntervalMs = settingsBinding.inputRetryInterval.text.toString()
                            .toLongOrNull()
                            ?.coerceAtLeast(MacroConstants.MINIMUM_MACRO_INTERVAL_MS)
                            ?: working.retryIntervalMs,
                        stopOnFailure = settingsBinding.switchStopOnFailure.isChecked,
                        enabled = settingsBinding.switchEnabled.isChecked,
                        highPrecisionTiming = settingsBinding.switchHighPrecision.isChecked,
                        timingMode = MacroTimingMode.entries[
                            settingsBinding.spinnerTimingMode.selectedItemPosition
                        ],
                        lateActionBehaviour = LateActionBehaviour.entries[
                            settingsBinding.spinnerLateBehaviour.selectedItemPosition
                        ],
                        triggerMode = MacroTriggerMode.entries[
                            settingsBinding.spinnerTriggerMode.selectedItemPosition
                        ]
                    )
                    refresh()
                }
                if (repeatForever && !working.repeatForever) {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.title_confirm_infinite)
                        .setMessage(R.string.message_confirm_infinite)
                        .setNegativeButton(R.string.action_cancel, null)
                        .setPositiveButton(R.string.action_enable) { _, _ -> apply() }
                        .show()
                } else {
                    apply()
                }
            }
            .show()
    }

    // --------------------------------------------------------------- validation

    private fun currentValidation(): MacroValidator.Result {
        val profile = repository.activeProfile()
        return MacroValidator.validateMacro(
            macro = working.copy(name = binding.inputMacroName.text.toString()),
            macrosById = profile?.macros?.associateBy { it.id }.orEmpty() + (working.id to working),
            knownTargetIds = profile?.targets?.map { it.id }?.toSet().orEmpty()
        )
    }

    private fun showValidation() {
        val result = currentValidation()
        validation = result
        refresh()
        AlertDialog.Builder(this)
            .setTitle(R.string.action_validate)
            .setMessage(result.summary())
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun save() {
        val result = currentValidation()
        validation = result
        refresh()
        if (!result.isValid) {
            AlertDialog.Builder(this)
                .setTitle(R.string.title_cannot_save)
                .setMessage(result.summary())
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        working = working.copy(
            name = binding.inputMacroName.text.toString().ifBlank { working.name },
            updatedAt = TimeUtils.nowWallClockMillis()
        )
        repository.upsertMacro(working)
        toast(getString(R.string.toast_saved))
        finish()
    }

    // -------------------------------------------------------------------- tests

    private fun testMacro(startIndex: Int) {
        val engine = FloatingOverlayService.engineReference
        if (engine == null) {
            toast(getString(R.string.toast_start_service_first))
            return
        }
        val result = currentValidation()
        if (!result.isValid) {
            toast(getString(R.string.toast_fix_errors_first))
            return
        }
        repository.upsertMacro(working)
        engine.startMacro(
            macro = working,
            triggerId = null,
            repeatCount = 1,
            repeatForever = false,
            pressNanos = TimeUtils.nowNanos(),
            startAtIndex = startIndex
        )
    }

    private fun runFromSelected() {
        if (selection.size != 1) {
            toast(getString(R.string.toast_select_one_action))
            return
        }
        val index = working.actions.indexOfFirst { it.id == selection.first() }
        if (index < 0) return
        testMacro(index)
    }

    private fun testSingleAction(action: MacroAction) {
        val engine = FloatingOverlayService.engineReference
        if (engine == null) {
            toast(getString(R.string.toast_start_service_first))
            return
        }
        val temporary = MacroConfig(
            id = "test:" + action.id,
            name = getString(R.string.name_single_action_test),
            actions = listOf(action),
            repeatCount = 1
        )
        engine.startMacro(
            macro = temporary,
            triggerId = null,
            repeatCount = 1,
            repeatForever = false,
            pressNanos = TimeUtils.nowNanos()
        )
    }

    // ------------------------------------------------------- manual recording

    /**
     * Manual recording: the user taps the target markers in the wanted order inside this dialog.
     * The editor stores the order and the elapsed time between taps. No other application's raw
     * touch input is monitored.
     */
    private fun showRecordDialog() {
        val targets = repository.activeProfile()?.targets?.sortedBy { it.number }.orEmpty()
        if (targets.isEmpty()) {
            toast(getString(R.string.toast_no_targets_for_recording))
            return
        }
        val recorded = ArrayList<Pair<String, Long>>()
        var lastNanos = TimeUtils.nowNanos()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        val counter = android.widget.TextView(this).apply {
            text = getString(R.string.recording_count, 0)
        }
        container.addView(counter)
        targets.forEach { target ->
            val button = Button(this).apply {
                text = getString(
                    R.string.option_target_entry,
                    target.number,
                    target.name,
                    target.absoluteX.toInt(),
                    target.absoluteY.toInt()
                )
                setOnClickListener {
                    val now = TimeUtils.nowNanos()
                    val elapsedMs = TimeUtils.nanosToMillis(now - lastNanos).toLong()
                    lastNanos = now
                    recorded.add(target.id to elapsedMs)
                    counter.text = getString(R.string.recording_count, recorded.size)
                }
            }
            container.addView(button)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.action_record_order)
            .setMessage(R.string.message_record_order)
            .setView(container)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_add_to_macro) { _, _ ->
                if (recorded.isEmpty()) return@setPositiveButton
                val actions = recorded.mapIndexed { index, entry ->
                    MacroAction.TapAction(
                        label = getString(R.string.recorded_step, index + 1),
                        target = ActionTarget(targetId = entry.first),
                        delayBeforeMs = if (index == 0) 0L else entry.second,
                        tapDurationMs = working.defaultTapDurationMs,
                        delayAfterMs = working.defaultIntervalMs
                    )
                }
                mutate { it + actions }
            }
            .show()
    }

    // ------------------------------------------------------------------ display

    private fun refresh() {
        adapter.submit(working.actions, repository.activeProfile(), validation, selection)
        val enabledCount = working.actions.count { it.enabled }
        binding.textStatus.text = getString(
            R.string.macro_editor_status,
            working.actions.size,
            enabledCount,
            working.defaultIntervalMs,
            working.repeatCount
        )
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val EXTRA_MACRO_ID = "macro_id"
        private const val UNDO_LIMIT = 25

        fun intent(context: Context, macroId: String): Intent =
            Intent(context, MacroEditorActivity::class.java)
                .putExtra(EXTRA_MACRO_ID, macroId)
    }
}
