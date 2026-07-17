package com.rdl.toollifecycle.models

enum class ScanMode { CONTINUOUS, SINGLE }

data class ScanSettings(
    val rfPower: Int = 12,          // dBm — low power range 10–15
    val rssiThreshold: Int = -50,   // dBm — only tags stronger than this pass
    val drawerId: String = "",
    val scanMode: ScanMode = ScanMode.CONTINUOUS
)
