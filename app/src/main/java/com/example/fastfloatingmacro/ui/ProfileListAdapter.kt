package com.example.fastfloatingmacro.ui

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ItemProfileBinding
import com.example.fastfloatingmacro.model.ProfileConfig

class ProfileListAdapter(
    private val onActivate: (ProfileConfig) -> Unit,
    private val onMore: (ProfileConfig) -> Unit
) : RecyclerView.Adapter<ProfileListAdapter.ProfileViewHolder>() {

    private var profiles: List<ProfileConfig> = emptyList()
    private var activeId: String? = null

    @SuppressLint("NotifyDataSetChanged")
    fun submit(profiles: List<ProfileConfig>, activeId: String?) {
        this.profiles = profiles
        this.activeId = activeId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProfileViewHolder =
        ProfileViewHolder(
            ItemProfileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )

    override fun getItemCount(): Int = profiles.size

    override fun onBindViewHolder(holder: ProfileViewHolder, position: Int) {
        holder.bind(profiles[position], profiles[position].id == activeId)
    }

    inner class ProfileViewHolder(
        private val binding: ItemProfileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(profile: ProfileConfig, active: Boolean) {
            val context = binding.root.context
            binding.textName.text = if (active) {
                context.getString(R.string.item_profile_active_name, profile.name)
            } else {
                profile.name
            }
            binding.textSummary.text = context.getString(
                R.string.item_profile_summary,
                profile.triggers.size,
                profile.targets.size,
                profile.macros.size,
                context.getString(
                    if (profile.performanceMode) R.string.state_enabled else R.string.state_disabled
                )
            )
            binding.buttonActivate.isEnabled = !active
            binding.buttonActivate.setOnClickListener { onActivate(profile) }
            binding.buttonMore.setOnClickListener { onMore(profile) }
        }
    }
}
