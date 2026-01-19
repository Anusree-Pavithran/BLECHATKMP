package com.softland.blechatkmp.shared.ble

/**
 * Discovered BLE device - NO KABLE dependencies
 */
data class DiscoveredDevice(
    val identifier: String,  // MAC address as String
    val name: String?,
    val rssi: Int
)

/**
 * Connection UI state
 */
sealed class ConnectionUiState {
    object Disconnected : ConnectionUiState()
    object Connecting : ConnectionUiState()
    data class Connected(val name: String) : ConnectionUiState()
    data class Error(val message: String) : ConnectionUiState()
}