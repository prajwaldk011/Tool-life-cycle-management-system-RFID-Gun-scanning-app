package com.rdl.toollifecycle.ui

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.slider.Slider
import com.rdl.toollifecycle.R
import com.rdl.toollifecycle.adapters.DrawerTagAdapter
import com.rdl.toollifecycle.databinding.ActivityDrawerScanBinding
import com.rdl.toollifecycle.models.ScanMode
import com.rdl.toollifecycle.models.ScanSettings
import com.rdl.toollifecycle.rfid.ReaderState
import com.rdl.toollifecycle.viewmodel.DrawerScanViewModel

class DrawerScanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDrawerScanBinding
    private val viewModel: DrawerScanViewModel by viewModels()
    private lateinit var tagAdapter: DrawerTagAdapter

    private var settingsExpanded = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDrawerScanBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.drawerToolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowTitleEnabled(false)

        setupRecyclerView()
        setupSettingsPanel()
        setupClickListeners()
        setupObservers()

        viewModel.rfidHandler.init()
    }

    override fun onDestroy() {
        super.onDestroy()
        // dispose() is handled by DrawerScanViewModel.onCleared() — do not call it here
        // to avoid double-dispose / RejectedExecutionException crash.
    }

    // ─── RecyclerView ────────────────────────────────────────────────────────

    private fun setupRecyclerView() {
        tagAdapter = DrawerTagAdapter()
        binding.recyclerDrawerTags.apply {
            layoutManager = LinearLayoutManager(this@DrawerScanActivity)
            adapter = tagAdapter
            setHasFixedSize(false)
        }
    }

    // ─── Settings Panel ──────────────────────────────────────────────────────

    private fun setupSettingsPanel() {
        // RF Power slider → label
        binding.sliderRfPower.addOnChangeListener { _, value, _ ->
            binding.tvRfPowerValue.text = "${value.toInt()} dBm"
        }

        // RSSI threshold slider → label + filter info text
        binding.sliderRssiThreshold.addOnChangeListener { _, value, _ ->
            binding.tvRssiThresholdValue.text = "${value.toInt()} dBm"
            binding.tvRssiFilterInfo.text = "RSSI ≥ ${value.toInt()} dBm"
        }

        // Collapse / Expand settings body
        binding.ivSettingsToggle.setOnClickListener {
            settingsExpanded = !settingsExpanded
            binding.layoutSettingsBody.visibility =
                if (settingsExpanded) View.VISIBLE else View.GONE
            binding.ivSettingsToggle.setImageResource(
                if (settingsExpanded) android.R.drawable.arrow_up_float
                else android.R.drawable.arrow_down_float
            )
        }
    }

    /** Read current values from the settings panel and build a ScanSettings object */
    private fun buildSettingsFromUI(): ScanSettings {
        val drawerId = binding.etDrawerId.text?.toString()?.trim() ?: ""
        val rfPower = binding.sliderRfPower.value.toInt()
        val rssiThreshold = binding.sliderRssiThreshold.value.toInt()
        val scanMode = if (binding.rbContinuous.isChecked) ScanMode.CONTINUOUS else ScanMode.SINGLE
        return ScanSettings(
            rfPower = rfPower,
            rssiThreshold = rssiThreshold,
            drawerId = drawerId,
            scanMode = scanMode
        )
    }

    // ─── Click Listeners ─────────────────────────────────────────────────────

    private fun setupClickListeners() {
        binding.btnStartStopScan.setOnClickListener {
            if (viewModel.isScanning.value == true) {
                viewModel.stopScan()
            } else {
                viewModel.updateSettings(buildSettingsFromUI())
                viewModel.startScan()
            }
        }

        binding.btnDrawerSubmit.setOnClickListener {
            viewModel.submitScans()
        }
    }

    // ─── Observers ───────────────────────────────────────────────────────────

    private fun setupObservers() {
        viewModel.scannedTags.observe(this) { tags ->
            tagAdapter.submitList(tags.toList())
            binding.tvDrawerTagCount.text = tags.size.toString()
            binding.drawerEmptyState.visibility =
                if (tags.isEmpty()) View.VISIBLE else View.GONE
            binding.recyclerDrawerTags.visibility =
                if (tags.isEmpty()) View.GONE else View.VISIBLE
        }

        viewModel.rfidStatus.observe(this) { state ->
            val color = when (state) {
                ReaderState.CONNECTED  -> R.color.status_green
                ReaderState.IDLE       -> R.color.status_red
                ReaderState.CONNECTING -> R.color.status_orange
                ReaderState.LOST       -> R.color.status_orange
            }
            binding.ivDrawerStatusDot.setColorFilter(ContextCompat.getColor(this, color))
        }

        viewModel.isScanning.observe(this) { scanning ->
            if (scanning) {
                binding.btnStartStopScan.text = "STOP SCAN"
                binding.btnStartStopScan.backgroundTintList =
                    ContextCompat.getColorStateList(this, R.color.status_red)
                // Lock settings while scanning
                setSettingsEnabled(false)
            } else {
                binding.btnStartStopScan.text = "START SCAN"
                binding.btnStartStopScan.backgroundTintList =
                    ContextCompat.getColorStateList(this, R.color.status_green)
                setSettingsEnabled(true)
            }
        }

        viewModel.isSubmitting.observe(this) { submitting ->
            binding.btnDrawerSubmit.isEnabled = !submitting
            binding.btnDrawerSubmit.text = if (submitting) "SUBMITTING..." else "SUBMIT"
        }

        viewModel.toastMessage.observe(this) { msg ->
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    /** Disable / enable settings inputs during an active scan */
    private fun setSettingsEnabled(enabled: Boolean) {
        binding.etDrawerId.isEnabled = enabled
        binding.sliderRfPower.isEnabled = enabled
        binding.sliderRssiThreshold.isEnabled = enabled
        binding.rbContinuous.isEnabled = enabled
        binding.rbSingle.isEnabled = enabled
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
