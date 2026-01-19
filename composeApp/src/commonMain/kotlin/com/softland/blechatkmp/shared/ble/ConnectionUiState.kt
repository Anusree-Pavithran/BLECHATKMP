package com.softland.blechatkmp.shared.ble

/**
 * Represents the connection state of a BLE peripheral
 */
/*
sealed class ConnectionUiState {
    */
/**
     * Not connected to any device
     *//*

    data object Disconnected : ConnectionUiState()

    */
/**
     * Currently attempting to connect
     *//*

    data object Connecting : ConnectionUiState()

    */
/**
     * Successfully connected to a device
     * @param name The name of the connected device
     *//*

    data class Connected(val name: String) : ConnectionUiState()

    */
/**
     * An error occurred
     * @param message The error message
     *//*

    data class Error(val message: String) : ConnectionUiState()
}*/
