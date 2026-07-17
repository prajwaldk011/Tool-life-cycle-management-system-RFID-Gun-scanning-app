package com.rdl.toollifecycle.ui

import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.rdl.toollifecycle.R
import com.rdl.toollifecycle.databinding.ActivitySettingsBinding
import com.rdl.toollifecycle.utils.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            title = "Server Settings"
        }

        loadCurrentSettings()

        binding.btnTestConnection.setOnClickListener {
            testConnection()
        }

        binding.btnSave.setOnClickListener {
            saveSettings()
        }

        binding.btnReset.setOnClickListener {
            binding.etServerIp.setText(AppPreferences.DEFAULT_IP)
            binding.etServerPort.setText(AppPreferences.DEFAULT_PORT)
            hideConnectionStatus()
        }

        setupScanSettingsControls()

        binding.btnSaveScanSettings.setOnClickListener {
            saveScanSettings()
        }

        displayDeviceIp()
        binding.btnRefreshIp.setOnClickListener {
            displayDeviceIp(true)
        }
    }

    private fun displayDeviceIp(showFeedback: Boolean = false) {
        if (showFeedback) {
            binding.tvDeviceIp.text = "Refreshing..."
        }
        lifecycleScope.launch {
            if (showFeedback) {
                withContext(Dispatchers.IO) { Thread.sleep(300) } // Small delay so user sees "Refreshing..."
            }
            val ip = withContext(Dispatchers.IO) { getDeviceIpAddress() }
            binding.tvDeviceIp.text = ip
            if (showFeedback) {
                Toast.makeText(this@SettingsActivity, "IP Address Refreshed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun getDeviceIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "Not connected"
            var wlanIp: String? = null
            var otherIp: String? = null

            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (addr in intf.inetAddresses) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (intf.name.contains("wlan") || intf.name.contains("eth")) {
                            wlanIp = ip
                        } else if (otherIp == null) {
                            otherIp = ip
                        }
                    }
                }
            }
            return wlanIp ?: otherIp ?: "Not connected"
        } catch (e: Exception) {
            return "Unavailable"
        }
    }

    private fun setupScanSettingsControls() {
        binding.seekBarRfPower.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvRfPowerLabel.text = AppPreferences.RF_POWER_LABELS[progress]
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun loadCurrentSettings() {
        binding.etServerIp.setText(AppPreferences.getServerIp(this))
        binding.etServerPort.setText(AppPreferences.getServerPort(this))

        // Load scan settings
        val powerLevel = AppPreferences.getRfPowerLevel(this)
        binding.seekBarRfPower.progress = powerLevel - 1
        binding.tvRfPowerLabel.text = AppPreferences.RF_POWER_LABELS[powerLevel - 1]

        binding.switchBeep.isChecked = AppPreferences.isBeepEnabled(this)
        binding.etEpcFilter.setText(AppPreferences.getEpcFilter(this))
    }

    private fun saveScanSettings() {
        val powerLevel = binding.seekBarRfPower.progress + 1
        val beepEnabled = binding.switchBeep.isChecked
        val epcFilter = binding.etEpcFilter.text.toString().trim()
        // Keep session as is (0/S0) since we removed the UI
        val currentSession = AppPreferences.getSessionIndex(this)
        AppPreferences.saveScanSettings(this, powerLevel, currentSession, beepEnabled, epcFilter)
        Toast.makeText(this, "Scan settings saved.", Toast.LENGTH_SHORT).show()
    }

    private fun testConnection() {
        val ip = binding.etServerIp.text.toString().trim()
        val port = binding.etServerPort.text.toString().trim()

        if (ip.isEmpty()) {
            binding.tilServerIp.error = "Enter server IP first"
            return
        }
        if (port.isEmpty()) {
            binding.tilServerPort.error = "Enter port first"
            return
        }
        binding.tilServerIp.error = null
        binding.tilServerPort.error = null

        showTestingState()

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val socket = java.net.Socket()
                    socket.connect(java.net.InetSocketAddress(ip, port.toInt()), 5000)
                    socket.close()
                    Pair(true, "")
                } catch (e: Exception) {
                    Pair(false, e.message ?: "Unknown error")
                }
            }

            if (result.first) {
                showConnectionSuccess(ip, port)
            } else {
                showConnectionFailed(ip, port, result.second)
            }
        }
    }

    private fun showTestingState() {
        binding.cardConnectionStatus.visibility = View.VISIBLE
        binding.progressTestConnection.visibility = View.VISIBLE
        binding.ivConnectionStatus.visibility = View.GONE
        binding.cardConnectionStatus.setCardBackgroundColor(
            ContextCompat.getColor(this, android.R.color.white)
        )
        binding.tvConnectionStatusTitle.text = "Testing connection..."
        binding.tvConnectionStatusTitle.setTextColor(
            ContextCompat.getColor(this, R.color.text_secondary)
        )
        binding.tvConnectionStatusDetail.text = "Connecting to server, please wait"
        binding.tvConnectionStatusDetail.setTextColor(
            ContextCompat.getColor(this, R.color.text_secondary)
        )
    }

    private fun showConnectionSuccess(ip: String, port: String) {
        binding.progressTestConnection.visibility = View.GONE
        binding.ivConnectionStatus.visibility = View.VISIBLE
        binding.ivConnectionStatus.setImageResource(android.R.drawable.ic_dialog_email)
        binding.cardConnectionStatus.setCardBackgroundColor(
            ContextCompat.getColor(this, R.color.status_green).let {
                android.graphics.Color.argb(30, android.graphics.Color.red(it),
                    android.graphics.Color.green(it), android.graphics.Color.blue(it))
            }
        )
        binding.ivConnectionStatus.setColorFilter(
            ContextCompat.getColor(this, R.color.status_green)
        )
        binding.tvConnectionStatusTitle.text = "Connected successfully"
        binding.tvConnectionStatusTitle.setTextColor(
            ContextCompat.getColor(this, R.color.status_green)
        )
        binding.tvConnectionStatusDetail.text = "Server is reachable at http://$ip:$port/api/"
        binding.tvConnectionStatusDetail.setTextColor(
            ContextCompat.getColor(this, R.color.text_secondary)
        )
    }

    private fun showConnectionFailed(ip: String, port: String, reason: String = "") {
        binding.progressTestConnection.visibility = View.GONE
        binding.ivConnectionStatus.visibility = View.VISIBLE
        binding.ivConnectionStatus.setImageResource(android.R.drawable.ic_dialog_alert)
        binding.cardConnectionStatus.setCardBackgroundColor(
            ContextCompat.getColor(this, R.color.status_red).let {
                android.graphics.Color.argb(30, android.graphics.Color.red(it),
                    android.graphics.Color.green(it), android.graphics.Color.blue(it))
            }
        )
        binding.ivConnectionStatus.setColorFilter(
            ContextCompat.getColor(this, R.color.status_red)
        )
        binding.tvConnectionStatusTitle.text = "Connection failed"
        binding.tvConnectionStatusTitle.setTextColor(
            ContextCompat.getColor(this, R.color.status_red)
        )
        val detail = if (reason.isNotEmpty()) "Error: $reason" else "Check IP, port and WiFi"
        binding.tvConnectionStatusDetail.text = "Cannot reach http://$ip:$port/health\n$detail"
        binding.tvConnectionStatusDetail.setTextColor(
            ContextCompat.getColor(this, R.color.text_secondary)
        )
    }

    private fun hideConnectionStatus() {
        binding.cardConnectionStatus.visibility = View.GONE
    }

    private fun saveSettings() {
        val ip = binding.etServerIp.text.toString().trim()
        val port = binding.etServerPort.text.toString().trim()

        if (ip.isEmpty()) {
            binding.tilServerIp.error = "Server IP is required"
            return
        }
        if (port.isEmpty()) {
            binding.tilServerPort.error = "Port is required"
            return
        }

        binding.tilServerIp.error = null
        binding.tilServerPort.error = null

        AppPreferences.saveServerConfig(this, ip, port)
        Toast.makeText(this, "Saved: http://$ip:$port/api/", Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }
}
