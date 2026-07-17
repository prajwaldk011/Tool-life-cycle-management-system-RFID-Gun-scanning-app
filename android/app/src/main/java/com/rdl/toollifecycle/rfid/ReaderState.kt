package com.rdl.toollifecycle.rfid

enum class ReaderState {
    IDLE,        // not started or manually disconnected
    CONNECTING,  // SDK connect() in progress
    CONNECTED,   // ready to read tags
    LOST         // dropped unexpectedly; auto-reconnect pending (RFIDHandler only)
}
