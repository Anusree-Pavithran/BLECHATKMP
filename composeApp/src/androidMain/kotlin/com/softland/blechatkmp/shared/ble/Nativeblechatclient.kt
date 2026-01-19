package com.softland.blechatkmp.shared.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.UUID

/**
 * Native Android BLE Client - NO KABLE, pure Android BLE
 *
 * NOTE:
 * We enable notifications the same way nRF Connect works:
 * - scan ALL services
 * - pick every characteristic that supports NOTIFY/INDICATE AND has CCCD (0x2902)
 * - enable them sequentially (Android requires 1 GATT op at a time)
 *
 * Send path is still the same:
 * Service: 0xFFF0
 * TX: 0xFFF3 (write)
 */
@SuppressLint("MissingPermission")
class NativeBleChatClient(
    private val context: Context,
    private val scope: CoroutineScope
) {

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter
    private val bluetoothLeScanner: BluetoothLeScanner? = bluetoothAdapter?.bluetoothLeScanner

    private var bluetoothGatt: BluetoothGatt? = null
    private var scanJob: Job? = null
    private var keepConnected = false
    private var currentDeviceAddress: String? = null

    // Your expected UUIDs (send still uses these)
    private val SERVICE_UUID = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
    private val TX_CHAR_UUID = UUID.fromString("0000fff3-0000-1000-8000-00805f9b34fb")
    private val CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // Sequential notification enabling queue (one GATT op at a time)
    private val notifyEnableQueue: ArrayDeque<BluetoothGattCharacteristic> = ArrayDeque()
    private var notifyEnableInProgress = false
    private var notifySuccessCount = 0

    private fun hasNotify(props: Int) =
        (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0

    private fun hasIndicate(props: Int) =
        (props and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0

    private fun propsToString(props: Int): String {
        val parts = mutableListOf<String>()
        if ((props and BluetoothGattCharacteristic.PROPERTY_READ) != 0) parts += "READ"
        if ((props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) parts += "WRITE"
        if ((props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) parts += "WRITE_NR"
        if ((props and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) parts += "NOTIFY"
        if ((props and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) parts += "INDICATE"
        return if (parts.isEmpty()) "NONE" else parts.joinToString("|")
    }

    private fun shortUuid(uuid: UUID): String {
        val s = uuid.toString()
        // For 16-bit style UUIDs: 0000xxxx-0000-1000-8000-00805f9b34fb -> xxxx
        return if (s.startsWith("0000") && s.contains("-0000-1000-8000-00805f9b34fb")) {
            s.substring(4, 8).uppercase()
        } else {
            s.takeLast(4).uppercase()
        }
    }

    private fun beginEnableNotifications(gatt: BluetoothGatt, candidates: List<BluetoothGattCharacteristic>) {
        notifyEnableQueue.clear()
        candidates.forEach { notifyEnableQueue.addLast(it) }
        notifyEnableInProgress = false
        notifySuccessCount = 0
        enableNextNotification(gatt)
    }

    private fun enableNextNotification(gatt: BluetoothGatt) {
        if (notifyEnableInProgress) return

        if (notifyEnableQueue.isEmpty()) {
            log("✅ Notification enabling complete ($notifySuccessCount enabled)")
            return
        }

        val ch = notifyEnableQueue.removeFirst()
        notifyEnableInProgress = true

        val initiated = enableNotifications(gatt, ch)
        if (!initiated) {
            notifyEnableInProgress = false
            scope.launch {
                delay(120)
                enableNextNotification(gatt)
            }
        }
    }

    // State flows
    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices: StateFlow<List<DiscoveredDevice>> = _devices.asStateFlow()

    private val _connState = MutableStateFlow<ConnectionUiState>(ConnectionUiState.Disconnected)
    val connState: StateFlow<ConnectionUiState> = _connState.asStateFlow()

    private val _sentMessages = MutableStateFlow<List<String>>(emptyList())
    val sentMessages: StateFlow<List<String>> = _sentMessages.asStateFlow()

    private val _receivedMessages = MutableStateFlow<List<String>>(emptyList())
    val receivedMessages: StateFlow<List<String>> = _receivedMessages.asStateFlow()

    private val _rxStatus = MutableStateFlow("Idle")
    val rxStatus: StateFlow<String> = _rxStatus.asStateFlow()

    private val _notifyEnabled = MutableStateFlow(false)
    val notifyEnabled: StateFlow<Boolean> = _notifyEnabled.asStateFlow()

    private val _broadcastText = MutableStateFlow("")
    val broadcastText: StateFlow<String> = _broadcastText.asStateFlow()

    private fun log(msg: String) {
        println("NATIVE_BLE: $msg")
        _rxStatus.value = msg
    }

    // Scan callback
    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            val name = device.name ?: "Unknown"
            val address = device.address
            val rssi = result.rssi

            val currentDevices = _devices.value.toMutableList()
            val existingIndex = currentDevices.indexOfFirst { it.identifier == address }

            if (existingIndex >= 0) {
                currentDevices[existingIndex] = DiscoveredDevice(address, name, rssi)
            } else {
                currentDevices.add(DiscoveredDevice(address, name, rssi))
            }

            _devices.value = currentDevices
        }

        override fun onScanFailed(errorCode: Int) {
            log("Scan failed: $errorCode")
        }
    }

    // GATT callback - WHERE NOTIFICATIONS ARRIVE!
    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    log("🔗 Connected")
                    val deviceName = gatt.device.name ?: gatt.device.address
                    _connState.value = ConnectionUiState.Connected(deviceName)

                    scope.launch {
                        delay(600)
                        log("🔍 Discovering services...")
                        gatt.discoverServices()
                    }
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    log("❌ Disconnected")
                    _connState.value = ConnectionUiState.Disconnected
                    _notifyEnabled.value = false
                    notifyEnableQueue.clear()
                    notifyEnableInProgress = false
                    notifySuccessCount = 0

                    if (keepConnected && currentDeviceAddress != null) {
                        scope.launch {
                            delay(2000)
                            log("🔄 Auto-reconnecting...")
                            connectToDevice(currentDeviceAddress!!)
                        }
                    }
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("❌ Service discovery failed: $status")
                return
            }

            log("✅ Services discovered")

            val services = gatt.services ?: emptyList()
            log("📦 Discovered ${services.size} service(s)")

            // Log everything (so it matches what you see in nRF Connect)
            for (svc in services) {
                val chars = svc.characteristics ?: emptyList()
                log("— Service ${svc.uuid} (${chars.size} char)")
                for (ch in chars) {
                    val hasCccd = ch.getDescriptor(CCCD_UUID) != null
                    log("   • Char ${ch.uuid} props=${propsToString(ch.properties)} cccd=$hasCccd")
                }
            }

            // Candidates = any NOTIFY/INDICATE characteristic that actually has CCCD (0x2902)
            val candidates = services
                .flatMap { it.characteristics ?: emptyList() }
                .filter { ch ->
                    (hasNotify(ch.properties) || hasIndicate(ch.properties)) &&
                            ch.getDescriptor(CCCD_UUID) != null
                }

            if (candidates.isEmpty()) {
                log("❌ No NOTIFY/INDICATE characteristic with CCCD (0x2902) found")
                return
            }

            log("📝 Notification candidates: ${candidates.joinToString { shortUuid(it.uuid) }}")
            beginEnableNotifications(gatt, candidates)

            // Verify your expected send path (FFF0 + FFF3)
            val fff0 = gatt.getService(SERVICE_UUID)
            if (fff0 == null) {
                log("⚠️ Expected service ${SERVICE_UUID} not found (sendText may fail)")
                return
            }

            val txChar = fff0.getCharacteristic(TX_CHAR_UUID)
            if (txChar != null) {
                log("📝 Found TX ${shortUuid(txChar.uuid)} (${txChar.uuid})")
            } else {
                log("❌ TX characteristic not found in ${SERVICE_UUID} (uuid=${TX_CHAR_UUID})")
            }
        }

        // Android 13+ (API 33+)
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleNotification(characteristic.uuid, value)
        }

        // Android 12 and below
        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            @Suppress("DEPRECATION")
            val value = characteristic.value
            handleNotification(characteristic.uuid, value)
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            // Only care about CCCD writes
            if (descriptor.uuid != CCCD_UUID) return

            val chUuid = descriptor.characteristic?.uuid
            notifyEnableInProgress = false

            if (status == BluetoothGatt.GATT_SUCCESS) {
                notifySuccessCount += 1
                _notifyEnabled.value = true
                log("✅ Notifications ENABLED for ${chUuid?.let { shortUuid(it) } ?: "?"} (${chUuid ?: "unknown"})")
            } else {
                log("❌ CCCD write failed: $status for ${chUuid?.let { shortUuid(it) } ?: "?"} (${chUuid ?: "unknown"})")
            }

            scope.launch {
                delay(120)
                enableNextNotification(gatt)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                log("✅ Data sent")
            } else {
                log("❌ Write failed: $status")
            }
        }
    }

    /**
     * Show ANY incoming data:
     * - If looks like readable UTF-8 text -> show only text
     * - Else show only HEX
     *
     * IMPORTANT (as per your request):
     * - Do NOT prefix with RX(FFFF)
     * - Do NOT show "char1_ntf_data" as a received message
     */
    private fun handleNotification(uuid: UUID, value: ByteArray) {
        val hex = value.joinToString(" ") { b -> "%02X".format(b.toInt() and 0xFF) }

        log("📨 NOTIFICATION!")
        log("UUID: $uuid")
        log("HEX: $hex")
        log("SIZE: ${value.size} bytes")

        val rawText = try {
            String(value, Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }

        val trimmed = rawText.trim()

        val printableCount = trimmed.count { ch ->
            ch == '\n' || ch == '\r' || ch == '\t' || (ch.code in 32..126)
        }
        val ratio = if (trimmed.isNotEmpty()) printableCount.toFloat() / trimmed.length.toFloat() else 0f
        val looksLikeText = trimmed.isNotBlank() && ratio >= 0.75f

        // Filter: ignore this specific unwanted first payload
        if (looksLikeText && trimmed.equals("char1_ntf_data", ignoreCase = true)) {
            return
        }

        // Message to show (NO RX prefix)
        val msg = if (looksLikeText) {
            log("TEXT: $trimmed")
            trimmed
        } else {
            hex
        }

        if (msg.isBlank()) return

        _receivedMessages.value = _receivedMessages.value + msg
        _broadcastText.value = msg
    }

    fun startScan() {
        stopScan()
        _devices.value = emptyList()

        scanJob = scope.launch {
            log("🔍 Scanning...")
            bluetoothLeScanner?.startScan(scanCallback)
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        bluetoothLeScanner?.stopScan(scanCallback)
    }

    fun connectAndKeepAlive(address: String) {
        keepConnected = true
        currentDeviceAddress = address
        stopScan()

        scope.launch {
            connectToDevice(address)
        }
    }

    private fun connectToDevice(address: String) {
        try {
            log("📡 Connecting to $address...")
            _connState.value = ConnectionUiState.Connecting

            val device = bluetoothAdapter?.getRemoteDevice(address)
            if (device == null) {
                log("❌ Device not found")
                _connState.value = ConnectionUiState.Error("Device not found")
                return
            }

            bluetoothGatt?.close()

            bluetoothGatt = device.connectGatt(
                context,
                false,
                gattCallback,
                BluetoothDevice.TRANSPORT_LE
            )

        } catch (e: Exception) {
            log("❌ Connection error: ${e.message}")
            _connState.value = ConnectionUiState.Error(e.message ?: "Connection failed")
        }
    }

    /**
     * Returns true only if the CCCD write was successfully initiated.
     */
    private fun enableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        try {
            val props = characteristic.properties
            val remoteValue = when {
                hasIndicate(props) -> BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                hasNotify(props) -> BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                else -> null
            }

            if (remoteValue == null) {
                log("⏭️ Skip ${shortUuid(characteristic.uuid)} (no NOTIFY/INDICATE) props=${propsToString(props)}")
                return false
            }

            val cccd = characteristic.getDescriptor(CCCD_UUID)
            if (cccd == null) {
                log("⏭️ Skip ${shortUuid(characteristic.uuid)} (no CCCD) props=${propsToString(props)}")
                return false
            }

            val localEnabled = gatt.setCharacteristicNotification(characteristic, true)
            if (!localEnabled) {
                log("❌ setCharacteristicNotification failed for ${shortUuid(characteristic.uuid)}")
                return false
            }
            log("✅ Local notifications enabled for ${characteristic.uuid}")

            val writeInitiated = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                val result = gatt.writeDescriptor(cccd, remoteValue)
                result == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = remoteValue
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(cccd)
            }

            val kind =
                if (remoteValue.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)) "INDICATION"
                else "NOTIFICATION"

            if (writeInitiated) {
                log("✅ CCCD write initiated ($kind) for ${shortUuid(characteristic.uuid)}")
            } else {
                log("❌ CCCD write failed to initiate for ${shortUuid(characteristic.uuid)}")
            }

            return writeInitiated

        } catch (e: Exception) {
            log("❌ Enable notifications error: ${e.message}")
            return false
        }
    }

    fun sendText(text: String) {
        val gatt = bluetoothGatt
        if (gatt == null) {
            log("❌ Not connected")
            return
        }

        scope.launch {
            try {
                val service = gatt.getService(SERVICE_UUID)
                val txChar = service?.getCharacteristic(TX_CHAR_UUID)

                if (txChar == null) {
                    log("❌ TX characteristic not found")
                    return@launch
                }

                val data = text.toByteArray(Charsets.UTF_8)

                val writeSuccess = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    val result = gatt.writeCharacteristic(
                        txChar,
                        data,
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    )
                    result == BluetoothGatt.GATT_SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    txChar.value = data
                    @Suppress("DEPRECATION")
                    txChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    @Suppress("DEPRECATION")
                    gatt.writeCharacteristic(txChar)
                }

                if (writeSuccess) {
                    log("✅ Sent: $text")
                    _sentMessages.value = _sentMessages.value + text
                } else {
                    log("❌ Send failed to initiate")
                }

            } catch (e: Exception) {
                log("❌ Send error: ${e.message}")
            }
        }
    }

    fun disconnectManual() {
        keepConnected = false

        // ✅ IMMEDIATE UI reset (fixes: notification ON, device name, green dot, send box enabled)
        _connState.value = ConnectionUiState.Disconnected
        _notifyEnabled.value = false
        notifyEnableQueue.clear()
        notifyEnableInProgress = false
        notifySuccessCount = 0

        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        currentDeviceAddress = null
        log("👋 Disconnected")
    }

    fun clearIncoming() {
        _sentMessages.value = emptyList()
        _receivedMessages.value = emptyList()
        log("🗑️ Messages cleared")
    }
}
