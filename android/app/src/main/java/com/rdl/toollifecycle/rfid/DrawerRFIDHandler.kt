package com.rdl.toollifecycle.rfid

import android.content.Context
import android.util.Log
import com.rdl.toollifecycle.models.ScanMode
import com.rdl.toollifecycle.models.ScanSettings
import com.rdl.toollifecycle.models.ScannedTag
import com.zebra.rfid.api3.ENUM_TRANSPORT
import com.zebra.rfid.api3.ENUM_TRIGGER_MODE
import com.zebra.rfid.api3.HANDHELD_TRIGGER_EVENT_TYPE
import com.zebra.rfid.api3.INVENTORY_STATE
import com.zebra.rfid.api3.InvalidUsageException
import com.zebra.rfid.api3.OperationFailureException
import com.zebra.rfid.api3.RFIDReader
import com.zebra.rfid.api3.ReaderDevice
import com.zebra.rfid.api3.Readers
import com.zebra.rfid.api3.RfidEventsListener
import com.zebra.rfid.api3.RfidReadEvents
import com.zebra.rfid.api3.RfidStatusEvents
import com.zebra.rfid.api3.SESSION
import com.zebra.rfid.api3.START_TRIGGER_TYPE
import com.zebra.rfid.api3.STATUS_EVENT_TYPE
import com.zebra.rfid.api3.STOP_TRIGGER_TYPE
import com.zebra.rfid.api3.TriggerInfo
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Drawer-specific RFID handler.
 *
 * Differences from RFIDHandler:
 *  - No auto-reconnect — user manually starts/stops scans
 *  - Low RF transmit power (10–15 dBm) to limit read range to one drawer
 *  - RSSI threshold filter — rejects tags below the configured threshold
 *  - HashSet deduplication so each EPC fires only once per scan session
 *  - All SDK calls serialised on a single-thread executor
 */
class DrawerRFIDHandler(private val context: Context) {

    companion object {
        private const val TAG = "DrawerRFIDHandler"
        private const val MAX_TAGS = 100
        private fun dBmToPowerIndex(dBm: Int): Int = (dBm * 9).coerceIn(80, 160)
    }

    private var readers: Readers? = null
    private var readerDevice: ReaderDevice? = null
    private var reader: RFIDReader? = null
    private var currentSettings: ScanSettings = ScanSettings()
    private val seenEpcs = HashSet<String>()

    // All SDK blocking calls serialised on this single thread
    private val connectExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var state: ReaderState = ReaderState.IDLE
    @Volatile private var disposed: Boolean = false

    var eventListener: DrawerRFIDEventListener? = null

    interface DrawerRFIDEventListener {
        fun onStateChanged(state: ReaderState)
        fun onTagRead(tag: ScannedTag)
        fun onError(message: String)
    }

    val currentState: ReaderState get() = state

    private fun setState(s: ReaderState) {
        state = s
        eventListener?.onStateChanged(s)
        Log.d(TAG, "State → $s")
    }

    // ─── Zebra SDK event listener ────────────────────────────────────────────

    private val rfidEventsListener = object : RfidEventsListener {

        override fun eventReadNotify(e: RfidReadEvents?) {
            val tags = reader?.Actions?.getReadTags(MAX_TAGS) ?: return
            val filter = com.rdl.toollifecycle.utils.AppPreferences.getEpcFilter(context)
            
            for (tagData in tags) {
                val epc = tagData.tagID ?: continue
                
                if (filter.isNotEmpty() && !epc.uppercase().startsWith(filter.uppercase())) {
                    continue
                }
                
                val rssi = tagData.peakRSSI.toInt()
                if (rssi < currentSettings.rssiThreshold) {
                    Log.d(TAG, "Filtered EPC=$epc RSSI=$rssi (threshold=${currentSettings.rssiThreshold})")
                    continue
                }
                if (!seenEpcs.add(epc)) continue
                Log.d(TAG, "Accepted EPC=$epc RSSI=$rssi")
                eventListener?.onTagRead(ScannedTag(epc = epc, rssi = rssi))
            }
        }

        override fun eventStatusNotify(rfidStatusEvents: RfidStatusEvents?) {
            val statusData = rfidStatusEvents?.StatusEventData ?: return
            when (statusData.statusEventType) {
                STATUS_EVENT_TYPE.HANDHELD_TRIGGER_EVENT -> {
                    val event = statusData.HandheldTriggerEventData.getHandheldEvent()
                    when (event) {
                        HANDHELD_TRIGGER_EVENT_TYPE.HANDHELD_TRIGGER_PRESSED ->
                            connectExecutor.submit { doStartInventory() }
                        HANDHELD_TRIGGER_EVENT_TYPE.HANDHELD_TRIGGER_RELEASED ->
                            if (currentSettings.scanMode == ScanMode.SINGLE)
                                connectExecutor.submit { doStopInventory() }
                        else -> {}
                    }
                }
                STATUS_EVENT_TYPE.DISCONNECTION_EVENT -> {
                    // No auto-reconnect for drawer handler
                    setState(ReaderState.LOST)
                }
                else -> {}
            }
        }
    }

