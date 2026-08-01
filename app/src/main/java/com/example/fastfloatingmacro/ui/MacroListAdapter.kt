package com.example.fastfloatingmacro.ui

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ItemMacroBinding
import com.example.fastfloatingmacro.macro.MacroValidator
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.ProfileConfig

class MacroListAdapter(
    private val onEdit: (MacroConfig) -> Unit,
    private val onTest: (MacroConfig) -> Unit,
    private val onMore: (MacroConfig) -> Unit
) : RecyclerView.Adapter<MacroListAdapter.MacroViewHolder>() {

    private var macros: List<MacroConfig> = emptyList()
    private var profile: ProfileConfig? = null

    @SuppressLint("NotifyDataSetChanged")
    fun submit(profile: ProfileConfig?) {
        this.profile = profile
        macros = profile?.macros.orEmpty()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MacroViewHolder =
        MacroViewHolder(ItemMacroBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = macros.size

    override fun onBindViewHolder(holder: MacroViewHolder, position: Int) {
        holder.bind(macros[position])
    }

    inner class MacroViewHolder(
        private val binding: ItemMacroBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(macro: MacroConfig) {
            val context = binding.root.context
            binding.textName.text = macro.name
            binding.textSummary.text = context.getString(
                R.string.item_macro_summary,
                macro.actions.size,
                macro.defaultIntervalMs,
                if (macro.repeatForever) 0 else macro.repeatCount,
                context.getString(
                    if (macro.enabled) R.string.state_enabled else R.string.state_disabled
                )
            )
            val validation = MacroValidator.validateMacro(
                macro = macro,
                macrosById = profile?.macros?.associateBy { it.id }.orEmpty(),
                knownTargetIds = profile?.targets?.map { it.id }?.toSet().orEmpty()
            )
            if (validation.errors.isEmpty()) {
                binding.textWarning.visibility = View.GONE
            } else {
                binding.textWarning.visibility = View.VISIBLE
                binding.textWarning.text = context.getString(
                    R.string.item_macro_errors,
                    validation.errors.size
                )
            }
            binding.root.setOnClickListener { onEdit(macro) }
            binding.buttonTest.setOnClickListener { onTest(macro) }
            binding.buttonMore.setOnClickListener { onMore(macro) }
        }
    }
}
