package com.rdl.toollifecycle.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rdl.toollifecycle.databinding.ItemToolBinding
import com.rdl.toollifecycle.models.Tool

class ToolAdapter : ListAdapter<Tool, ToolAdapter.ToolViewHolder>(ToolDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ToolViewHolder {
        val binding = ItemToolBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ToolViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ToolViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ToolViewHolder(private val binding: ItemToolBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(tool: Tool) {
            binding.apply {
                tvToolName.text = tool.toolName
                tvToolCode.text = tool.toolCode
                tvCategory.text = tool.category
                tvLocation.text = tool.location
                tvStatus.text = tool.status
                tvEpc.text = tool.epc
                progressBarLife.progress = tool.lifePercentage.toInt()
                tvLifeInfo.text = "${tool.usedLife}/${tool.totalLife} cycles"
            }
        }
    }

    class ToolDiffCallback : DiffUtil.ItemCallback<Tool>() {
        override fun areItemsTheSame(oldItem: Tool, newItem: Tool) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: Tool, newItem: Tool) = oldItem == newItem
    }
}
