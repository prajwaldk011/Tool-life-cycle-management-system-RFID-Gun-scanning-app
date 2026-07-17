package com.rdl.toollifecycle.models

data class AuditTagItem(
    val epc: String,
    val controlNo: String? = null,
    val instrumentName: String? = null,
    val department: String? = null,
    val cycleName: String? = null,
    val linkStatus: String? = null,
    val isCalibrated: String = "NO",
    val calibrationStatus: String? = null,
    val dueDate: String? = null,
    val calibratedDate: String? = null,
    val state: State = State.CHECKING,
) {
    enum class State { CHECKING, CALIBRATED, NOT_CALIBRATED, NOT_REGISTERED, ERROR }
}
