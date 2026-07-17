package com.rdl.toollifecycle.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.rdl.toollifecycle.R
import com.rdl.toollifecycle.adapters.SessionTagAdapter
import com.rdl.toollifecycle.databinding.ActivityLiveScanSessionBinding
import com.rdl.toollifecycle.databinding.DialogSimulateScanBinding
import com.rdl.toollifecycle.rfid.ReaderState
import com.rdl.toollifecycle.viewmodel.LiveScanSessionViewModel

class LiveScanSessionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLiveScanSessionBinding
    private val viewModel: LiveScanSessionViewModel by viewModels()
    private val adapter = SessionTagAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLiveScanSessionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.rvSessionTags.layoutManager = LinearLayoutManager(this)
        binding.rvSessionTags.adapter = adapter

        observeViewModel()

        binding.tvClearAll.setOnClickListener {
            viewModel.clearTags()
        }

        binding.btnSimulate.setOnClickListener {
            showSimulateDialog()
        }

        binding.btnStopSession.setOnClickListener {
            viewModel.endSession()
            finish()
        }

        // Auto-start scanning when activity opens
        viewModel.startSession()
    }

    private fun observeViewModel() {
        viewModel.rfidState.observe(this) { state ->
            val (color, label) = when (state) {
                ReaderState.CONNECTED -> Pair(R.color.status_green, "Scanner active — press trigger or bring tag near reader")
                ReaderState.CONNECTING -> Pair(R.color.status_orange, "Connecting to RFID reader…")
                ReaderState.LOST -> Pair(R.color.status_orange, "Reader disconnected — reconnecting…")
                ReaderState.IDLE -> Pair(R.color.status_grey, "Scanner idle")
            }
            binding.ivSessionStatus.setColorFilter(ContextCompat.getColor(this, color))
            binding.tvSessionSubtitle.text = label
            binding.tvScannerState.text = label
        }

        viewModel.tagCount.observe(this) { count ->
            binding.tvTagCount.text = count.toString()
        }

        viewModel.tags.observe(this) { tags ->
            adapter.submitList(tags)
            val hasTags = tags.isNotEmpty()
            binding.layoutEmptyState.visibility = if (hasTags) View.GONE else View.VISIBLE
            binding.rvSessionTags.visibility = if (hasTags) View.VISIBLE else View.GONE

            // Scroll to top so newest tag is visible
            if (hasTags) {
                binding.rvSessionTags.scrollToPosition(0)
            }
        }

        viewModel.errorMessage.observe(this) { msg ->
            binding.tvSessionSubtitle.text = msg
        }
    }

    // ─── Simulate dialog ───────────────────────────────────────────────────

    private fun generateRandomEpc(): String {
        val hex = "0123456789ABCDEF"
        return "E280" + (1..12).map { hex.random() }.joinToString("")
    }

    private fun showSimulateDialog() {
        val dialogBinding = DialogSimulateScanBinding.inflate(layoutInflater)
        dialogBinding.etEpc.setText(generateRandomEpc())

        dialogBinding.btnRandomEpc.setOnClickListener {
            dialogBinding.etEpc.setText(generateRandomEpc())
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Simulate RFID Scan")
            .setView(dialogBinding.root)
            .setPositiveButton("Add Tag") { _, _ ->
                val epc = dialogBinding.etEpc.text.toString().trim()
                if (epc.isNotEmpty()) {
                    viewModel.simulateTagRead(epc)
                } else {
                    Toast.makeText(this, "Enter an EPC", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Close", null)
            .create()

        dialogBinding.btnSimulate5.setOnClickListener {
            addTagsWithDelay(5)
            dialog.dismiss()
        }

        dialogBinding.btnSimulate10.setOnClickListener {
            addTagsWithDelay(10)
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun addTagsWithDelay(count: Int) {
        val handler = Handler(Looper.getMainLooper())
        repeat(count) { i ->
            handler.postDelayed({
                viewModel.simulateTagRead(generateRandomEpc())
            }, i * 400L)
        }
        Toast.makeText(this, "Simulating $count tags…", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        // End session gracefully if activity is destroyed while active
        if (viewModel.sessionActive.value == true) {
            viewModel.endSession()
        }
    }
}
