package com.softland.blechatkmp.android

import android.content.Context
import android.content.SharedPreferences

/**
 * SharedPreferences wrapper for BLE-related settings
 * Stores the last connected device identifier for quick reconnect
 */
class BlePrefs(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences(
        "ble_chat_prefs",
        Context.MODE_PRIVATE
    )

    companion object {
        private const val KEY_LAST_IDENTIFIER = "last_device_identifier"
    }

    /**
     * Save the identifier of the last connected device
     */
    fun saveLastIdentifier(identifier: String) {
        prefs.edit()
            .putString(KEY_LAST_IDENTIFIER, identifier)
            .apply()
    }

    /**
     * Load the identifier of the last connected device
     */
    fun loadLastIdentifier(): String? {
        return prefs.getString(KEY_LAST_IDENTIFIER, null)
    }

    /**
     * Clear the last identifier
     */
    fun clearLastIdentifier() {
        prefs.edit()
            .remove(KEY_LAST_IDENTIFIER)
            .apply()
    }
}