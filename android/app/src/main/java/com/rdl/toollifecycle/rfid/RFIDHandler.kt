package com.rdl.toollifecycle.rfid

import android.content.Context
import android.util.Log
import com.rdl.toollifecycle.models.ScannedTag
import com.rdl.toollifecycle.utils.AppPreferences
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
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class RFIDHandler(private val context: Context) : Readers.RFIDReaderEventHandler {

    companion object {
        private const val TAG = "RFIDHandler"
        private const val MAX_TAGS_PER_READ = 100
        private const val RECONNECT_DELAY_SEC = 2L
    }

    private var readers: Readers? = null
    private var readerDevice: ReaderDevice? = null
    private var reader: RFIDReader? = null

    // All SDK blocking calls serialised on this single thread
    private val connectExecutor = Executors.newSingleThreadExecutor()
    // Used only for the reconnect delay
    private val reconnectScheduler: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor()

    @Volatile private var state: ReaderState = ReaderState.IDLE
    @Volatile private var shouldReconnect: Boolean = false
    @Volatile private var disposed: Boolean = false

    var eventListener: RFIDEventListener? = null

    interface RFIDEventListener {
        fun onStateChanged(state: ReaderState)
        fun onTagRead(tag: ScannedTag)
        fun onError(message: String)
    }

    val currentState: ReaderState get() = state

    // ─── Private helpers ─────────────────────────────────────────────────────

    private fun setState(s: ReaderState) {
        state = s
        eventListener?.onStateChanged(s)
        Log.d(TAG, "State → $s")
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect || disposed || reconnectScheduler.isShutdown) return
        Log.d(TAG, "Scheduling reconnect in ${RECONNECT_DELAY_SEC}s")
        reconnectScheduler.schedule({
            if (!disposed && !connectExecutor.isShutdown) {
                try { connectExecutor.submit(::doConnect) }
                catch (e: Throwable) { Log.d(TAG, "Reconnect aborted: ${e.message}") }
            }
        }, RECONNECT_DELAY_SEC, TimeUnit.SECONDS)
    }

    // ─── Core connect task (runs on connectExecutor) ─────────────────────────

    private fun doConnect() {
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
            configureReader()
            setState(ReaderState.CONNECTED)
            Log.d(TAG, "Reader connected: ${readerDevice?.name}")
        } catch (e: InvalidUsageException) {
            Log.e(TAG, "doConnect InvalidUsageException: ${e.message}")
            setState(ReaderState.IDLE)
            eventListener?.onError("Connection error: ${e.info}")
        } catch (e: OperationFailureException) {
            Log.e(TAG, "doConnect OperationFailureException: ${e.message}")
            setState(ReaderState.IDLE)
            eventListener?.onError("Connection failed: ${e.results}")
        } catch (e: Throwable) {
            Log.e(TAG, "doConnect failed: ${e.message}")
            setState(ReaderState.IDLE)
            eventListener?.onError("RFID not available on this device")
        }
    }

    // ─── Zebra SDK event listener ────────────────────────────────────────────

    private val eventHandler = object : RfidEventsListener {

        override fun eventReadNotify(e: RfidReadEvents?) {
            val myTags = reader?.Actions?.getReadTags(MAX_TAGS_PER_READ) ?: return
            val filter = AppPreferences.getEpcFilter(context)
            
            for (tagData in myTags) {
                val epc = tagData.tagID ?: continue
                
                if (filter.isNotEmpty() && !epc.uppercase().startsWith(filter.uppercase())) {
                    continue
                }
                
                val rssi = tagData.peakRSSI.toInt()
                val antenna = tagData.antennaID.toInt()
                Log.d(TAG, "Tag read: EPC=$epc RSSI=$rssi Antenna=$antenna")
                eventListener?.onTagRead(ScannedTag(epc = epc, rssi = rssi, antenna = antenna))
            }
        }

        override fun eventStatusNotify(rfidStatusEvents: RfidStatusEvents?) {
            val statusData = rfidStatusEvents?.StatusEventData ?: return
            Log.d(TAG, "Status event: ${statusData.statusEventType}")
            when (statusData.statusEventType) {
                STATUS_EVENT_TYPE.HANDHELD_TRIGGER_EVENT -> {
                    val triggerEvent = statusData.HandheldTriggerEventData.getHandheldEvent()
                    when (triggerEvent) {
                        HANDHELD_TRIGGER_EVENT_TYPE.HANDHELD_TRIGGER_PRESSED ->
                            connectExecutor.submit {
                                try { reader?.Actions?.Inventory?.perform() }
                                catch (e: Throwable) { Log.e(TAG, "Inventory perform: ${e.message}") }
                            }
                        HANDHELD_TRIGGER_EVENT_TYPE.HANDHELD_TRIGGER_RELEASED ->
                            connectExecutor.submit {
                                try { reader?.Actions?.Inventory?.stop() }
                                catch (e: Throwable) { Log.e(TAG, "Inventory stop: ${e.message}") }
                            }
                        else -> {}
                    }
                }
                STATUS_EVENT_TYPE.DISCONNECTION_EVENT -> {
                    setState(ReaderState.LOST)
                    scheduleReconnect()
                }
                else -> {}
            }
        }
    }

    // ─── Public API ──────────────────────────────────────────────────────────

    fun init() {
        if (readers != null) return
        try {
            readers = Readers(context, ENUM_TRANSPORT.SERVICE_SERIAL)
            Readers.attach(this)
            Log.d(TAG, "RFID readers initialized")
        } catch (e: Throwable) {
            Log.e(TAG, "init failed: ${e.message}")
            eventListener?.onError("RFID module not available on this device")
        }
    }

    fun connect() {
        if (disposed || connectExecutor.isShutdown) return
        shouldReconnect = true
        connectExecutor.submit(::doConnect)
    }

    fun startInventory() {
        if (state != ReaderState.CONNECTED || connectExecutor.isShutdown) return
        connectExecutor.submit {
            try { reader?.Actions?.Inventory?.perform() }
            catch (e: Throwable) { Log.e(TAG, "startInventory: ${e.message}") }
        }
    }

    fun stopInventory() {
        if (state != ReaderState.CONNECTED || connectExecutor.isShutdown) return
        connectExecutor.submit {
            try { reader?.Actions?.Inventory?.stop() }
            catch (e: Throwable) { Log.e(TAG, "stopInventory: ${e.message}") }
        }
    }

    fun disconnect() {
        shouldReconnect = false
        if (connectExecutor.isShutdown) return
        connectExecutor.submit {
            try {
                if (state == ReaderState.CONNECTED) {
                    reader?.Actions?.Inventory?.stop()
                    reader?.Events?.removeEventsListener(eventHandler)
                    reader?.disconnect()
                }
            } catch (e: Throwable) {
                Log.e(TAG, "disconnect: ${e.message}")
            } finally {
                setState(ReaderState.IDLE)
            }
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        shouldReconnect = false
        disconnect()
        connectExecutor.shutdown()
        reconnectScheduler.shutdown()
        try {
            connectExecutor.awaitTermination(3, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {}
        try {
            readers?.Dispose()
            Readers.deattach(this)
        } catch (e: Throwable) {
            Log.e(TAG, "dispose: ${e.message}")
        }
    }

    // ─── configureReader — reads global scan settings from AppPreferences ────

    private fun configureReader() {
        reader?.Events?.addEventsListener(eventHandler)
        reader?.Events?.setHandheldEvent(true)
        reader?.Events?.setTagReadEvent(true)
        reader?.Events?.setAttachTagDataWithReadEvent(false)
        reader?.Events?.setReaderDisconnectEvent(true)

        val triggerInfo = TriggerInfo()
        triggerInfo.StartTrigger.setTriggerType(START_TRIGGER_TYPE.START_TRIGGER_TYPE_IMMEDIATE)
        triggerInfo.StopTrigger.setTriggerType(STOP_TRIGGER_TYPE.STOP_TRIGGER_TYPE_IMMEDIATE)
        reader?.Config?.setTriggerMode(ENUM_TRIGGER_MODE.RFID_MODE, true)
        reader?.Config?.setStartTrigger(triggerInfo.StartTrigger)
        reader?.Config?.setStopTrigger(triggerInfo.StopTrigger)

        val powerIndex = AppPreferences.getRfPowerIndex(context)
        val antennaConfig = reader?.Config?.Antennas?.getAntennaRfConfig(1)
        antennaConfig?.setrfModeTableIndex(0)
        antennaConfig?.transmitPowerIndex = powerIndex
        reader?.Config?.Antennas?.setAntennaRfConfig(1, antennaConfig)

        val session = when (AppPreferences.getSessionIndex(context)) {
            1 -> SESSION.SESSION_S1
            2 -> SESSION.SESSION_S2
            3 -> SESSION.SESSION_S3
            else -> SESSION.SESSION_S0
        }
        val singulation = reader?.Config?.Antennas?.getSingulationControl(1)
        singulation?.session = session
        singulation?.Action?.inventoryState = INVENTORY_STATE.INVENTORY_STATE_A
        reader?.Config?.Antennas?.setSingulationControl(1, singulation)

        Log.d(TAG, "Reader configured: powerIndex=$powerIndex, session=$session")
    }

    // ─── Readers.RFIDReaderEventHandler ─────────────────────────────────────

    override fun RFIDReaderAppeared(device: ReaderDevice?) {
        Log.d(TAG, "RFIDReaderAppeared: ${device?.name}")
        shouldReconnect = true
        connectExecutor.submit(::doConnect)
    }

    override fun RFIDReaderDisappeared(device: ReaderDevice?) {
        Log.d(TAG, "RFIDReaderDisappeared: ${device?.name}")
        setState(ReaderState.LOST)
        scheduleReconnect()
    }
}
