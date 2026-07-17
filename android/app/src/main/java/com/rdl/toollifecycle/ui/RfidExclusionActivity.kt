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
import com.rdl.toollifecycle.adapters.ExclusionTagAdapter
import com.rdl.toollifecycle.databinding.ActivityRfidExclusionBinding
import com.rdl.toollifecycle.databinding.DialogSimulateScanBinding
import com.rdl.toollifecycle.rfid.ReaderState
import com.rdl.toollifecycle.viewmodel.RfidExclusionViewModel

class RfidExclusionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRfidExclusionBinding
    private val viewModel: RfidExclusionViewModel by viewModels()
    private lateinit var adapter: ExclusionTagAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRfidExclusionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupRecyclerView()
        observeViewModel()
        setupButtons()

        viewModel.rfidHandler.init()
        viewModel.rfidHandler.connect()
    }

    private fun setupToolbar() {
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
    }

    private fun setupRecyclerView() {
        adapter = ExclusionTagAdapter { epc, isChecked ->
            viewModel.toggleCheck(epc, isChecked)
        }
        binding.rvTags.layoutManager = LinearLayoutManager(this)
        binding.rvTags.adapter = adapter
    }

    private fun observeViewModel() {
        viewModel.items.observe(this) { items ->
            adapter.submitList(items.toList())
            binding.tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            val excluded = viewModel.excludedCount
            val kept = viewModel.keptCount
            binding.tvSummary.text = "${items.size} scanned — $excluded excluded (checked), $kept kept (unchecked)"
        }

        viewModel.rfidStatus.observe(this) { state ->
            val (colorRes, label) = when (state) {
                ReaderState.CONNECTED  -> R.color.status_green  to "RFID Connected"
                ReaderState.CONNECTING -> R.color.status_orange to "Connecting..."
                ReaderState.LOST       -> R.color.status_orange to "Reconnecting..."
                ReaderState.IDLE       -> R.color.status_red    to "RFID Disconnected"
            }
            binding.ivRfidStatus.setColorFilter(ContextCompat.getColor(this, colorRes))
            binding.tvRfidStatus.text = label
        }

        viewModel.toastMessage.observe(this) { msg ->
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        viewModel.isSaving.observe(this) { saving ->
            binding.btnSave.isEnabled = !saving
            binding.btnSave.text = if (saving) "Saving..." else "Save Exclusions"
        }
    }

    private fun setupButtons() {
        binding.btnClear.setOnClickListener {
            viewModel.clearItems()
        }

        binding.btnSave.setOnClickListener {
            viewModel.saveExclusions()
        }

        binding.tvSelectAll.setOnClickListener {
            // "Select All" = check all (mark all as excluded); tap again to uncheck all
            val allChecked = viewModel.excludedCount == viewModel.items.value?.size
            viewModel.items.value?.forEach { item ->
                viewModel.toggleCheck(item.epc, !allChecked)
            }
        }

        binding.tvSimulate.setOnClickListener {
            showSimulateDialog()
        }
    }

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
        Toast.makeText(this, "Simulating $count tags...", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.rfidHandler.disconnect()
    }
}
