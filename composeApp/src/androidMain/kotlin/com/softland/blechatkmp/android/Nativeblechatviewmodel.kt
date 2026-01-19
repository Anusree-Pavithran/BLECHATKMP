package com.softland.blechatkmp.android

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softland.blechatkmp.shared.ble.ConnectionUiState
import com.softland.blechatkmp.shared.ble.DiscoveredDevice
import com.softland.blechatkmp.shared.ble.NativeBleChatClient
import kotlinx.coroutines.flow.StateFlow

/**
 * ViewModel for Native BLE Chat Client
 */
class NativeBleChatViewModel(context: Context) : ViewModel() {

    private val client = NativeBleChatClient(context, viewModelScope)

    // Exposed state flows
    val devices: StateFlow<List<DiscoveredDevice>> = client.devices
    val connState: StateFlow<ConnectionUiState> = client.connState
    val sentMessages: StateFlow<List<String>> = client.sentMessages
    val receivedMessages: StateFlow<List<String>> = client.receivedMessages
    val rxStatus: StateFlow<String> = client.rxStatus
    val notifyEnabled: StateFlow<Boolean> = client.notifyEnabled
    val broadcastText: StateFlow<String> = client.broadcastText

    fun startScan() {
        client.startScan()
    }

    fun stopScan() {
        client.stopScan()
    }

    fun connectToDevice(address: String) {
        client.connectAndKeepAlive(address)
    }

    fun disconnectManual() {
        client.disconnectManual()
    }

    fun sendText(text: String) {
        client.sendText(text)
    }

    fun clearIncoming() {
        client.clearIncoming()
    }

    override fun onCleared() {
        super.onCleared()
        client.disconnectManual()
        client.stopScan()
    }
}