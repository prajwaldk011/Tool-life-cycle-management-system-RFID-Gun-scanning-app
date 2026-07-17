package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class DeptToolItem(
    @SerializedName("ControlNo")      val controlNo: String?,
    @SerializedName("InstrumentName") val instrumentName: String?,
    @SerializedName("Department")     val department: String?,
    @SerializedName("CycleName")      val cycleName: String?,
    @SerializedName("Color")          val color: String?,
    @SerializedName("Status")         val status: String?,
    @SerializedName("RFID_tag")       val rfidTag: String?
)

data class DeptToolsResponse(
    val success: Boolean,
    val count: Int,
    val data: List<DeptToolItem>
)
