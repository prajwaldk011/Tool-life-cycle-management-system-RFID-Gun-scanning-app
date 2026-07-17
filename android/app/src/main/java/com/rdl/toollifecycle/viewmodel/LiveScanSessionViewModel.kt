package com.rdl.toollifecycle.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.rdl.toollifecycle.api.AddSessionTagRequest
import com.rdl.toollifecycle.api.ApiResult
import com.rdl.toollifecycle.api.RetrofitClient
import com.rdl.toollifecycle.api.SessionTagItem
import com.rdl.toollifecycle.api.safeRawApiCall
import com.rdl.toollifecycle.models.ScannedTag
import com.rdl.toollifecycle.rfid.RFIDHandler
import com.rdl.toollifecycle.rfid.ReaderState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LiveScanSessionViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "LiveScanSessionVM"
        private val TIME_FMT = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    }

    private val apiService get() = RetrofitClient.getApiService(getApplication())

    // ─── RFID Handler ──────────────────────────────────────────────────────

    val rfidHandler = RFIDHandler(application).apply {
        eventListener = object : RFIDHandler.RFIDEventListener {
            override fun onStateChanged(state: ReaderState) {
                _rfidState.postValue(state)
            }
            override fun onTagRead(tag: ScannedTag) {
                handleTagRead(tag)
            }
            override fun onError(message: String) {
                Log.e(TAG, "RFID error: $message")
                _errorMessage.postValue(message)
            }
        }
    }

    // ─── LiveData ──────────────────────────────────────────────────────────

    private val _rfidState = MutableLiveData<ReaderState>()
    val rfidState: LiveData<ReaderState> = _rfidState

    private val _tags = MutableLiveData<List<SessionTagItem>>(emptyList())
    val tags: LiveData<List<SessionTagItem>> = _tags

    private val _tagCount = MutableLiveData(0)
    val tagCount: LiveData<Int> = _tagCount

    private val _sessionActive = MutableLiveData(false)
    val sessionActive: LiveData<Boolean> = _sessionActive

    private val _errorMessage = MutableLiveData<String>()
    val errorMessage: LiveData<String> = _errorMessage

    // ─── Internal state ────────────────────────────────────────────────────

    private val tagSet = mutableSetOf<String>()
    private val excludedEpcs = mutableSetOf<String>()
    private var sessionId: String? = null

    init {
        loadExclusions()
    }

    private fun loadExclusions() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = safeRawApiCall { apiService.getExclusions() }
            if (result is ApiResult.Success) {
                excludedEpcs.clear()
                excludedEpcs.addAll(result.data.data.map { it.rfid_tag })
                Log.d(TAG, "Exclusion list loaded: ${excludedEpcs.size} tag(s)")
            }
        }
    }

    // ─── Session lifecycle ─────────────────────────────────────────────────

    fun startSession() {
        rfidHandler.init()
        rfidHandler.connect()

        viewModelScope.launch {
            try {
                val resp = apiService.startScanSession(mapOf("session_name" to "Mobile RFID Scan"))
                if (resp.isSuccessful) {
                    sessionId = resp.body()?.session?.session_id
                    Log.d(TAG, "Session started: $sessionId")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not start backend session: ${e.message}")
            }
            _sessionActive.postValue(true)
        }
    }

    fun endSession() {
        rfidHandler.disconnect()
        _sessionActive.postValue(false)

        viewModelScope.launch {
            try {
                apiService.endScanSession()
                Log.d(TAG, "Session ended on backend")
            } catch (e: Exception) {
                Log.w(TAG, "Could not end backend session: ${e.message}")
            }
        }
    }

    fun simulateTagRead(epc: String) {
        val cleanEpc = epc.uppercase().trim()
        if (cleanEpc.isEmpty()) return
        handleTagRead(ScannedTag(epc = cleanEpc, rssi = -55, antenna = 1))
    }

    fun clearTags() {
        tagSet.clear()
        _tags.postValue(emptyList())
        _tagCount.postValue(0)
    }

    // ─── Tag handling ──────────────────────────────────────────────────────

    private fun handleTagRead(tag: ScannedTag) {
        viewModelScope.launch(Dispatchers.IO) {
            val epc = tag.epc.uppercase().trim()
            if (excludedEpcs.contains(epc)) {
                Log.d(TAG, "Tag $epc is excluded — skipping")
                return@launch
            }
            if (!tagSet.add(epc)) return@launch   // duplicate — already in set

            val entry = SessionTagItem(
                rfid_tag = epc,
                scanned_at = TIME_FMT.format(Date())
            )

            val updated = (_tags.value ?: emptyList()).toMutableList().also { it.add(0, entry) }
            _tags.postValue(updated)
            _tagCount.postValue(updated.size)

            try {
                apiService.addSessionTag(AddSessionTagRequest(rfid_tag = epc))
            } catch (e: Exception) {
                Log.w(TAG, "Tag upload failed: ${e.message}")
            }
        }
    }

    // ─── Cleanup ───────────────────────────────────────────────────────────

    override fun onCleared() {
        super.onCleared()
        rfidHandler.dispose()
    }
}
