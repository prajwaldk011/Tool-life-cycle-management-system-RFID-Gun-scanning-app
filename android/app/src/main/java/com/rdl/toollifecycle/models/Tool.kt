package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class Tool(
    @SerializedName("id") val id: Int = 0,
    @SerializedName("epc") val epc: String,
    @SerializedName("tool_name") val toolName: String,
    @SerializedName("tool_code") val toolCode: String,
    @SerializedName("category") val category: String = "",
    @SerializedName("location") val location: String = "",
    @SerializedName("status") val status: String = "",
    @SerializedName("colour") val colour: String? = null,
    @SerializedName("type") val type: String? = null,
    @SerializedName("total_life") val totalLife: Int = 0,
    @SerializedName("used_life") val usedLife: Int = 0,
    @SerializedName("last_seen") val lastSeen: String? = null,
    @SerializedName("department") val department: String? = null,
    @SerializedName("created_at") val createdAt: String? = null
) {
    val remainingLife: Int get() = totalLife - usedLife
    val lifePercentage: Float get() = if (totalLife > 0) (usedLife.toFloat() / totalLife) * 100f else 0f
}
