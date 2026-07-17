package com.rdl.toollifecycle.viewmodel

import android.app.Application
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.rdl.toollifecycle.api.ApiResult
import com.rdl.toollifecycle.api.RetrofitClient
import com.rdl.toollifecycle.api.safeRawApiCall
import com.rdl.toollifecycle.models.RfidScanRequest
import com.rdl.toollifecycle.models.ScanSettings
import com.rdl.toollifecycle.models.ScannedTag
import com.rdl.toollifecycle.models.SyncStatus
import com.rdl.toollifecycle.rfid.DrawerRFIDHandler
import com.rdl.toollifecycle.rfid.ReaderState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

class DrawerScanViewModel(application: Application) : AndroidViewModel(application) {

    private val apiService get() = RetrofitClient.getApiService(getApplication())

    private val _settings = MutableLiveData(ScanSettings())
    val settings: LiveData<ScanSettings> = _settings

    private val tagMap = LinkedHashMap<String, ScannedTag>()
    private val excludedEpcs = mutableSetOf<String>()
    private val _scannedTags = MutableLiveData<List<ScannedTag>>(emptyList())
    val scannedTags: LiveData<List<ScannedTag>> = _scannedTags

    private val _rfidStatus = MutableLiveData<ReaderState>(ReaderState.IDLE)
    val rfidStatus: LiveData<ReaderState> = _rfidStatus

    private val _isScanning = MutableLiveData(false)
    val isScanning: LiveData<Boolean> = _isScanning

    private val _isSubmitting = MutableLiveData(false)
    val isSubmitting: LiveData<Boolean> = _isSubmitting

    private val _toastMessage = MutableLiveData<String>()
    val toastMessage: LiveData<String> = _toastMessage

    private val toneGenerator by lazy {
        try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) } catch (e: Exception) { null }
    }

    val rfidHandler = DrawerRFIDHandler(application).apply {
        eventListener = object : DrawerRFIDHandler.DrawerRFIDEventListener {
            override fun onStateChanged(state: ReaderState) {
                _rfidStatus.postValue(state)
                when (state) {
                    ReaderState.CONNECTED -> {
                        // Auto-start inventory after successful connection
                        this@apply.startInventory()
                    }
                    ReaderState.LOST, ReaderState.IDLE -> {
                        _isScanning.postValue(false)
                    }
                    else -> {}
                }
            }
            override fun onTagRead(tag: ScannedTag) = handleTagRead(tag)
            override fun onError(message: String) {
                _toastMessage.postValue(message)
                _isScanning.postValue(false)
            }
        }
    }

    init {
        loadExclusions()
    }

    private fun loadExclusions() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = safeRawApiCall { apiService.getExclusions() }
            if (result is ApiResult.Success) {
                excludedEpcs.clear()
                excludedEpcs.addAll(result.data.data.map { it.rfid_tag })
                Log.d("DrawerScanVM", "Exclusion list loaded: ${excludedEpcs.size} tag(s)")
            }
        }
    }

    fun updateSettings(newSettings: ScanSettings) {
        _settings.value = newSettings
    }

    fun startScan() {
        val s = _settings.value ?: ScanSettings()
        if (s.drawerId.isBlank()) {
            _toastMessage.postValue("Please enter a Drawer ID before scanning")
            return
        }
        tagMap.clear()
        _scannedTags.postValue(emptyList())
        _isScanning.postValue(true)
        rfidHandler.connect(s)   // connect() → onStateChanged(CONNECTED) → startInventory()
    }

    fun stopScan() {
        rfidHandler.stopInventory()
        rfidHandler.disconnect()
        _isScanning.postValue(false)
    }

    fun rescan() {
        tagMap.clear()
        _scannedTags.postValue(emptyList())
        rfidHandler.clearSession()
        rfidHandler.startInventory()
    }

    /** Strip all whitespace and uppercase — used as the internal map key */
    private fun normalizeEpc(epc: String) = epc.replace("\\s+".toRegex(), "").uppercase()

    /** Convert raw EPC to DB-stored spaced format: "E280..." → "E2 80 ..." */
    private fun toSpacedEpc(epc: String): String =
        normalizeEpc(epc).chunked(2).joinToString(" ")

    private fun handleTagRead(tag: ScannedTag) {
        val normalizedEpc = normalizeEpc(tag.epc)
        val normalizedTag = if (tag.epc != normalizedEpc) tag.copy(epc = normalizedEpc) else tag
        viewModelScope.launch(Dispatchers.IO) {
            if (tagMap.containsKey(normalizedEpc)) return@launch
            if (excludedEpcs.contains(normalizedEpc)) {
                Log.d("DrawerScanVM", "Tag $normalizedEpc is excluded — skipping")
                return@launch
            }
            playBeep()
            tagMap[normalizedEpc] = normalizedTag
            _scannedTags.postValue(tagMap.values.toList())
            lookupTagInfo(normalizedTag)
        }
    }

    private fun lookupTagInfo(tag: ScannedTag) {
        viewModelScope.launch(Dispatchers.IO) {
            tagMap[tag.epc] = tag.copy(syncStatus = SyncStatus.SYNCING)
            _scannedTags.postValue(tagMap.values.toList())

            // DB stores EPC with spaces — convert before querying
            val spacedEpc = toSpacedEpc(tag.epc)
            val result = safeRawApiCall { apiService.getRfidTag(spacedEpc) }
            val toolInfo = if (result is ApiResult.Success)
                result.data.data?.firstOrNull()?.toTool(tag.epc) else null

            tagMap[tag.epc] = tag.copy(syncStatus = SyncStatus.PENDING, toolInfo = toolInfo)
            _scannedTags.postValue(tagMap.values.toList())
        }
    }

    fun submitScans() {
        if (tagMap.isEmpty()) {
            _toastMessage.postValue("No tags scanned yet")
            return
        }
        val pending = tagMap.values.filter {
            it.syncStatus == SyncStatus.PENDING || it.syncStatus == SyncStatus.FAILED
        }
        if (pending.isEmpty()) {
            _toastMessage.postValue("All ${tagMap.size} tags already submitted")
            return
        }

        _isSubmitting.postValue(true)
        pending.forEach { tag -> tagMap[tag.epc] = tag.copy(syncStatus = SyncStatus.SYNCING) }
        _scannedTags.postValue(tagMap.values.toList())
        viewModelScope.launch(Dispatchers.IO) {
            var successCount = 0
            val deferreds = pending.map { tag ->
                async {
                    val result = safeRawApiCall {
                        apiService.rfidScan(RfidScanRequest(rfidTag = toSpacedEpc(tag.epc)))
                    }
                    when (result) {
                        is ApiResult.Success -> { tag.copy(syncStatus = SyncStatus.SYNCED) }
                        else -> tag.copy(syncStatus = SyncStatus.FAILED)
                    }
                }
            }
            val results = deferreds.awaitAll()
            results.forEach { updated ->
                if (updated.syncStatus == SyncStatus.SYNCED) successCount++
                tagMap[updated.epc] = updated
            }
            _scannedTags.postValue(tagMap.values.toList())
            _toastMessage.postValue("Submitted $successCount / ${pending.size} tags")
            _isSubmitting.postValue(false)
        }
    }

    fun getTagCount(): Int = tagMap.size

    private fun playBeep() {
        try { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 150) }
        catch (e: Exception) { Log.e("DrawerScanVM", "Beep error: ${e.message}") }
    }

    override fun onCleared() {
        super.onCleared()
        rfidHandler.dispose()
    }
}
