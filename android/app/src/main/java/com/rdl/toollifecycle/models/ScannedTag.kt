package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class ScannedTag(
    val epc: String,
    val rssi: Int = 0,
    val antenna: Int = 1,
    val timestamp: Long = System.currentTimeMillis(),
    var toolInfo: Tool? = null,
    var syncStatus: SyncStatus = SyncStatus.PENDING,
    var lookupDone: Boolean = false   // false = lookup not yet attempted
)

enum class SyncStatus {
    PENDING,
    SYNCING,
    SYNCED,
    FAILED
}
