package com.example.fastfloatingmacro.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.fastfloatingmacro.FastFloatingMacroApp
import com.example.fastfloatingmacro.databinding.ActivityMacroEditorBinding
import com.example.fastfloatingmacro.databinding.ItemMacroActionBinding
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.macro.MacroValidator
import com.example.fastfloatingmacro.model.DoubleTapAction
import com.example.fastfloatingmacro.model.GlobalAction
import com.example.fastfloatingmacro.model.LongPressAction
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.MultiPointTapAction
import com.example.fastfloatingmacro.model.RepeatedTapAction
import com.example.fastfloatingmacro.model.RunMacroAction
import com.example.fastfloatingmacro.model.SwipeAction
import com.example.fastfloatingmacro.model.TapAction
import com.example.fastfloatingmacro.model.WaitAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import java.util.UUID

class MacroEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMacroEditorBinding
    private var macro: MacroConfig? = null
    private val actions = mutableListOf<MacroAction>()
    private val undoStack = ArrayDeque<List<MacroAction>>()
    private lateinit var adapter: ActionAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMacroEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "Macro Editor"

        val presets = listOf(2L, 5L, 10L, 20L, 50L, 100L, 250L, 500L, 1000L)
        presets.forEach { ms ->
            val button = Button(this).apply {
                text = "$ms ms"
                textSize = 11f
                setOnClickListener {
                    binding.inputDefaultInterval.setText(ms.toString())
                }
            }
            binding.presetRow.addView(button)
        }

        adapter = ActionAdapter(
            actions = actions,
            onUp = { index -> move(index, -1) },
            onDown = { index -> move(index, 1) },
            onToggle = { index ->
                pushUndo()
                val action = actions[index]
                actions[index] = when (action) {
                    is TapAction -> action.copy(enabled = !action.enabled)
                    is WaitAction -> action.copy(enabled = !action.enabled)
                    is LongPressAction -> action.copy(enabled = !action.enabled)
                    is RepeatedTapAction -> action.copy(enabled = !action.enabled)
                    is DoubleTapAction -> action.copy(enabled = !action.enabled)
                    is SwipeAction -> action.copy(enabled = !action.enabled)
                    is MultiPointTapAction -> action.copy(enabled = !action.enabled)
                    is GlobalAction -> action.copy(enabled = !action.enabled)
                    is RunMacroAction -> action.copy(enabled = !action.enabled)
                    else -> action
                }
                adapter.notifyItemChanged(index)
            },
            onDelete = { index ->
                pushUndo()
                actions.removeAt(index)
                adapter.notifyDataSetChanged()
            }
        )
        binding.recyclerActions.layoutManager = LinearLayoutManager(this)
        binding.recyclerActions.adapter = adapter

        binding.buttonAddAction.setOnClickListener { showAddActionDialog() }
        binding.buttonValidate.setOnClickListener { validate(showToast = true) }
        binding.buttonSaveMacro.setOnClickListener { save() }

        lifecycleScope.launch {
            val repo = FastFloatingMacroApp.instance.configRepository
            withContext(Dispatchers.IO) { repo.load() }
            val id = intent.getStringExtra(EXTRA_MACRO_ID)
            macro = repo.macrosById[id]
            val current = macro
            if (current == null) {
                Toast.makeText(this@MacroEditorActivity, "Macro not found", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            binding.inputMacroName.setText(current.name)
            binding.inputDefaultInterval.setText(current.defaultIntervalMs.toString())
            binding.inputInitialDelay.setText(current.initialDelayMs.toString())
            binding.inputMaxRuntime.setText(current.maximumRuntimeMs.toString())
            binding.switchHighPrecision.isChecked = current.highPrecisionTiming
            binding.switchStopOnFailure.isChecked = current.stopOnFailure
            actions.clear()
            actions.addAll(current.actions)
            adapter.notifyDataSetChanged()
        }
    }

    override fun onBackPressed() {
        if (undoStack.isNotEmpty()) {
            actions.clear()
            actions.addAll(undoStack.removeLast())
            adapter.notifyDataSetChanged()
            Toast.makeText(this, "Undo", Toast.LENGTH_SHORT).show()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun showAddActionDialog() {
        val options = arrayOf(
            "Tap",
            "Wait",
            "Repeated Tap",
            "Long Press",
            "Double Tap",
            "Swipe",
            "Multi-Point Tap",
            "Global Action",
            "Run Another Macro"
        )
        AlertDialog.Builder(this)
            .setTitle("Add action")
            .setItems(options) { _, which ->
                pushUndo()
                val targetId = FastFloatingMacroApp.instance.configRepository.targetsById.values
                    .firstOrNull()?.id
                val action: MacroAction = when (which) {
                    0 -> TapAction(id = UUID.randomUUID().toString(), targetId = targetId)
                    1 -> WaitAction(id = UUID.randomUUID().toString())
                    2 -> RepeatedTapAction(
                        id = UUID.randomUUID().toString(),
                        targetId = targetId,
                        tapCount = 5,
                        intervalBetweenTapsMs = MacroConstants.DEFAULT_MACRO_INTERVAL_MS
                    )
                    3 -> LongPressAction(id = UUID.randomUUID().toString(), targetId = targetId)
                    4 -> DoubleTapAction(
                        id = UUID.randomUUID().toString(),
                        targetId = targetId,
                        intervalBetweenTapsMs = MacroConstants.DEFAULT_MACRO_INTERVAL_MS
                    )
                    5 -> {
                        val targets = FastFloatingMacroApp.instance.configRepository.targetsById.values
                            .toList()
                        SwipeAction(
                            id = UUID.randomUUID().toString(),
                            startTargetId = targets.getOrNull(0)?.id,
                            endTargetId = targets.getOrNull(1)?.id ?: targets.getOrNull(0)?.id
                        )
                    }
                    6 -> MultiPointTapAction(
                        id = UUID.randomUUID().toString(),
                        targetIds = FastFloatingMacroApp.instance.configRepository.targetsById.keys
                            .take(2)
                    )
                    7 -> GlobalAction(id = UUID.randomUUID().toString())
                    else -> {
                        val other = FastFloatingMacroApp.instance.configRepository.macrosById.values
                            .firstOrNull { it.id != macro?.id }
                        if (other == null) {
                            Toast.makeText(this, "No other macro available", Toast.LENGTH_SHORT).show()
                            return@setItems
                        }
                        RunMacroAction(id = UUID.randomUUID().toString(), macroId = other.id)
                    }
                }
                actions.add(action)
                adapter.notifyItemInserted(actions.lastIndex)
            }
            .show()
    }

    private fun move(index: Int, delta: Int) {
        val target = index + delta
        if (target !in actions.indices) return
        pushUndo()
        val item = actions.removeAt(index)
        actions.add(target, item)
        adapter.notifyDataSetChanged()
    }

    private fun pushUndo() {
        undoStack.addLast(actions.map { it })
        while (undoStack.size > 20) undoStack.removeFirst()
    }

    private fun validate(showToast: Boolean): Boolean {
        val draft = buildDraft() ?: return false
        val issues = MacroValidator.validate(
            draft,
            FastFloatingMacroApp.instance.configRepository.macrosById,
            FastFloatingMacroApp.instance.configRepository.targetsById
        )
        adapter.warnings = issues.groupBy { it.actionId }
        adapter.notifyDataSetChanged()
        if (showToast) {
            if (issues.isEmpty()) {
                Toast.makeText(this, "Macro is valid", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, issues.first().message, Toast.LENGTH_LONG).show()
            }
        }
        return issues.isEmpty()
    }

    private fun save() {
        val interval = binding.inputDefaultInterval.text.toString().toLongOrNull()
        if (interval == null || interval < MacroConstants.MINIMUM_MACRO_INTERVAL_MS) {
            Toast.makeText(
                this,
                "Interval must be >= ${MacroConstants.MINIMUM_MACRO_INTERVAL_MS} ms",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        if (!validate(showToast = false)) {
            Toast.makeText(this, "Fix validation issues before saving", Toast.LENGTH_LONG).show()
            return
        }
        val draft = buildDraft() ?: return
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                FastFloatingMacroApp.instance.configRepository.upsertMacro(draft)
            }
            Toast.makeText(this@MacroEditorActivity, "Macro saved", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun buildDraft(): MacroConfig? {
        val current = macro ?: return null
        val interval = binding.inputDefaultInterval.text.toString().toLongOrNull()
            ?: current.defaultIntervalMs
        return current.copy(
            name = binding.inputMacroName.text.toString().ifBlank { current.name },
            actions = actions.toList(),
            defaultIntervalMs = interval,
            initialDelayMs = binding.inputInitialDelay.text.toString().toLongOrNull()
                ?: current.initialDelayMs,
            maximumRuntimeMs = binding.inputMaxRuntime.text.toString().toLongOrNull()
                ?: current.maximumRuntimeMs,
            highPrecisionTiming = binding.switchHighPrecision.isChecked,
            stopOnFailure = binding.switchStopOnFailure.isChecked,
            updatedAt = System.currentTimeMillis()
        )
    }

    private class ActionAdapter(
        private val actions: List<MacroAction>,
        private val onUp: (Int) -> Unit,
        private val onDown: (Int) -> Unit,
        private val onToggle: (Int) -> Unit,
        private val onDelete: (Int) -> Unit
    ) : RecyclerView.Adapter<ActionAdapter.Holder>() {

        var warnings: Map<String?, List<com.example.fastfloatingmacro.macro.ValidationIssue>> =
            emptyMap()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemMacroActionBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(position, actions[position])
        }

        override fun getItemCount(): Int = actions.size

        inner class Holder(
            private val binding: ItemMacroActionBinding
        ) : RecyclerView.ViewHolder(binding.root) {
            fun bind(position: Int, action: MacroAction) {
                binding.textActionTitle.text = "${position + 1}. ${action.label} (${action::class.simpleName})"
                binding.textActionDetails.text = buildString {
                    append("before=${action.delayBeforeMs}ms ")
                    append("after=${action.delayAfterMs}ms ")
                    append("enabled=${action.enabled} ")
                    when (action) {
                        is TapAction -> append("target=${action.targetId ?: action.manualX}/${action.manualY} dur=${action.tapDurationMs}")
                        is WaitAction -> append("wait=${action.totalWaitMs()}ms")
                        is RepeatedTapAction -> append("count=${action.tapCount} interval=${action.intervalBetweenTapsMs}ms")
                        is DoubleTapAction -> append("interval=${action.intervalBetweenTapsMs}ms")
                        is LongPressAction -> append("hold=${action.holdDurationMs}ms")
                        is SwipeAction -> append("start=${action.startTargetId} end=${action.endTargetId}")
                        is MultiPointTapAction -> append("points=${action.targetIds.size}")
                        is GlobalAction -> append("global=${action.globalAction}")
                        is RunMacroAction -> append("macro=${action.macroId}")
                        else -> Unit
                    }
                }
                binding.textActionWarning.text =
                    warnings[action.id].orEmpty().joinToString("; ") { it.message }
                binding.buttonToggle.text = if (action.enabled) "Disable" else "Enable"
                binding.buttonUp.setOnClickListener { onUp(bindingAdapterPosition) }
                binding.buttonDown.setOnClickListener { onDown(bindingAdapterPosition) }
                binding.buttonToggle.setOnClickListener { onToggle(bindingAdapterPosition) }
                binding.buttonDeleteAction.setOnClickListener { onDelete(bindingAdapterPosition) }
            }
        }
    }

    companion object {
        const val EXTRA_MACRO_ID = "macro_id"
    }
}
