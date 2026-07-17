package com.rdl.toollifecycle.ui

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.rdl.toollifecycle.adapters.ToolAdapter
import com.rdl.toollifecycle.api.ApiResult
import com.rdl.toollifecycle.api.RetrofitClient
import com.rdl.toollifecycle.api.ScanHistoryResponse
import com.rdl.toollifecycle.api.safeRawApiCall
import com.rdl.toollifecycle.databinding.ActivityInventoryBinding
import kotlinx.coroutines.launch

class InventoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityInventoryBinding
    private lateinit var toolAdapter: ToolAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityInventoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Scan History"

        setupRecyclerView()
        loadInventory()
    }

    private fun setupRecyclerView() {
        toolAdapter = ToolAdapter()
        binding.recyclerViewTools.apply {
            layoutManager = LinearLayoutManager(this@InventoryActivity)
            adapter = toolAdapter
        }
    }

    private fun loadInventory() {
        val apiService = RetrofitClient.getApiService(this)
        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result: ApiResult<ScanHistoryResponse> = safeRawApiCall { apiService.getScanHistory(200) }
            binding.progressBar.visibility = View.GONE
            when (result) {
                is ApiResult.Success -> {
                    val tools = result.data.data.map { it.toTool() }
                    toolAdapter.submitList(tools)
                    binding.tvToolCount.text = "${tools.size} recent scans"
                }
                is ApiResult.Error -> {
                    binding.tvError.visibility = View.VISIBLE
                    binding.tvError.text = result.message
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
