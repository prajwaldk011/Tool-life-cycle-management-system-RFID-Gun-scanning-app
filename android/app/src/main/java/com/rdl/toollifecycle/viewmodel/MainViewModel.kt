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
import com.rdl.toollifecycle.models.RfidScanResponse
import com.rdl.toollifecycle.models.ScannedTag
import com.rdl.toollifecycle.models.SyncStatus
import com.rdl.toollifecycle.rfid.RFIDHandler
import com.rdl.toollifecycle.rfid.ReaderState
import com.rdl.toollifecycle.utils.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val apiService get() = RetrofitClient.getApiService(getApplication())

    private val _allScannedTags = MutableLiveData<List<ScannedTag>>(emptyList())
    
    private val _selectedDepartments = MutableLiveData<Set<String>>(emptySet())
    val selectedDepartments: LiveData<Set<String>> = _selectedDepartments

    private val _allDepartments = MutableLiveData<List<String>>(emptyList())
    val allDepartments: LiveData<List<String>> = _allDepartments

    val scannedTags: LiveData<List<ScannedTag>> = androidx.lifecycle.MediatorLiveData<List<ScannedTag>>().apply {
        addSource(_allScannedTags) { tags ->
            value = filterTags(tags, _selectedDepartments.value ?: emptySet())
        }
        addSource(_selectedDepartments) { depts ->
            value = filterTags(_allScannedTags.value ?: emptyList(), depts)
        }
    }

    private val _rfidStatus = MutableLiveData<ReaderState>()
    val rfidStatus: LiveData<ReaderState> = _rfidStatus

    private val _toastMessage = MutableLiveData<String>()
    val toastMessage: LiveData<String> = _toastMessage

    private val _isSubmitting = MutableLiveData<Boolean>(false)
    val isSubmitting: LiveData<Boolean> = _isSubmitting

    private val tagMap = LinkedHashMap<String, ScannedTag>()

    // Cached set of excluded EPCs — loaded at init and refreshed on resume
    private val excludedEpcs = mutableSetOf<String>()

    private val toneGenerator by lazy {
        try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) } catch (e: Exception) { null }
    }

    val rfidHandler = RFIDHandler(application).apply {
        eventListener = object : RFIDHandler.RFIDEventListener {
            override fun onStateChanged(state: ReaderState) {
                _rfidStatus.postValue(state)
            }
            override fun onTagRead(tag: ScannedTag) {
                handleTagRead(tag)
            }
            override fun onError(message: String) {
                _toastMessage.postValue(message)
            }
        }
    }

    init {
        _rfidStatus.value = ReaderState.IDLE
        fetchDepartments()
        refreshExclusions()
    }

    fun refreshExclusions() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = safeRawApiCall { apiService.getExclusions() }
            if (result is ApiResult.Success) {
                excludedEpcs.clear()
                excludedEpcs.addAll(result.data.data.map { it.rfid_tag })
                Log.d("MainViewModel", "Exclusion list loaded: ${excludedEpcs.size} tag(s)")
            }
        }
    }

    private fun fetchDepartments() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = safeRawApiCall { apiService.getDepartments() }
            if (result is ApiResult.Success) {
                _allDepartments.postValue(result.data.data)
            }
        }
    }

    private fun filterTags(tags: List<ScannedTag>, selectedDepts: Set<String>): List<ScannedTag> {
        if (selectedDepts.isEmpty()) return tags
        return tags.filter { tag ->
            val dept = tag.toolInfo?.department
            dept != null && selectedDepts.contains(dept)
        }
    }

    fun setSelectedDepartments(departments: Set<String>) {
        _selectedDepartments.value = departments
    }

    private fun handleTagRead(tag: ScannedTag) {
        viewModelScope.launch(Dispatchers.IO) {
            if (tagMap.containsKey(tag.epc)) return@launch
            if (excludedEpcs.contains(tag.epc)) {
                Log.d("MainViewModel", "Tag ${tag.epc} is excluded — skipping")
                return@launch
            }
            playBeep()
            tagMap[tag.epc] = tag
            _allScannedTags.postValue(tagMap.values.toList())
            lookupTagInfo(tag)
        }
    }

    private fun playBeep() {
        if (!AppPreferences.isBeepEnabled(getApplication())) return
        try { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 150) }
        catch (e: Exception) { Log.e("MainViewModel", "Beep error: ${e.message}") }
    }

    private fun lookupTagInfo(tag: ScannedTag) {
        viewModelScope.launch(Dispatchers.IO) {
            tagMap[tag.epc] = tag.copy(syncStatus = SyncStatus.SYNCING, lookupDone = false)
            _allScannedTags.postValue(tagMap.values.toList())

            // DB stores EPC with spaces — convert before querying
            val spacedEpc = toSpacedEpc(tag.epc)
            val result = safeRawApiCall {
                apiService.getRfidTag(spacedEpc)
            }
            // Only treat as found if name is non-blank (guard against null-name DB records)
            val toolInfo = if (result is ApiResult.Success) {
                result.data.data?.firstOrNull()
                    ?.takeIf { !it.name.isNullOrBlank() }
                    ?.toTool(tag.epc)
            } else null

            tagMap[tag.epc] = tag.copy(
                syncStatus = SyncStatus.PENDING,
                toolInfo = toolInfo,
                lookupDone = true
            )
            _allScannedTags.postValue(tagMap.values.toList())
        }
    }

    fun submitScans() {
        if (tagMap.isEmpty()) {
            _toastMessage.postValue("No tags scanned yet")
            return
        }

        val tagsToSubmit = tagMap.values.filter {
            it.syncStatus == SyncStatus.PENDING || it.syncStatus == SyncStatus.FAILED
        }
        if (tagsToSubmit.isEmpty()) {
            val synced = tagMap.values.count { it.syncStatus == SyncStatus.SYNCED }
            _toastMessage.postValue("All $synced tags already submitted")
            return
        }

        _isSubmitting.postValue(true)
        tagsToSubmit.forEach { tag -> tagMap[tag.epc] = tag.copy(syncStatus = SyncStatus.SYNCING) }
        _allScannedTags.postValue(tagMap.values.toList())
        viewModelScope.launch(Dispatchers.IO) {
            var successCount = 0
            val deferreds = tagsToSubmit.map { tag ->
                async {
                    val result = safeRawApiCall {
                        apiService.rfidScan(RfidScanRequest(rfidTag = toSpacedEpc(tag.epc)))
                    }
                    when (result) {
                        is ApiResult.Success -> {
                            val response: RfidScanResponse = result.data
                            val toolInfo = if (response.status == "REGISTERED")
                                response.data?.firstOrNull()?.toTool(tag.epc) ?: tag.toolInfo
                            else tag.toolInfo
                            tag.copy(syncStatus = SyncStatus.SYNCED, toolInfo = toolInfo)
                        }
                        else -> tag.copy(syncStatus = SyncStatus.FAILED)
                    }
                }
            }
            val results = deferreds.awaitAll()
            results.forEach { updated ->
                if (updated.syncStatus == SyncStatus.SYNCED) successCount++
                tagMap[updated.epc] = updated
            }
            _allScannedTags.postValue(tagMap.values.toList())
            _toastMessage.postValue("Submitted $successCount / ${tagsToSubmit.size} tags")
            _isSubmitting.postValue(false)
        }
    }

    /** Strip all whitespace and uppercase — used as the internal map key */
    private fun normalizeEpc(epc: String) = epc.replace("\\s+".toRegex(), "").uppercase()

    /** Convert raw EPC to DB-stored spaced format: "E280..." → "E2 80 ..." */
    private fun toSpacedEpc(epc: String): String =
        normalizeEpc(epc).chunked(2).joinToString(" ")

    fun removeTag(epc: String) {
        tagMap.remove(epc)
        _allScannedTags.value = tagMap.values.toList()
    }

    fun clearTags() {
        tagMap.clear()
        _allScannedTags.value = emptyList()
    }

    fun simulateTagRead(epc: String) {
        val filter = AppPreferences.getEpcFilter(getApplication())
        val cleanEpc = epc.uppercase().trim()
        
        if (filter.isNotEmpty() && !cleanEpc.startsWith(filter.uppercase())) {
            Log.d("MainViewModel", "Simulated tag $cleanEpc filtered out (filter=$filter)")
            return
        }
        
        val tag = ScannedTag(epc = cleanEpc, rssi = -55, antenna = 1)
        handleTagRead(tag)
    }

    fun getTagCount(): Int = tagMap.size

    override fun onCleared() {
        super.onCleared()
        rfidHandler.dispose()
    }
}
