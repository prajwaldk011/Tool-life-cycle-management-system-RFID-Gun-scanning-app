package com.rdl.toollifecycle.models

data class RfidScanResponse(
    val success: Boolean,
    val status: String,   // "REGISTERED" or "UNREGISTERED"
    val message: String,
    val data: List<RfidItem>?
)
