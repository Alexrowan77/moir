package com.example.fastfloatingmacro.ui

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.fastfloatingmacro.databinding.ItemMacroActionBinding
import com.example.fastfloatingmacro.macro.MacroValidator
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.ProfileConfig

class MacroActionListAdapter(
    private val onEdit: (MacroAction) -> Unit,
    private val onToggleEnabled: (MacroAction, Boolean) -> Unit,
    private val onSelectionChanged: (String, Boolean) -> Unit,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit
) : RecyclerView.Adapter<MacroActionListAdapter.ActionViewHolder>() {

    private var actions: List<MacroAction> = emptyList()
    private var profile: ProfileConfig? = null
    private var validation: MacroValidator.Result? = null
    private var selection: Set<String> = emptySet()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(
        actions: List<MacroAction>,
        profile: ProfileConfig?,
        validation: MacroValidator.Result?,
        selection: Set<String>
    ) {
        this.actions = actions
        this.profile = profile
        this.validation = validation
        this.selection = selection
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ActionViewHolder =
        ActionViewHolder(
            ItemMacroActionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )

    override fun getItemCount(): Int = actions.size

    override fun onBindViewHolder(holder: ActionViewHolder, position: Int) {
        holder.bind(actions[position], position)
    }

    inner class ActionViewHolder(
        private val binding: ItemMacroActionBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        @SuppressLint("ClickableViewAccessibility")
        fun bind(action: MacroAction, position: Int) {
            val context = binding.root.context
            binding.textNumber.text = (position + 1).toString()
            binding.textType.text = buildString {
                append(ActionFormatter.typeName(context, action))
                if (action.label.isNotBlank()) {
                    append(" - ")
                    append(action.label)
                }
            }
            binding.textTarget.text = ActionFormatter.targetText(context, action, profile)
            binding.textTiming.text = ActionFormatter.timingText(context, action)

            val issues = validation?.issuesFor(action.id).orEmpty()
            if (issues.isEmpty()) {
                binding.textWarning.visibility = View.GONE
            } else {
                binding.textWarning.visibility = View.VISIBLE
                binding.textWarning.text = issues.joinToString("\n") { it.message }
            }

            binding.checkEnabled.setOnCheckedChangeListener(null)
            binding.checkEnabled.isChecked = action.enabled
            binding.checkEnabled.setOnCheckedChangeListener { view, checked ->
                if (view.isPressed) onToggleEnabled(action, checked)
            }

            binding.checkSelected.setOnCheckedChangeListener(null)
            binding.checkSelected.isChecked = selection.contains(action.id)
            binding.checkSelected.setOnCheckedChangeListener { view, checked ->
                if (view.isPressed) onSelectionChanged(action.id, checked)
            }

            binding.root.setOnClickListener { onEdit(action) }
            binding.dragHandle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    onStartDrag(this)
                    true
                } else {
                    false
                }
            }
        }
    }
}
