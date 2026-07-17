package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class ApiResponse<T>(
    @SerializedName("success") val success: Boolean,
    @SerializedName("message") val message: String? = null,
    @SerializedName("data") val data: T? = null,
    @SerializedName("total") val total: Int? = null
)

data class ScanLogRequest(
    @SerializedName("epc") val epc: String,
    @SerializedName("rssi") val rssi: Int,
    @SerializedName("antenna") val antenna: Int,
    @SerializedName("reader_id") val readerId: String = "MC3300X-001",
    @SerializedName("scan_location") val scanLocation: String = "WAREHOUSE"
)
