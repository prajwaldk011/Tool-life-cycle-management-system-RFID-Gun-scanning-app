package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class ToolSearchResponse(
    val success: Boolean,
    val status: String,   // PREFIX_NOT_FOUND | NOT_FOUND | RFID_NOT_LINKED | FOUND
    val message: String?,
    val tool: ToolSearchResult?
)

data class ToolSearchResult(
    @SerializedName("control_no")    val controlNo: String?,
    @SerializedName("tool_name")     val toolName: String?,
    @SerializedName("type_name")     val typeName: String?,
    @SerializedName("category")      val category: String?,
    @SerializedName("colour")        val colour: String?,
    @SerializedName("department")    val department: String?,
    @SerializedName("cycle_name")    val cycleName: String?,
    @SerializedName("size_range")    val sizeRange: String?,
    @SerializedName("link_status")   val linkStatus: String?,
    @SerializedName("is_calibrated") val isCalibrated: String?,
    @SerializedName("rfid_tag")      val rfidTag: String?
)
