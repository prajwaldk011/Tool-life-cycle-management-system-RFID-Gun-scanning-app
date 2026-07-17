package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class ScanHistoryItem(
    @SerializedName("ScanID") val scanId: Int,
    @SerializedName("RFID_tag") val rfidTag: String,
    @SerializedName("ControlNo") val controlNo: String?,
    @SerializedName("ItemType") val itemType: String?,
    @SerializedName("ItemName") val itemName: String?,
    @SerializedName("Color") val color: String?,
    @SerializedName("Status") val status: String,
    @SerializedName("ScannedAt") val scannedAt: String?
) {
    fun toTool(): Tool = Tool(
        id = scanId,
        epc = rfidTag,
        toolName = itemName ?: "Unregistered",
        toolCode = controlNo ?: "",
        category = itemType ?: "",
        status = status,
        colour = color
    )
}
