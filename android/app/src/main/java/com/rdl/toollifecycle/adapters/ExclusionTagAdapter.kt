package com.rdl.toollifecycle.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rdl.toollifecycle.databinding.ItemExclusionTagBinding
import com.rdl.toollifecycle.models.ExclusionTagItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ExclusionTagAdapter(
    private val onCheckedChange: (epc: String, isChecked: Boolean) -> Unit
) : ListAdapter<ExclusionTagItem, ExclusionTagAdapter.ViewHolder>(DiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemExclusionTagBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position), position + 1)
    }

    inner class ViewHolder(private val binding: ItemExclusionTagBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ExclusionTagItem, index: Int) {
            binding.tvIndex.text = "#$index"
            binding.tvEpc.text = item.epc
            binding.tvTimestamp.text = formatTime(item.timestamp)

            // Clear listener before setting state to avoid recursive triggers
            binding.cbKeep.setOnCheckedChangeListener(null)
            binding.cbKeep.isChecked = item.isChecked
            binding.cbKeep.setOnCheckedChangeListener { _, checked ->
                onCheckedChange(item.epc, checked)
            }

            // Row tap toggles the checkbox (checkbox itself is non-clickable)
            binding.root.setOnClickListener {
                binding.cbKeep.toggle()
            }
        }

        private fun formatTime(ts: Long): String =
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ts))
    }

    class DiffCallback : DiffUtil.ItemCallback<ExclusionTagItem>() {
        override fun areItemsTheSame(old: ExclusionTagItem, new: ExclusionTagItem) =
            old.epc == new.epc
        override fun areContentsTheSame(old: ExclusionTagItem, new: ExclusionTagItem) =
            old == new
    }
}