    // ─── Core connect task (runs on connectExecutor) ─────────────────────────

    private fun doConnect(settings: ScanSettings) {
        if (state == ReaderState.CONNECTING || state == ReaderState.CONNECTED) {
            Log.d(TAG, "doConnect skipped — already in state $state")
            return
        }
        setState(ReaderState.CONNECTING)
        try {
            val available = readers?.GetAvailableRFIDReaderList()
            if (available.isNullOrEmpty()) {
                setState(ReaderState.IDLE)
                eventListener?.onError("No RFID reader found")
                return
            }
            readerDevice = available[0]
            reader = readerDevice?.rfidReader
            reader?.connect()
            configureReader(settings)
            setState(ReaderState.CONNECTED)
            Log.d(TAG, "Drawer reader connected — power=${settings.rfPower}dBm threshold=${settings.rssiThreshold}dBm")
        } catch (e: InvalidUsageException) {
            setState(ReaderState.IDLE)
            eventListener?.onError("Connection error: ${e.info}")
        } catch (e: OperationFailureException) {
            setState(ReaderState.IDLE)
            eventListener?.onError("Connection failed: ${e.results}")
        } catch (e: Throwable) {
            setState(ReaderState.IDLE)
            eventListener?.onError("Connection error: ${e.message}")
        }
    }

    private fun doStartInventory() {
        if (state != ReaderState.CONNECTED) return
        try { reader?.Actions?.Inventory?.perform(); Log.d(TAG, "Inventory started") }
        catch (e: Exception) { Log.e(TAG, "startInventory: ${e.message}") }
    }

    private fun doStopInventory() {
        if (state != ReaderState.CONNECTED) return
        try { reader?.Actions?.Inventory?.stop(); Log.d(TAG, "Inventory stopped") }
        catch (e: Exception) { Log.e(TAG, "stopInventory: ${e.message}") }
    }

    // ─── Public API ──────────────────────────────────────────────────────────

    fun init() {
        if (readers != null) return
        try {
            readers = Readers(context, ENUM_TRANSPORT.SERVICE_SERIAL)
            Log.d(TAG, "DrawerRFIDHandler initialized")
        } catch (e: Throwable) {
            Log.e(TAG, "init failed: ${e.message}")
            eventListener?.onError("RFID module not available on this device")
        }
    }

    fun connect(settings: ScanSettings) {
        currentSettings = settings
        seenEpcs.clear()
        connectExecutor.submit { doConnect(settings) }
    }

    fun startInventory() {
        connectExecutor.submit { doStartInventory() }
    }

    fun stopInventory() {
        connectExecutor.submit { doStopInventory() }
    }

    fun clearSession() {
        seenEpcs.clear()
    }

    fun disconnect() {
        if (connectExecutor.isShutdown) return
        connectExecutor.submit {
            try {
                if (state == ReaderState.CONNECTED) {
                    doStopInventory()
                    reader?.Events?.removeEventsListener(rfidEventsListener)
                    reader?.disconnect()
                }
            } catch (e: Exception) {
                Log.e(TAG, "disconnect: ${e.message}")
            } finally {
                setState(ReaderState.IDLE)
            }
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        disconnect()
        connectExecutor.shutdown()
        try {
            connectExecutor.awaitTermination(3, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {}
        try {
            readers?.Dispose()
        } catch (e: Throwable) {
            Log.e(TAG, "dispose: ${e.message}")
        }
    }

    // ─── configureReader (unchanged SDK usage) ───────────────────────────────

    private fun configureReader(s: ScanSettings) {
        reader?.Events?.apply {
            addEventsListener(rfidEventsListener)
            setHandheldEvent(true)
            setTagReadEvent(true)
            setAttachTagDataWithReadEvent(false)
            setReaderDisconnectEvent(true)
        }
        val triggerInfo = TriggerInfo()
        triggerInfo.StartTrigger.setTriggerType(START_TRIGGER_TYPE.START_TRIGGER_TYPE_IMMEDIATE)
        triggerInfo.StopTrigger.setTriggerType(STOP_TRIGGER_TYPE.STOP_TRIGGER_TYPE_IMMEDIATE)
        reader?.Config?.setTriggerMode(ENUM_TRIGGER_MODE.RFID_MODE, true)
        reader?.Config?.setStartTrigger(triggerInfo.StartTrigger)
        reader?.Config?.setStopTrigger(triggerInfo.StopTrigger)

        val powerIndex = dBmToPowerIndex(s.rfPower)
        val antennaConfig = reader?.Config?.Antennas?.getAntennaRfConfig(1)
        antennaConfig?.setrfModeTableIndex(0)
        antennaConfig?.transmitPowerIndex = powerIndex
        reader?.Config?.Antennas?.setAntennaRfConfig(1, antennaConfig)
        Log.d(TAG, "RF power set: ${s.rfPower} dBm → index $powerIndex")

        val singulation = reader?.Config?.Antennas?.getSingulationControl(1)
        singulation?.session = SESSION.SESSION_S0
        singulation?.Action?.inventoryState = INVENTORY_STATE.INVENTORY_STATE_A
        reader?.Config?.Antennas?.setSingulationControl(1, singulation)
    }
}
