package com.rdl.toollifecycle.ui

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.rdl.toollifecycle.api.ApiResult
import com.rdl.toollifecycle.api.RfidLookupResponse
import com.rdl.toollifecycle.api.RetrofitClient
import com.rdl.toollifecycle.api.safeRawApiCall
import com.rdl.toollifecycle.databinding.ActivityToolDetailBinding
import kotlinx.coroutines.launch

class ToolDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityToolDetailBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityToolDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Tag Details"

        val epc = intent.getStringExtra("epc") ?: run { finish(); return }

        loadToolDetails(epc)
    }

    private fun toSpacedEpc(epc: String): String =
        epc.replace("\\s+".toRegex(), "").uppercase().chunked(2).joinToString(" ")

    private fun loadToolDetails(epc: String) {
        binding.progressBar.visibility = View.VISIBLE
        binding.contentLayout.visibility = View.GONE

        val apiService = RetrofitClient.getApiService(this)
        // DB stores EPC with spaces — convert before querying
        val spacedEpc = toSpacedEpc(epc)

        lifecycleScope.launch {
            val result: ApiResult<RfidLookupResponse> = safeRawApiCall {
                apiService.getRfidTag(spacedEpc)
            }
            binding.progressBar.visibility = View.GONE

            when (result) {
                is ApiResult.Success -> {
                    val item = result.data.data?.firstOrNull()
                    binding.tvEpc.text = epc
                    if (item != null) {
                        binding.contentLayout.visibility = View.VISIBLE
                        binding.tvNoData.visibility = View.GONE
                        binding.tvToolName.text = item.name ?: "Unknown"
                        binding.tvToolCode.text = item.controlNo ?: ""
                        binding.tvCategory.text = item.category ?: ""
                        binding.tvStatus.text = item.status ?: "REGISTERED"
                        binding.tvLocation.text = item.department ?: ""
                        binding.tvTotalLife.text = ""
                        binding.tvUsedLife.text = ""
                        binding.tvRemainingLife.text = ""
                        binding.progressBarLife.progress = 0
                        binding.tvLastSeen.text = "N/A"
                    } else {
                        binding.contentLayout.visibility = View.GONE
                        binding.tvNoData.visibility = View.VISIBLE
                        binding.tvNoData.text = "Tag not registered\nEPC: $epc"
                    }
                }
                is ApiResult.Error -> {
                    binding.tvNoData.visibility = View.VISIBLE
                    binding.tvNoData.text = "Tag not registered\nEPC: $epc"
                    Toast.makeText(this@ToolDetailActivity, result.message, Toast.LENGTH_SHORT).show()
                }
                else -> {}
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
