package com.softland.blechatkmp.shared.ble

import kotlinx.coroutines.flow.StateFlow

interface BleChatVm {
    val devices: StateFlow<List<DiscoveredDevice>>
    val connState: StateFlow<ConnectionUiState>
    val sentMessages: StateFlow<List<String>>
    val receivedMessages: StateFlow<List<String>>
    val rxStatus: StateFlow<String>
    val notifyEnabled: StateFlow<Boolean>
    val isWaitingResponse: StateFlow<Boolean>

    fun startScan()
    fun stopScan()
    fun connect(address: String)
    fun send(text: String)
    fun disconnect()
    fun clear()
}
