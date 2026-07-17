package com.rdl.toollifecycle.models

import com.google.gson.annotations.SerializedName

data class RfidScanRequest(
    @SerializedName("rfid_tag") val rfidTag: String
)
