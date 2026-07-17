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
import com.rdl.toollifecycle.models.AuditCheckRequest
import com.rdl.toollifecycle.models.AuditTagItem
import com.rdl.toollifecycle.models.ScannedTag
import com.rdl.toollifecycle.rfid.RFIDHandler
import com.rdl.toollifecycle.rfid.ReaderState
import com.rdl.toollifecycle.utils.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AuditingViewModel(application: Application) : AndroidViewModel(application) {

    private val apiService get() = RetrofitClient.getApiService(getApplication())

    private val _auditItems = MutableLiveData<List<AuditTagItem>>(emptyList())
    val auditItems: LiveData<List<AuditTagItem>> = _auditItems

    private val _rfidStatus = MutableLiveData<ReaderState>()
    val rfidStatus: LiveData<ReaderState> = _rfidStatus

    private val _toastMessage = MutableLiveData<String>()
    val toastMessage: LiveData<String> = _toastMessage

    private val scannedEpcs = mutableSetOf<String>()
    private val itemMap = LinkedHashMap<String, AuditTagItem>()

    private val toneGenerator by lazy {
        try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) } catch (e: Exception) { null }
    }

    val rfidHandler = RFIDHandler(application).apply {
        eventListener = object : RFIDHandler.RFIDEventListener {
            override fun onStateChanged(state: ReaderState) {
                _rfidStatus.postValue(state)
            }
            override fun onTagRead(tag: ScannedTag) {
                handleTagRead(tag.epc)
            }
            override fun onError(message: String) {
                _toastMessage.postValue(message)
            }
        }
    }

    init {
        _rfidStatus.value = ReaderState.IDLE
    }

    private fun handleTagRead(epc: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (scannedEpcs.contains(epc)) return@launch
            scannedEpcs.add(epc)
            playBeep()

            itemMap[epc] = AuditTagItem(epc = epc, state = AuditTagItem.State.CHECKING)
            _auditItems.postValue(itemMap.values.toList())

            val result = safeRawApiCall {
                apiService.auditCheck(AuditCheckRequest(rfidTag = epc))
            }

            val item = when (result) {
                is ApiResult.Success -> {
                    val r = result.data
                    AuditTagItem(
                        epc               = epc,
                        controlNo         = r.controlNo,
                        instrumentName    = r.instrumentName,
                        department        = r.department,
                        cycleName         = r.cycleName,
                        linkStatus        = r.linkStatus,
                        isCalibrated      = r.isCalibrated ?: "NO",
                        calibrationStatus = r.calibrationStatus,
                        dueDate           = r.dueDate,
                        calibratedDate    = r.calibratedDate,
                        state             = when {
                            r.status == "NOT_REGISTERED" -> AuditTagItem.State.NOT_REGISTERED
                            r.isCalibrated == "YES"      -> AuditTagItem.State.CALIBRATED
                            else                         -> AuditTagItem.State.NOT_CALIBRATED
                        }
                    )
                }
                else -> {
                    Log.e("AuditingViewModel", "audit-check failed for $epc")
                    AuditTagItem(epc = epc, state = AuditTagItem.State.ERROR)
                }
            }

            itemMap[epc] = item
            _auditItems.postValue(itemMap.values.toList())
        }
    }

    fun simulateTagRead(epc: String) {
        handleTagRead(epc.uppercase().trim())
    }

    fun clearResults() {
        scannedEpcs.clear()
        itemMap.clear()
        _auditItems.value = emptyList()
    }

    private fun playBeep() {
        if (!AppPreferences.isBeepEnabled(getApplication())) return
        try { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 150) }
        catch (e: Exception) { Log.e("AuditingViewModel", "Beep error: ${e.message}") }
    }

    override fun onCleared() {
        super.onCleared()
        rfidHandler.dispose()
    }
}
