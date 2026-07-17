package com.rdl.toollifecycle.models

data class ExclusionTagItem(
    val epc: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isChecked: Boolean = true  // true = EXCLUDE (checked), false = KEEP (unchecked)
)
