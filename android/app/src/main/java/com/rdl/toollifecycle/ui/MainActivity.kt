package com.rdl.toollifecycle.ui

import android.content.Intent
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
import com.rdl.toollifecycle.adapters.TagAdapter
import com.rdl.toollifecycle.databinding.ActivityMainBinding
import com.rdl.toollifecycle.databinding.DialogSimulateScanBinding
import com.rdl.toollifecycle.databinding.DialogTagDetailBinding
import com.rdl.toollifecycle.models.ScannedTag
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.rdl.toollifecycle.rfid.ReaderState
import com.rdl.toollifecycle.utils.AppPreferences
import com.rdl.toollifecycle.viewmodel.MainViewModel

class MainActivity : AppCompatActivity(), TagAdapter.OnTagClickListener {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()
    private lateinit var tagAdapter: TagAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(false)

        setupRecyclerView()
        setupObservers()
        setupClickListeners()

        viewModel.rfidHandler.init()
        viewModel.rfidHandler.connect()
    }

    override fun onResume() {
        super.onResume()
        updateScanSettingsSummary()
    }

    override fun onPause() {
        super.onPause()
        viewModel.rfidHandler.stopInventory()
    }

    override fun onDestroy() {
        super.onDestroy()
        // ViewModel.onCleared() calls rfidHandler.dispose() — no double-dispose here
    }

    private fun setupRecyclerView() {
        tagAdapter = TagAdapter(this)
        binding.recyclerViewTags.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = tagAdapter
            setHasFixedSize(false)
        }
    }

    private fun setupObservers() {
        viewModel.scannedTags.observe(this) { tags ->
            tagAdapter.submitList(tags.toList())
            updateTagCount(tags.size)
            binding.emptyStateLayout.visibility =
                if (tags.isEmpty()) View.VISIBLE else View.GONE
            binding.recyclerViewTags.visibility =
                if (tags.isEmpty()) View.GONE else View.VISIBLE
        }

        viewModel.rfidStatus.observe(this) { state ->
            updateRFIDStatusUI(state)
        }

        viewModel.toastMessage.observe(this) { message ->
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }

        viewModel.isSubmitting.observe(this) { submitting ->
            binding.btnSubmit.isEnabled = !submitting
            binding.btnSubmit.text = if (submitting) "FETCHING..." else "SUBMIT"
        }

        viewModel.selectedDepartments.observe(this) { depts ->
            binding.btnFilterDept.text = if (depts.isEmpty()) "DEPT: ALL" else "DEPT: ${depts.size} SELECTED"
        }
    }

    private fun updateScanSettingsSummary() {
        binding.tvScanSettingsSummary.text = AppPreferences.getScanSettingsSummary(this)
    }

    private fun setupClickListeners() {
        binding.tvScanSettingsEdit.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnSubmit.setOnClickListener {
            viewModel.submitScans()
        }

        binding.btnClearList.setOnClickListener {
            if (viewModel.getTagCount() > 0) {
                AlertDialog.Builder(this)
                    .setTitle("Clear Scanned Tags")
                    .setMessage("Are you sure you want to clear all ${viewModel.getTagCount()} scanned tags?")
                    .setPositiveButton("Clear") { _, _ ->
                        viewModel.clearTags()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }

        binding.btnFilterDept.setOnClickListener {
            showDepartmentFilterDialog()
        }
    }

    private fun showDepartmentFilterDialog() {
        val departments = viewModel.allDepartments.value ?: emptyList()
        if (departments.isEmpty()) {
            Toast.makeText(this, "Loading departments...", Toast.LENGTH_SHORT).show()
            return
        }

        val selectedDepts = viewModel.selectedDepartments.value ?: emptySet()
        val checkedItems = departments.map { selectedDepts.contains(it) }.toBooleanArray()

        AlertDialog.Builder(this)
            .setTitle("Filter by Department")
            .setMultiChoiceItems(departments.toTypedArray(), checkedItems) { _, which, isChecked ->
                checkedItems[which] = isChecked
            }
            .setPositiveButton("Apply") { _, _ ->
                val newSelection = mutableSetOf<String>()
                checkedItems.forEachIndexed { index, isChecked ->
                    if (isChecked) newSelection.add(departments[index])
                }
                viewModel.setSelectedDepartments(newSelection)
            }
            .setNegativeButton("Clear Filter") { _, _ ->
                viewModel.setSelectedDepartments(emptySet())
            }
            .setNeutralButton("Cancel", null)
            .show()
    }

    private fun updateTagCount(count: Int) {
        binding.tvTagCount.text = count.toString()
    }

    private fun updateRFIDStatusUI(state: ReaderState) {
        val color = when (state) {
            ReaderState.CONNECTED  -> R.color.status_green
            ReaderState.IDLE       -> R.color.status_red
            ReaderState.CONNECTING -> R.color.status_orange
            ReaderState.LOST       -> R.color.status_orange
        }
        binding.ivStatusIndicator.setColorFilter(ContextCompat.getColor(this, color))
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_simulate -> {
                showSimulateDialog()
                true
            }
            R.id.action_drawer_scan -> {
                startActivity(Intent(this, DrawerScanActivity::class.java))
                true
            }
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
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

    override fun onTagClick(tag: ScannedTag) {
        val dialogBinding = DialogTagDetailBinding.inflate(layoutInflater)
        val tool = tag.toolInfo
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        dialogBinding.tvDetailEpc.text = tag.epc
        dialogBinding.tvDetailRssi.text = "${tag.rssi} dBm"
        dialogBinding.tvDetailAntenna.text = "${tag.antenna}"
        dialogBinding.tvDetailTimestamp.text = sdf.format(Date(tag.timestamp))

        if (tool != null) {
            dialogBinding.tvDetailToolName.text = tool.toolName
            dialogBinding.tvDetailToolName.setTextColor(
                ContextCompat.getColor(this, R.color.primary_blue)
            )
            dialogBinding.tvDetailControlNo.text = tool.toolCode
            dialogBinding.tvDetailType.text = tool.type?.takeIf { it.isNotEmpty() } ?: "—"
            dialogBinding.tvDetailColour.text = tool.colour?.takeIf { it.isNotEmpty() } ?: "—"
            dialogBinding.tvDetailLocation.text = tool.location.takeIf { it.isNotEmpty() } ?: "—"
            dialogBinding.tvDetailDepartment.text = tool.department?.takeIf { it.isNotEmpty() } ?: "—"
            dialogBinding.tvDetailCategory.text = tool.category.takeIf { it.isNotEmpty() } ?: "—"

            if (tool.status.isNotEmpty()) {
                dialogBinding.tvDetailStatus.text = tool.status
                dialogBinding.tvDetailStatus.visibility = View.VISIBLE
            }
            dialogBinding.layoutToolDetails.visibility = View.VISIBLE
        } else {
            val label = if (tag.lookupDone) "Unregistered Tag" else "Checking..."
            val color = if (tag.lookupDone) R.color.status_orange else R.color.text_secondary
            dialogBinding.tvDetailToolName.text = label
            dialogBinding.tvDetailToolName.setTextColor(ContextCompat.getColor(this, color))
            dialogBinding.layoutToolDetails.visibility = View.GONE
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnDetailClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    override fun onTagRemove(tag: ScannedTag) {
        viewModel.removeTag(tag.epc)
    }
}
