package com.example.fastfloatingmacro.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.fastfloatingmacro.databinding.ItemSimpleRowBinding

data class SimpleListItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val primaryLabel: String = "Edit",
    val secondaryLabel: String = "Delete"
)

class SimpleListAdapter(
    private val onPrimary: (SimpleListItem) -> Unit,
    private val onSecondary: (SimpleListItem) -> Unit
) : RecyclerView.Adapter<SimpleListAdapter.Holder>() {

    private val items = mutableListOf<SimpleListItem>()

    fun submit(list: List<SimpleListItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemSimpleRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class Holder(
        private val binding: ItemSimpleRowBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: SimpleListItem) {
            binding.textTitle.text = item.title
            binding.textSubtitle.text = item.subtitle
            binding.buttonPrimary.text = item.primaryLabel
            binding.buttonSecondary.text = item.secondaryLabel
            binding.buttonPrimary.setOnClickListener { onPrimary(item) }
            binding.buttonSecondary.setOnClickListener { onSecondary(item) }
        }
    }
}
