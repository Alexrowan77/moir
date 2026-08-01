package com.example.fastfloatingmacro.ui

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ItemHistoryBinding
import com.example.fastfloatingmacro.model.ExecutionHistoryEntry
import com.example.fastfloatingmacro.utility.TimeUtils

class HistoryListAdapter : RecyclerView.Adapter<HistoryListAdapter.HistoryViewHolder>() {

    private var entries: List<ExecutionHistoryEntry> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(entries: List<ExecutionHistoryEntry>) {
        this.entries = entries
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder =
        HistoryViewHolder(
            ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )

    override fun getItemCount(): Int = entries.size

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        holder.bind(entries[position])
    }

    class HistoryViewHolder(
        private val binding: ItemHistoryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: ExecutionHistoryEntry) {
            val context = binding.root.context
            binding.textTitle.text = context.getString(
                R.string.history_title,
                entry.macroName,
                TimeUtils.formatWallClock(entry.startWallClockMs),
                entry.stopReason
            )
            binding.textDetail.text = context.getString(
                R.string.history_detail,
                entry.requestedIntervalMs,
                TimeUtils.formatMillis(entry.minimumActualIntervalMs),
                TimeUtils.formatMillis(entry.averageActualIntervalMs),
                TimeUtils.formatMillis(entry.medianActualIntervalMs),
                TimeUtils.formatMillis(entry.maximumActualIntervalMs),
                TimeUtils.formatSignedMillis(entry.averageIntervalDifferenceMs),
                TimeUtils.formatMillis(entry.triggerToDispatchMs),
                TimeUtils.formatMillis(entry.requestedDurationMs),
                TimeUtils.formatMillis(entry.actualDurationMs),
                entry.completedActions,
                entry.failedActions,
                entry.cancelledActions,
                entry.lateActions
            )
        }
    }
}
