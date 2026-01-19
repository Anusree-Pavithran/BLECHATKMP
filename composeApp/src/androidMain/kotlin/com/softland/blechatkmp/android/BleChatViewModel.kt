//package com.softland.blechatkmp.android
//
//import androidx.lifecycle.ViewModel
//import androidx.lifecycle.viewModelScope
//import com.softland.blechatkmp.shared.ble.ConnectionUiState
//import com.softland.blechatkmp.shared.ble.DiscoveredDevice
//import kotlinx.coroutines.flow.StateFlow
//import kotlinx.coroutines.launch
//
///**
// * ViewModel for BLE Chat functionality
// * Manages the lifecycle of BLE operations and exposes state to UI
// */
//class BleChatViewModel : ViewModel() {
//
//    private val client = BleChatClient(viewModelScope)
//
//    // Exposed state flows for UI
//    val devices: StateFlow<List<DiscoveredDevice>> = client.devices
//    val connState: StateFlow<ConnectionUiState> = client.connState
//    val sentMessages: StateFlow<List<String>> = client.sentMessages
//    val receivedMessages: StateFlow<List<String>> = client.receivedMessages
//    val rxStatus: StateFlow<String> = client.rxStatus
//    val notifyEnabled: StateFlow<Boolean> = client.notifyEnabled
//    val broadcastText: StateFlow<String> = client.broadcastText
//
//    /**
//     * Start scanning for nearby BLE devices
//     */
//    fun startScan() {
//        println("ViewModel: Starting BLE scan")
//        client.startScan()
//    }
//
//    /**
//     * Stop scanning for BLE devices
//     */
//    fun stopScan() {
//        println("ViewModel: Stopping BLE scan")
//        client.stopScan()
//    }
//
//    /**
//     * Connect to a device and maintain connection with auto-reconnect
//     * @param identifier The device identifier (MAC address on Android)
//     */
//   /* fun connectKeepAlive(identifier: String) {
//        println("ViewModel: Connecting to device: $identifier")
//        client.connectAndKeepAlive(identifier.toIdentifier())
//    }*/
//
//    /**
//     * Manually disconnect from the current device
//     */
//    fun disconnectManual() {
//        println("ViewModel: Manual disconnect requested")
//        viewModelScope.launch {
//            client.disconnectManual()
//        }
//    }
//
//    /**
//     * Resubscribe to RX notifications
//     * Useful when notifications stop working
//     */
//    fun resubscribeRx() {
//        println("ViewModel: Resubscribing to RX notifications")
//        client.resubscribeRx()
//    }
//
//    /**
//     * Clear incoming text and broadcast data
//     */
//    fun clearIncoming() {
//        println("ViewModel: Clearing incoming data")
//        client.clearIncoming()
//    }
//
//    /**
//     * Send text to the connected device
//     * @param text The text to send
//     */
//    fun send(text: String) {
//        println("ViewModel: Sending text: $text")
//        viewModelScope.launch {
//            client.sendText(text)
//        }
//    }
//
//    /**
//     * Perform an immediate read from the device
//     */
//    fun readNow() {
//        println("ViewModel: Performing manual read")
//        viewModelScope.launch {
//            client.readNow()
//        }
//    }
//
//    override fun onCleared() {
//        println("ViewModel: Cleaning up")
//        viewModelScope.launch {
//            client.disconnectManual()
//        }
//        super.onCleared()
//    }
//}