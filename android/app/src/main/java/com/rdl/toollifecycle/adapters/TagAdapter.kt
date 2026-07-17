package com.rdl.toollifecycle.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rdl.toollifecycle.R
import com.rdl.toollifecycle.databinding.ItemTagBinding
import com.rdl.toollifecycle.models.ScannedTag
import com.rdl.toollifecycle.models.SyncStatus

class TagAdapter(private val listener: OnTagClickListener) :
    ListAdapter<ScannedTag, TagAdapter.TagViewHolder>(TagDiffCallback()) {

    interface OnTagClickListener {
        fun onTagClick(tag: ScannedTag)
        fun onTagRemove(tag: ScannedTag)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TagViewHolder {
        val binding = ItemTagBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return TagViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TagViewHolder, position: Int) {
        holder.bind(getItem(position), position + 1)
    }

    inner class TagViewHolder(private val binding: ItemTagBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(tag: ScannedTag, index: Int) {
            binding.apply {
                tvIndex.text = "#$index"
                tvEpc.text = tag.epc

                val tool = tag.toolInfo
                when {
                    !tag.lookupDone && tag.syncStatus == SyncStatus.SYNCING -> {
                        tvToolName.visibility = View.GONE
                        tvToolCode.visibility = View.GONE
                        tvStatus.visibility = View.GONE
                        tvUnregistered.text = "Checking..."
                        tvUnregistered.setTextColor(
                            ContextCompat.getColor(binding.root.context, R.color.text_secondary)
                        )
                        tvUnregistered.setTypeface(null, android.graphics.Typeface.ITALIC)
                        tvUnregistered.visibility = View.VISIBLE
                    }
                    tag.lookupDone && tool != null -> {
                        tvToolName.text = tool.toolName
                        tvToolCode.text = "Control No: ${tool.toolCode}"
                        tvToolName.visibility = View.VISIBLE
                        tvToolCode.visibility = View.VISIBLE

                        tvStatus.visibility = if (tool.status.isNotEmpty()) {
                            tvStatus.text = tool.status; View.VISIBLE
                        } else View.GONE

                        tvUnregistered.visibility = View.GONE
                    }
                    else -> {
                        tvToolName.visibility = View.GONE
                        tvToolCode.visibility = View.GONE
                        tvStatus.visibility = View.GONE
                        if (tag.lookupDone) {
                            tvUnregistered.text = "Unregistered Tag"
                            tvUnregistered.setTextColor(
                                ContextCompat.getColor(binding.root.context, R.color.status_orange)
                            )
                            tvUnregistered.setTypeface(null, android.graphics.Typeface.ITALIC)
                        } else {
                            tvUnregistered.text = "Waiting for lookup..."
                            tvUnregistered.setTextColor(
                                ContextCompat.getColor(binding.root.context, R.color.text_hint)
                            )
                            tvUnregistered.setTypeface(null, android.graphics.Typeface.NORMAL)
                        }
                        tvUnregistered.visibility = View.VISIBLE
                    }
                }

                val context = binding.root.context
                val (syncIcon, syncColor) = when (tag.syncStatus) {
                    SyncStatus.SYNCED -> Pair(R.drawable.ic_sync_done, R.color.status_green)
                    SyncStatus.SYNCING -> Pair(R.drawable.ic_sync, R.color.status_orange)
                    SyncStatus.FAILED -> Pair(R.drawable.ic_sync_error, R.color.status_red)
                    SyncStatus.PENDING -> Pair(R.drawable.ic_sync, R.color.text_secondary)
                }
                ivSyncStatus.setImageResource(syncIcon)
                ivSyncStatus.setColorFilter(ContextCompat.getColor(context, syncColor))

                root.setOnClickListener { listener.onTagClick(tag) }
                btnRemoveTag.setOnClickListener { listener.onTagRemove(tag) }
            }
        }
    }

    class TagDiffCallback : DiffUtil.ItemCallback<ScannedTag>() {
        override fun areItemsTheSame(oldItem: ScannedTag, newItem: ScannedTag) =
            oldItem.epc == newItem.epc

        override fun areContentsTheSame(oldItem: ScannedTag, newItem: ScannedTag) =
            oldItem == newItem &&
            oldItem.syncStatus == newItem.syncStatus &&
            oldItem.toolInfo == newItem.toolInfo &&
            oldItem.lookupDone == newItem.lookupDone
    }
}
