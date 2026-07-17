package com.rdl.toollifecycle.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rdl.toollifecycle.R
import com.rdl.toollifecycle.databinding.ItemDrawerTagBinding
import com.rdl.toollifecycle.models.ScannedTag
import com.rdl.toollifecycle.models.SyncStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DrawerTagAdapter :
    ListAdapter<ScannedTag, DrawerTagAdapter.DrawerTagViewHolder>(DiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DrawerTagViewHolder {
        val binding = ItemDrawerTagBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return DrawerTagViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DrawerTagViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class DrawerTagViewHolder(private val b: ItemDrawerTagBinding) :
        RecyclerView.ViewHolder(b.root) {

        fun bind(tag: ScannedTag) {
            val ctx = b.root.context

            b.tvDrawerEpc.text = tag.epc
            b.tvDrawerTimestamp.text = formatTime(tag.timestamp)

            // RSSI value + color
            b.tvDrawerRssiValue.text = tag.rssi.toString()
            val rssiColor = when {
                tag.rssi >= -45 -> R.color.status_green
                tag.rssi >= -55 -> R.color.status_orange
                else            -> R.color.status_red
            }
            b.tvDrawerRssiValue.setTextColor(ContextCompat.getColor(ctx, rssiColor))

            // RSSI bar color
            b.viewRssiBar.backgroundTintList =
                ContextCompat.getColorStateList(ctx, rssiColor)

            // Tool info
            val tool = tag.toolInfo
            if (tool != null) {
                b.tvDrawerToolName.text = tool.toolName
                b.tvDrawerToolName.visibility = View.VISIBLE

                b.tvDrawerControlNo.text = "Control No: ${tool.toolCode}"
                b.tvDrawerControlNo.visibility = View.VISIBLE

                if (!tool.type.isNullOrEmpty()) {
                    b.tvDrawerType.text = "Type: ${tool.type}"
                    b.tvDrawerType.visibility = View.VISIBLE
                } else {
                    b.tvDrawerType.visibility = View.GONE
                }

                if (!tool.colour.isNullOrEmpty()) {
                    b.tvDrawerColour.text = "Colour: ${tool.colour}"
                    b.tvDrawerColour.visibility = View.VISIBLE
                } else {
                    b.tvDrawerColour.visibility = View.GONE
                }

                b.tvDrawerUnregistered.visibility = View.GONE
            } else {
                b.tvDrawerToolName.visibility = View.GONE
                b.tvDrawerControlNo.visibility = View.GONE
                b.tvDrawerType.visibility = View.GONE
                b.tvDrawerColour.visibility = View.GONE
                b.tvDrawerUnregistered.visibility = View.VISIBLE
            }

            // Sync icon
            val (syncIcon, syncColor) = when (tag.syncStatus) {
                SyncStatus.SYNCED   -> Pair(R.drawable.ic_sync_done, R.color.status_green)
                SyncStatus.SYNCING  -> Pair(R.drawable.ic_sync, R.color.status_orange)
                SyncStatus.FAILED   -> Pair(R.drawable.ic_sync_error, R.color.status_red)
                SyncStatus.PENDING  -> Pair(R.drawable.ic_sync, R.color.text_secondary)
            }
            b.ivDrawerSyncStatus.setImageResource(syncIcon)
            b.ivDrawerSyncStatus.setColorFilter(ContextCompat.getColor(ctx, syncColor))
        }

        private fun formatTime(ts: Long): String =
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ts))
    }

    class DiffCallback : DiffUtil.ItemCallback<ScannedTag>() {
        override fun areItemsTheSame(o: ScannedTag, n: ScannedTag) = o.epc == n.epc
        override fun areContentsTheSame(o: ScannedTag, n: ScannedTag) =
            o == n && o.syncStatus == n.syncStatus && o.toolInfo == n.toolInfo
    }
}
