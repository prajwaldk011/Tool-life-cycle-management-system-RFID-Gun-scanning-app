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
import com.rdl.toollifecycle.api.ExclusionSaveRequest
import com.rdl.toollifecycle.api.RetrofitClient
import com.rdl.toollifecycle.api.safeRawApiCall
import com.rdl.toollifecycle.models.ExclusionTagItem
import com.rdl.toollifecycle.models.ScannedTag
import com.rdl.toollifecycle.rfid.RFIDHandler
import com.rdl.toollifecycle.rfid.ReaderState
import com.rdl.toollifecycle.utils.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class RfidExclusionViewModel(application: Application) : AndroidViewModel(application) {

    private val apiService get() = RetrofitClient.getApiService(getApplication())

    private val _items = MutableLiveData<List<ExclusionTagItem>>(emptyList())
    val items: LiveData<List<ExclusionTagItem>> = _items

    private val _rfidStatus = MutableLiveData<ReaderState>()
    val rfidStatus: LiveData<ReaderState> = _rfidStatus

    private val _toastMessage = MutableLiveData<String>()
    val toastMessage: LiveData<String> = _toastMessage

    private val _isSaving = MutableLiveData(false)
    val isSaving: LiveData<Boolean> = _isSaving

    // EPC → item, insertion-ordered for stable list display
    private val itemMap = LinkedHashMap<String, ExclusionTagItem>()

    // EPCs currently persisted in the exclusion table — used to pre-populate checked state
    private val persistedExclusions = mutableSetOf<String>()

    val rfidHandler = RFIDHandler(application).apply {
        eventListener = object : RFIDHandler.RFIDEventListener {
            override fun onStateChanged(state: ReaderState) { _rfidStatus.postValue(state) }
            override fun onTagRead(tag: ScannedTag) { handleTagRead(tag) }
            override fun onError(message: String) { _toastMessage.postValue(message) }
        }
    }

    init {
        _rfidStatus.value = ReaderState.IDLE
        loadPersistedExclusions()
    }

    private fun loadPersistedExclusions() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = safeRawApiCall { apiService.getExclusions() }
            if (result is ApiResult.Success) {
                persistedExclusions.clear()
                persistedExclusions.addAll(result.data.data.map { it.rfid_tag })
            }
        }
    }

    private fun handleTagRead(tag: ScannedTag) {
        if (itemMap.containsKey(tag.epc)) return
        playBeep()
        // All scanned tags start CHECKED (excluded) by default.
        // User must uncheck a tag to keep/allow it.
        itemMap[tag.epc] = ExclusionTagItem(epc = tag.epc, isChecked = true)
        _items.postValue(itemMap.values.toList())
    }

    fun toggleCheck(epc: String, isChecked: Boolean) {
        val item = itemMap[epc] ?: return
        itemMap[epc] = item.copy(isChecked = isChecked)
        _items.postValue(itemMap.values.toList())
    }

    fun saveExclusions() {
        val newExcluded = itemMap.values.filter { it.isChecked }.map { it.epc }.toSet()
        _isSaving.postValue(true)
        viewModelScope.launch(Dispatchers.IO) {
            // Fetch whatever is already in the DB so we never lose previous exclusions
            val fetchResult = safeRawApiCall { apiService.getExclusions() }
            val alreadyExcluded = if (fetchResult is ApiResult.Success)
                fetchResult.data.data.map { it.rfid_tag }.toSet()
            else
                persistedExclusions.toSet()

            // Merge: all previously excluded + newly checked in this session
            val mergedEpcs = (alreadyExcluded + newExcluded).toList()

            val saveResult = safeRawApiCall {
                apiService.saveExclusions(ExclusionSaveRequest(rfid_tags = mergedEpcs))
            }
            when (saveResult) {
                is ApiResult.Success -> {
                    persistedExclusions.clear()
                    persistedExclusions.addAll(mergedEpcs)
                    _toastMessage.postValue("Saved — ${mergedEpcs.size} total tag(s) excluded")
                }
                else -> _toastMessage.postValue("Failed to save exclusion list. Check server connection.")
            }
            _isSaving.postValue(false)
        }
    }

    fun simulateTagRead(epc: String) {
        val cleanEpc = epc.uppercase().trim()
        val filter = AppPreferences.getEpcFilter(getApplication())
        if (filter.isNotEmpty() && !cleanEpc.startsWith(filter.uppercase())) return
        handleTagRead(ScannedTag(epc = cleanEpc, rssi = -55, antenna = 1))
    }

    fun clearItems() {
        itemMap.clear()
        _items.value = emptyList()
    }

    val excludedCount get() = itemMap.values.count { it.isChecked }   // checked = excluded
    val keptCount get() = itemMap.values.count { !it.isChecked }       // unchecked = kept

    private fun playBeep() {
        if (!AppPreferences.isBeepEnabled(getApplication())) return
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        } catch (e: Exception) {
            Log.e("ExclusionVM", "Beep error: ${e.message}")
        }
    }

    override fun onCleared() {
        super.onCleared()
        rfidHandler.dispose()
    }
}
