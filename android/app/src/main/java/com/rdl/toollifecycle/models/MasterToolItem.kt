package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class MasterToolItem(
    @SerializedName("control_no")  val controlNo: String?,
    @SerializedName("tool_name")   val toolName: String?,
    @SerializedName("type_name")   val typeName: String?,
    @SerializedName("size_range")  val sizeRange: String?,
    @SerializedName("colour")      val colour: String?,
    @SerializedName("department")  val department: String?,
    @SerializedName("cycle_name")  val cycleName: String?,
    @SerializedName("status")      val status: String?,
    @SerializedName("rfid_tag")    val rfidTag: String?
)

data class MasterSearchResponse(
    val success: Boolean,
    val count: Int,
    val data: List<MasterToolItem>
)

data class TypeNamesResponse(
    val success: Boolean,
    val count: Int,
    val data: List<String>
)

data class TypeCategory(
    val instruments: List<String>,
    val gauges: List<String>
)

data class TypeCategoriesResponse(
    val success: Boolean,
    val data: TypeCategory
)
