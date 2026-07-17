package com.rdl.toollifecycle.utils

import android.content.Context
import android.content.SharedPreferences

object AppPreferences {

    private const val PREF_NAME = "rfid_app_prefs"
    private const val KEY_SERVER_IP = "server_ip"
    private const val KEY_SERVER_PORT = "server_port"

    // RFID scan settings
    private const val KEY_RF_POWER_LEVEL = "rf_power_level"
    private const val KEY_SESSION_INDEX = "session_index"
    private const val KEY_BEEP_ENABLED = "beep_enabled"
    private const val KEY_EPC_FILTER = "epc_filter"

    const val DEFAULT_IP = "192.168.1.51"
    const val DEFAULT_PORT = "3000"

    // RF power level 1-5 → mapped to Zebra power indices
    const val DEFAULT_RF_POWER_LEVEL = 5
    val RF_POWER_INDICES = intArrayOf(90, 135, 180, 240, 300) // level 1-5, 300 = hardware max (30 dBm)
    val RF_POWER_DBM = intArrayOf(10, 15, 20, 27, 30)        // level 1-5 in dBm
    val RF_POWER_LABELS = arrayOf("10 dBm (Low)", "15 dBm", "20 dBm", "27 dBm", "30 dBm (High)")

    // Session: 0=S0, 1=S1, 2=S2, 3=S3
    const val DEFAULT_SESSION_INDEX = 0

    const val DEFAULT_BEEP_ENABLED = true

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getServerIp(context: Context): String =
        prefs(context).getString(KEY_SERVER_IP, DEFAULT_IP) ?: DEFAULT_IP

    fun getServerPort(context: Context): String =
        prefs(context).getString(KEY_SERVER_PORT, DEFAULT_PORT) ?: DEFAULT_PORT

    fun saveServerConfig(context: Context, ip: String, port: String) {
        prefs(context).edit()
            .putString(KEY_SERVER_IP, ip.trim())
            .putString(KEY_SERVER_PORT, port.trim())
            .apply()
    }

    fun getBaseUrl(context: Context): String {
        val ip = getServerIp(context)
        val port = getServerPort(context)
        return "http://$ip:$port/api/"
    }

    fun getRfPowerLevel(context: Context): Int =
        prefs(context).getInt(KEY_RF_POWER_LEVEL, DEFAULT_RF_POWER_LEVEL).coerceIn(1, 5)

    fun getRfPowerIndex(context: Context): Int {
        val level = getRfPowerLevel(context)
        return RF_POWER_INDICES[level - 1]
    }

    fun getSessionIndex(context: Context): Int =
        prefs(context).getInt(KEY_SESSION_INDEX, DEFAULT_SESSION_INDEX).coerceIn(0, 3)

    fun isBeepEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BEEP_ENABLED, DEFAULT_BEEP_ENABLED)

    fun getEpcFilter(context: Context): String =
        prefs(context).getString(KEY_EPC_FILTER, "") ?: ""

    fun saveScanSettings(context: Context, powerLevel: Int, sessionIndex: Int, beepEnabled: Boolean, epcFilter: String) {
        prefs(context).edit()
            .putInt(KEY_RF_POWER_LEVEL, powerLevel.coerceIn(1, 5))
            .putInt(KEY_SESSION_INDEX, sessionIndex.coerceIn(0, 3))
            .putBoolean(KEY_BEEP_ENABLED, beepEnabled)
            .putString(KEY_EPC_FILTER, epcFilter.trim().uppercase())
            .apply()
    }

    fun getScanSettingsSummary(context: Context): String {
        val power = getRfPowerLevel(context)
        val session = getSessionIndex(context)
        val dBm = RF_POWER_DBM[power - 1]
        return "Power: $dBm dBm  |  Session: S$session"
    }
}
