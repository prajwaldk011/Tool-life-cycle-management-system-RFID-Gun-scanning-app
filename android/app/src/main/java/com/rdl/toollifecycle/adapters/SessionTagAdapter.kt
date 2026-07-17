package com.rdl.toollifecycle.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.rdl.toollifecycle.api.SessionTagItem
import com.rdl.toollifecycle.databinding.ItemSessionTagBinding

class SessionTagAdapter(private var items: List<SessionTagItem> = emptyList()) :
    RecyclerView.Adapter<SessionTagAdapter.VH>() {

    inner class VH(val binding: ItemSessionTagBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemSessionTagBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val tag = items[position]
        holder.binding.tvSessionTagIndex.text = (items.size - position).toString()
        holder.binding.tvSessionTagEpc.text = tag.rfid_tag
        holder.binding.tvSessionTagTime.text = tag.scanned_at
    }

    fun submitList(newItems: List<SessionTagItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
