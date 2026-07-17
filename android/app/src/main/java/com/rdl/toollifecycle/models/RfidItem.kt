package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class RfidItem(
    @SerializedName("epc")        val rfidTag: String?,
    @SerializedName("tool_name")  val name: String?,
    @SerializedName("tool_code")  val controlNo: String?,
    @SerializedName("department") val department: String?,
    @SerializedName("status")     val status: String?,
    @SerializedName("category")   val category: String?,
    @SerializedName("size_range") val sizeRange: String?,
    @SerializedName("colour")     val color: String?,
    @SerializedName("cycle_name") val cycleName: String?,
    @SerializedName("type")       val type: String?,
) {
    fun toTool(epc: String): Tool = Tool(
        epc      = epc,
        toolName = name     ?: "Unknown",
        toolCode = controlNo ?: "",
        category = category ?: "",
        location = department ?: "",
        department = department,
        status   = status   ?: "",
        colour   = color,
        type     = type,
    )
}
