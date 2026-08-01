package com.example.fastfloatingmacro.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ItemTriggerBinding
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.model.TriggerConfig

class TriggerListAdapter(
    private val onEdit: (TriggerConfig) -> Unit,
    private val onToggleVisible: (TriggerConfig) -> Unit,
    private val onDelete: (TriggerConfig) -> Unit
) : RecyclerView.Adapter<TriggerListAdapter.TriggerViewHolder>() {

    private var triggers: List<TriggerConfig> = emptyList()
    private var profile: ProfileConfig? = null

    fun submit(profile: ProfileConfig?) {
        this.profile = profile
        triggers = profile?.triggers?.sortedBy { it.triggerNumber } ?: emptyList()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TriggerViewHolder {
        val binding = ItemTriggerBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TriggerViewHolder(binding)
    }

    override fun getItemCount(): Int = triggers.size

    override fun onBindViewHolder(holder: TriggerViewHolder, position: Int) {
        holder.bind(triggers[position])
    }

    inner class TriggerViewHolder(
        private val binding: ItemTriggerBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(trigger: TriggerConfig) {
            val context = binding.root.context
            binding.textNumber.text = trigger.triggerNumber.toString()
            binding.textName.text = trigger.name
            val states = buildString {
                append(
                    context.getString(
                        if (trigger.locked) R.string.state_locked else R.string.state_unlocked
                    )
                )
                append(", ")
                append(
                    context.getString(
                        if (trigger.visible) R.string.state_visible else R.string.state_hidden
                    )
                )
            }
            binding.textSummary.text = context.getString(
                R.string.item_trigger_summary,
                trigger.label,
                trigger.widthDp,
                trigger.heightDp,
                states
            )
            val target = trigger.targetId?.let { id -> profile?.target(id) }
            binding.textTarget.text = context.getString(
                R.string.item_trigger_target,
                if (target == null) {
                    context.getString(R.string.none)
                } else {
                    "${target.name} (${target.absoluteX.toInt()}, ${target.absoluteY.toInt()})"
                }
            )
            val macro = trigger.macroId?.let { id -> profile?.macro(id) }
            binding.textMacro.text = context.getString(
                R.string.item_trigger_macro,
                macro?.name ?: context.getString(R.string.none)
            )
            binding.buttonEdit.setOnClickListener { onEdit(trigger) }
            binding.buttonToggleVisible.setOnClickListener { onToggleVisible(trigger) }
            binding.buttonDelete.setOnClickListener { onDelete(trigger) }
        }
    }
}
