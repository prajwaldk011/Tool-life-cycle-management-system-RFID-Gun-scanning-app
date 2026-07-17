package com.rdl.toollifecycle.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.rdl.toollifecycle.R
import com.rdl.toollifecycle.databinding.ActivityHomeBinding
import com.rdl.toollifecycle.utils.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHomeBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.cardScannedTags.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }

        binding.cardToolSearch.setOnClickListener {
            startActivity(Intent(this, ToolSearchActivity::class.java))
        }

        binding.cardLiveScanSession.setOnClickListener {
            startActivity(Intent(this, LiveScanSessionActivity::class.java))
        }

        binding.cardRfidExclusion.setOnClickListener {
            startActivity(Intent(this, RfidExclusionActivity::class.java))
        }

        binding.cardAuditing.setOnClickListener {
            startActivity(Intent(this, AuditingActivity::class.java))
        }

        binding.cardServerSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        binding.ivStatusIndicator.setColorFilter(
            ContextCompat.getColor(this, R.color.status_grey)
        )
        updateServerCard()
        checkServerConnection()
    }

    private fun updateServerCard() {
        val ip = AppPreferences.getServerIp(this)
        val port = AppPreferences.getServerPort(this)
        binding.tvServerAddress.text = "$ip:$port"
        binding.tvServerStatusLabel.text = "Checking connection..."
        binding.ivServerStatus.setColorFilter(ContextCompat.getColor(this, R.color.status_orange))
    }

    private fun checkServerConnection() {
        val ip = AppPreferences.getServerIp(this)
        val port = AppPreferences.getServerPort(this).toIntOrNull() ?: return

        lifecycleScope.launch {
            val reachable = withContext(Dispatchers.IO) {
                try {
                    val socket = java.net.Socket()
                    socket.connect(java.net.InetSocketAddress(ip, port), 3000)
                    socket.close()
                    true
                } catch (e: Exception) { false }
            }
            if (reachable) {
                binding.ivServerStatus.setColorFilter(ContextCompat.getColor(this@HomeActivity, R.color.status_green))
                binding.tvServerStatusLabel.text = "Server reachable"
            } else {
                binding.ivServerStatus.setColorFilter(ContextCompat.getColor(this@HomeActivity, R.color.status_red))
                binding.tvServerStatusLabel.text = "Server unreachable — tap to configure"
            }
        }
    }
}
