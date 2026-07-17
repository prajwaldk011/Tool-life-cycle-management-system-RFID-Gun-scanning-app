package com.rdl.toollifecycle.adapters

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rdl.toollifecycle.databinding.ItemAuditTagBinding
import com.rdl.toollifecycle.models.AuditTagItem

class AuditTagAdapter : ListAdapter<AuditTagItem, AuditTagAdapter.AuditViewHolder>(DiffCb()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AuditViewHolder {
        val binding = ItemAuditTagBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return AuditViewHolder(binding)
    }

    override fun onBindViewHolder(holder: AuditViewHolder, position: Int) {
        holder.bind(getItem(position), position + 1)
    }

    inner class AuditViewHolder(private val b: ItemAuditTagBinding) :
        RecyclerView.ViewHolder(b.root) {

        fun bind(item: AuditTagItem, index: Int) {
            b.tvIndex.text = "#$index"
            b.tvEpc.text   = item.epc

            when (item.state) {
                AuditTagItem.State.CHECKING -> {
                    b.tvInstrumentName.text = "Checking..."
                    b.tvControlNo.visibility  = View.GONE
                    b.tvDepartment.visibility = View.GONE
                    b.tvDueDate.visibility    = View.GONE
                    setStripe(COLOR_GREY)
                    setBadge("CHECKING...", COLOR_GREY)
                }

                AuditTagItem.State.NOT_REGISTERED -> {
                    b.tvInstrumentName.text = "Unregistered Tag"
                    b.tvControlNo.visibility  = View.GONE
                    b.tvDepartment.visibility = View.GONE
                    b.tvDueDate.visibility    = View.GONE
                    setStripe(COLOR_ORANGE)
                    setBadge("UNKNOWN", COLOR_ORANGE)
                }

                AuditTagItem.State.CALIBRATED -> {
                    b.tvInstrumentName.text = item.instrumentName ?: "—"
                    showDetail(item)
                    setStripe(COLOR_GREEN)
                    setBadge("CALIBRATED", COLOR_GREEN)
                }

                AuditTagItem.State.NOT_CALIBRATED -> {
                    b.tvInstrumentName.text = item.instrumentName ?: "—"
                    showDetail(item)
                    setStripe(COLOR_RED)
                    setBadge("NOT CALIBRATED", COLOR_RED)
                }

                AuditTagItem.State.ERROR -> {
                    b.tvInstrumentName.text = "Lookup Failed"
                    b.tvControlNo.visibility  = View.GONE
                    b.tvDepartment.visibility = View.GONE
                    b.tvDueDate.visibility    = View.GONE
                    setStripe(COLOR_GREY)
                    setBadge("ERROR", COLOR_GREY)
                }
            }
        }

        private fun showDetail(item: AuditTagItem) {
            b.tvControlNo.text = "Control No: ${item.controlNo ?: "—"}"
            b.tvControlNo.visibility = View.VISIBLE

            if (!item.department.isNullOrEmpty()) {
                b.tvDepartment.text = "Dept: ${item.department}"
                b.tvDepartment.visibility = View.VISIBLE
            } else {
                b.tvDepartment.visibility = View.GONE
            }

            if (!item.dueDate.isNullOrEmpty()) {
                b.tvDueDate.text = "Due: ${item.dueDate}"
                b.tvDueDate.visibility = View.VISIBLE
            } else {
                b.tvDueDate.visibility = View.GONE
            }
        }

        private fun setStripe(colorHex: String) {
            b.viewStatusStripe.setBackgroundColor(Color.parseColor(colorHex))
        }

        private fun setBadge(label: String, colorHex: String) {
            b.tvCalibrationBadge.text = label
            b.tvCalibrationBadge.setBackgroundColor(Color.parseColor(colorHex))
        }
    }

    class DiffCb : DiffUtil.ItemCallback<AuditTagItem>() {
        override fun areItemsTheSame(a: AuditTagItem, b: AuditTagItem) = a.epc == b.epc
        override fun areContentsTheSame(a: AuditTagItem, b: AuditTagItem) = a == b
    }

    companion object {
        private const val COLOR_GREEN  = "#2E7D32"
        private const val COLOR_RED    = "#C62828"
        private const val COLOR_ORANGE = "#E65100"
        private const val COLOR_GREY   = "#757575"
    }
}
