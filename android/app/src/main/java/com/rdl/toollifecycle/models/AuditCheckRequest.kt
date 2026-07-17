package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class AuditCheckRequest(
    @SerializedName("rfid_tag") val rfidTag: String
)

data class AuditCheckResponse(
    @SerializedName("success")            val success: Boolean,
    @SerializedName("status")             val status: String,
    @SerializedName("epc")                val epc: String,
    @SerializedName("control_no")         val controlNo: String?,
    @SerializedName("instrument_name")    val instrumentName: String?,
    @SerializedName("department")         val department: String?,
    @SerializedName("cycle_name")         val cycleName: String?,
    @SerializedName("link_status")        val linkStatus: String?,
    @SerializedName("is_calibrated")      val isCalibrated: String?,
    @SerializedName("calibration_status") val calibrationStatus: String?,
    @SerializedName("calibrated_date")    val calibratedDate: String?,
    @SerializedName("due_date")           val dueDate: String?,
)
