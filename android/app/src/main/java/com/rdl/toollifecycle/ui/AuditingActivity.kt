package com.rdl.toollifecycle.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.rdl.toollifecycle.R
import com.rdl.toollifecycle.adapters.AuditTagAdapter
import com.rdl.toollifecycle.databinding.ActivityAuditingBinding
import com.rdl.toollifecycle.databinding.DialogSimulateScanBinding
import com.rdl.toollifecycle.models.AuditTagItem
import com.rdl.toollifecycle.rfid.ReaderState
import com.rdl.toollifecycle.viewmodel.AuditingViewModel

class AuditingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAuditingBinding
    private val viewModel: AuditingViewModel by viewModels()
    private lateinit var adapter: AuditTagAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAuditingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(false)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        adapter = AuditTagAdapter()
        binding.recyclerViewAudit.apply {
            layoutManager = LinearLayoutManager(this@AuditingActivity)
            adapter       = this@AuditingActivity.adapter
            setHasFixedSize(false)
        }

        viewModel.auditItems.observe(this) { items ->
            adapter.submitList(items.toList())
            updateCounts(items)
            val empty = items.isEmpty()
            binding.emptyStateLayout.visibility = if (empty) View.VISIBLE else View.GONE
            binding.recyclerViewAudit.visibility = if (empty) View.GONE else View.VISIBLE
        }

        viewModel.rfidStatus.observe(this) { state ->
            val color = when (state) {
                ReaderState.CONNECTED  -> R.color.status_green
                ReaderState.IDLE       -> R.color.status_red
                ReaderState.CONNECTING -> R.color.status_orange
                ReaderState.LOST       -> R.color.status_orange
            }
            binding.ivStatusIndicator.setColorFilter(ContextCompat.getColor(this, color))
        }

        viewModel.toastMessage.observe(this) { msg ->
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        binding.btnClearAudit.setOnClickListener {
            if (adapter.itemCount > 0) {
                AlertDialog.Builder(this)
                    .setTitle("Clear Audit Results")
                    .setMessage("Clear all ${adapter.itemCount} scanned tags?")
                    .setPositiveButton("Clear") { _, _ -> viewModel.clearResults() }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }

        viewModel.rfidHandler.init()
        viewModel.rfidHandler.connect()
    }

    private fun updateCounts(items: List<AuditTagItem>) {
        val calibrated    = items.count { it.state == AuditTagItem.State.CALIBRATED }
        val notCalibrated = items.count { it.state == AuditTagItem.State.NOT_CALIBRATED }
        binding.tvTagCount.text          = items.size.toString()
        binding.tvCalibratedCount.text   = "$calibrated OK"
        binding.tvNotCalibratedCount.text = "$notCalibrated NG"
    }

    override fun onPause() {
        super.onPause()
        viewModel.rfidHandler.stopInventory()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.audit_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_simulate_audit -> {
                showSimulateDialog()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun randomEpc() = "E280" + (1..12).map { "0123456789ABCDEF".random() }.joinToString("")

    private fun showSimulateDialog() {
        val dialogBinding = DialogSimulateScanBinding.inflate(layoutInflater)
        dialogBinding.etEpc.setText(randomEpc())

        dialogBinding.btnRandomEpc.setOnClickListener {
            dialogBinding.etEpc.setText(randomEpc())
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Simulate Audit Scan")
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
                viewModel.simulateTagRead(randomEpc())
            }, i * 500L)
        }
        Toast.makeText(this, "Simulating $count tags...", Toast.LENGTH_SHORT).show()
    }
}
