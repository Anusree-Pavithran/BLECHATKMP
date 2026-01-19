//@file:OptIn(com.juul.kable.ExperimentalApi::class)
//
//package com.softland.blechatkmp.shared.ble
//
//import kotlinx.coroutines.CancellationException
//import kotlinx.coroutines.CoroutineScope
//import kotlinx.coroutines.Job
//import kotlinx.coroutines.delay
//import kotlinx.coroutines.flow.*
//import kotlinx.coroutines.isActive
//import kotlinx.coroutines.launch
//import kotlinx.coroutines.withTimeout
//import kotlinx.coroutines.withTimeoutOrNull
//import kotlin.uuid.ExperimentalUuidApi
//import kotlin.uuid.Uuid
//
//class BleChatClient(private val scope: CoroutineScope) {
//
//    private val scanner = Scanner { }
//
//    private val sharedAdvertisements: SharedFlow<Advertisement> =
//        scanner.advertisements
//            .catch { e ->
//                if (e !is CancellationException) {
//                    println("BLECHAT: Scanner flow error: ${e.message ?: e}")
//                }
//            }
//            .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000), replay = 0)
//
//    private var scanJob: Job? = null
//    private var connectJob: Job? = null
//    private var observeJob: Job? = null
//    private var pollReadJob: Job? = null
//    private var advMonitorJob: Job? = null
//
//    private var keepConnected = false
//    private var peripheral: Peripheral? = null
//    private var connectionScope: CoroutineScope? = null
//
//    private val advCache = LinkedHashMap<Identifier, Advertisement>()
//    private var monitoredIdentifier: Identifier? = null
//
//    // Track if we've received ANY notification
//    private var hasReceivedNotification = false
//    private var notificationTestTimer: Job? = null
//
//    @OptIn(ExperimentalUuidApi::class)
//    private val serviceUuid = Uuid.parse(BleUuids.SERVICE_UUID)
//
//    @OptIn(ExperimentalUuidApi::class)
//    private val txChar = characteristicOf(serviceUuid, Uuid.parse(BleUuids.TX_CHAR_UUID))
//
//    @OptIn(ExperimentalUuidApi::class)
//    private val rxChar = characteristicOf(serviceUuid, Uuid.parse(BleUuids.RX_CHAR_UUID))
//
//    @OptIn(ExperimentalUuidApi::class)
//    private val rxAltChar = characteristicOf(serviceUuid, Uuid.parse(BleUuids.RX_ALT_UUID))
//
//    @OptIn(ExperimentalUuidApi::class)
//    private val rxFff5Char = characteristicOf(serviceUuid, Uuid.parse("0000fff5-0000-1000-8000-00805f9b34fb"))
//
//    @OptIn(ExperimentalUuidApi::class)
//    private val cccdUuid = Uuid.parse("00002902-0000-1000-8000-00805f9b34fb")
//
//    @OptIn(ExperimentalUuidApi::class)
//    private val rxCccd: Descriptor = descriptorOf(serviceUuid, Uuid.parse(BleUuids.RX_CHAR_UUID), cccdUuid)
//
//    @OptIn(ExperimentalUuidApi::class)
//    private val rxAltCccd: Descriptor = descriptorOf(serviceUuid, Uuid.parse(BleUuids.RX_ALT_UUID), cccdUuid)
//
//    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
//    val devices: StateFlow<List<DiscoveredDevice>> = _devices.asStateFlow()
//
//    private val _connState = MutableStateFlow<ConnectionUiState>(ConnectionUiState.Disconnected)
//    val connState: StateFlow<ConnectionUiState> = _connState.asStateFlow()
//
//    private val _sentMessages = MutableStateFlow<List<String>>(emptyList())
//    val sentMessages: StateFlow<List<String>> = _sentMessages.asStateFlow()
//
//    private val _receivedMessages = MutableStateFlow<List<String>>(emptyList())
//    val receivedMessages: StateFlow<List<String>> = _receivedMessages.asStateFlow()
//
//    private val _rxStatus = MutableStateFlow("RX: idle")
//    val rxStatus: StateFlow<String> = _rxStatus.asStateFlow()
//
//    private val _notifyEnabled = MutableStateFlow(false)
//    val notifyEnabled: StateFlow<Boolean> = _notifyEnabled.asStateFlow()
//
//    private val _broadcastText = MutableStateFlow("")
//    val broadcastText: StateFlow<String> = _broadcastText.asStateFlow()
//
//    private fun log(msg: String) {
//        println("BLECHAT: $msg")
//        _rxStatus.value = msg
//    }
//
//    fun startScan() {
//        scanJob?.cancel()
//        advCache.clear()
//        _devices.value = emptyList()
//
//        scanJob = scope.launch {
//            val map = LinkedHashMap<Identifier, DiscoveredDevice>()
//
//            sharedAdvertisements.collect { ad ->
//                advCache[ad.identifier] = ad
//                map[ad.identifier] = DiscoveredDevice(ad.identifier, ad.name, ad.rssi)
//                _devices.value = map.values.toList()
//
//                val watch = monitoredIdentifier
//                if (watch == null || ad.identifier == watch) {
//                    updateBroadcastFromAdvertisement(ad)
//                }
//            }
//        }
//    }
//
//    fun stopScan() {
//        scanJob?.cancel()
//        scanJob = null
//    }
//
//    fun connectAndKeepAlive(identifier: Identifier) {
//        monitoredIdentifier = identifier
//        keepConnected = true
//        stopScan()
//
//        connectJob?.cancel()
//        connectJob = scope.launch {
//            var attempt = 0
//
//            while (keepConnected) {
//                attempt++
//                _notifyEnabled.value = false
//                hasReceivedNotification = false
//                _rxStatus.value = "RX: connecting..."
//
//                val backoffMs = (600L + (attempt.coerceAtMost(6) * 350L))
//
//                try {
//                    _connState.value = ConnectionUiState.Connecting
//                    delay(250)
//
//                    val ad = advCache[identifier] ?: rediscoverOnce(identifier)
//                    if (ad == null) {
//                        _connState.value = ConnectionUiState.Error("Device not found. Scan again.")
//                        delay(1200)
//                        continue
//                    }
//
//                    updateBroadcastFromAdvertisement(ad)
//                    cleanupPeripheral()
//
//                    val p = Peripheral(ad) { }
//                    peripheral = p
//
//                    val cs = p.connect()
//                    connectionScope = cs
//
//                    withTimeout(15_000) {
//                        p.services.filterNotNull().first()
//                        log("Services discovered successfully")
//                    }
//
//                    // Log characteristic properties for debugging
//                    logCharacteristicProperties(p)
//
//                    val name = p.name ?: identifier.toString()
//                    _connState.value = ConnectionUiState.Connected(name)
//                    log("Connected: $name (attempt=$attempt)")
//
//                    delay(800)
//
//                    cs.launch {
//                        try {
//                            // Try to enable notifications
//                            val notifySuccess = enableNotifications(p)
//
//                            delay(300)
//
//                            // Start observation
//                            startRxObservation(cs, p)
//
//                            // Start a timer to check if notifications actually work
//                            startNotificationTest(cs, p)
//
//                            // Start ADV monitor
//                            startAdvertisementMonitor(cs, identifier)
//                        } catch (e: Exception) {
//                            log("Setup error: ${e.message ?: e}")
//                            if (e !is CancellationException) {
//                                throw e
//                            }
//                        }
//                    }
//
//                    p.state.first { it is State.Disconnected }
//
//                    _notifyEnabled.value = false
//                    hasReceivedNotification = false
//                    connectionScope = null
//
//                    if (keepConnected) {
//                        _connState.value = ConnectionUiState.Error("Disconnected, retrying…")
//                        delay(backoffMs)
//                    }
//                } catch (t: Throwable) {
//                    _notifyEnabled.value = false
//                    hasReceivedNotification = false
//                    connectionScope = null
//                    val errorMsg = when {
//                        t is CancellationException -> "Connection cancelled"
//                        t.message?.contains("timeout", ignoreCase = true) == true -> "Connection timeout"
//                        else -> "Connect failed: ${t.message }"
//                    }
//                    _connState.value = ConnectionUiState.Error(errorMsg)
//                    log(errorMsg)
//                    cleanupPeripheral()
//                    if (keepConnected) delay(backoffMs)
//                }
//            }
//
//            _notifyEnabled.value = false
//            hasReceivedNotification = false
//            connectionScope = null
//            _connState.value = ConnectionUiState.Disconnected
//            _rxStatus.value = "RX: idle"
//        }
//    }
//
//    /**
//     * Log what the characteristics actually support AND their current values
//     */
//    @OptIn(ExperimentalUuidApi::class)
//    private suspend fun logCharacteristicProperties(p: Peripheral) {
//        try {
//            val services = p.services.first()
//            log("📋 Discovered ${services?.size} service(s)")
//
//            if (services != null) {
//                for (service in services) {
//                    if (service.serviceUuid == serviceUuid) {
//                        log("📦 Found target service: ${service.serviceUuid}")
//                        for (char in service.characteristics) {
//                            log("   📝 Characteristic: ${char.characteristicUuid}")
//
//                            // Try to read to check if readable AND see the data
//                            val readResult = runCatching { p.read(char) }
//                            if (readResult.isSuccess) {
//                                val data = readResult.getOrNull()
//                                val text = data?.toPrettyText() ?: "(empty)"
//                                log("      READ: ✅ Data: $text")
//                            } else {
//                                log("      READ: ❌")
//                            }
//
//                            // Log descriptors
//                            if (char.descriptors.isNotEmpty()) {
//                                log("      Descriptors: ${char.descriptors.size}")
//                                for (desc in char.descriptors) {
//                                    log("         └─ ${desc.descriptorUuid}")
//                                }
//                            }
//                        }
//                    }
//                }
//            }
//        } catch (e: Exception) {
//            log("Failed to log properties: ${e.message}")
//        }
//    }
//
//    /**
//     * Test if notifications actually arrive within 3 seconds
//     */
//    private fun startNotificationTest(cs: CoroutineScope, p: Peripheral) {
//        notificationTestTimer?.cancel()
//        notificationTestTimer = cs.launch {
//            delay(3000) // Wait 3 seconds
//
//            if (!hasReceivedNotification) {
//                log("⚠️  No notifications received - starting continuous polling")
//                log("📡 Polling will check for new data every 300ms")
//                // Start continuous polling since notifications don't work
//                startContinuousPolling(cs, p)
//            } else {
//                log("✅ Notifications working!")
//            }
//        }
//    }
//
//    /**
//     * Continuously poll for data when notifications don't work
//     */
//    private fun startContinuousPolling(cs: CoroutineScope, p: Peripheral) {
//        if (pollReadJob?.isActive == true) {
//            return
//        }
//
//        pollReadJob?.cancel()
//        pollReadJob = cs.launch {
//            log("🔄 Continuous polling started (300ms interval)")
//
//            var lastData: String? = null
//            var consecutiveErrors = 0
//
//            while (isActive) {
//                delay(300) // Poll every 300ms
//
//                try {
//                    // Try to read from characteristics
//                    val readBytes = runCatching { p.read(rxAltChar) }.getOrNull()
//                        ?: runCatching { p.read(rxChar) }.getOrNull()
//
//                    if (readBytes != null && readBytes.isNotEmpty()) {
//                        consecutiveErrors = 0
//
//                        // Decode to text
//                        val receivedText = readBytes.toList().mapNotNull { byte ->
//                            val int = byte.toInt() and 0xFF
//                            if (int in 32..126) int.toChar() else null
//                        }.joinToString("")
//
//                        // Only add if it's new data and not static placeholder
//                        if (receivedText.isNotBlank() &&
//                            receivedText != lastData &&
//                            !receivedText.contains("CHAR") &&
//                            receivedText != "VALUE") {
//
//                            val hex = readBytes.joinToString("-") { b ->
//                                b.toUByte().toString(16).padStart(2, '0').uppercase()
//                            }
//
//                            log("📨 Polled data: $receivedText (HEX: $hex)")
//                            _receivedMessages.value = _receivedMessages.value + receivedText
//                            lastData = receivedText
//                        }
//                    }
//                } catch (e: Exception) {
//                    consecutiveErrors++
//                    if (consecutiveErrors > 20) {
//                        log("❌ Too many read errors, stopping polling")
//                        break
//                    }
//                    if (consecutiveErrors == 1) {
//                        log("⚠️  Read error: ${e.message}")
//                    }
//                }
//            }
//
//            log("🔕 Continuous polling stopped")
//        }
//    }
//
//    private suspend fun enableNotifications(p: Peripheral): Boolean {
//        val enableNotifyAndIndicate = byteArrayOf(0x03, 0x00)
//        val enableNotifyOnly = byteArrayOf(0x01, 0x00)
//
//        var rxSuccess = false
//        var altSuccess = false
//
//        // Try primary RX characteristic
//        try {
//            p.write(rxCccd, enableNotifyAndIndicate)
//            log("✅ RX (FFF4) CCCD enabled: notify+indicate (0x03)")
//            rxSuccess = true
//        } catch (e: Exception) {
//            log("⚠️  RX (FFF4) CCCD failed with 0x03: ${e.message}")
//            try {
//                p.write(rxCccd, enableNotifyOnly)
//                log("✅ RX (FFF4) CCCD enabled: notify only (0x01)")
//                rxSuccess = true
//            } catch (e2: Exception) {
//                log("❌ RX (FFF4) CCCD write failed: ${e2.message}")
//            }
//        }
//
//        // Try alternative RX characteristic
//        try {
//            p.write(rxAltCccd, enableNotifyAndIndicate)
//            log("✅ RX_ALT CCCD enabled: notify+indicate (0x03)")
//            altSuccess = true
//        } catch (e: Exception) {
//            // Alt characteristic may not exist, this is OK
//            if (!e.message.isNullOrBlank()) {
//                log("⚠️  RX_ALT CCCD skipped: ${e.message}")
//            }
//        }
//
//        if (rxSuccess || altSuccess) {
//            _notifyEnabled.value = true
//            log("✅ CCCD write successful - waiting for notifications...")
//            delay(200)
//            return true
//        } else {
//            log("❌ Failed to enable notifications on any characteristic")
//            return false
//        }
//    }
//
//    private fun startRxObservation(cs: CoroutineScope, p: Peripheral) {
//        observeJob?.cancel()
//
//        fun createFlow(label: String, ch: Characteristic) =
//            p.observe(ch)
//                .onStart {
//                    log("🔔 Observation started: $label")
//                }
//                .map { bytes ->
//                    hasReceivedNotification = true
//                    notificationTestTimer?.cancel() // Cancel the test timer
//                    pollReadJob?.cancel() // Stop polling since notifications work
//                    pollReadJob = null
//
//                    // Show data in multiple formats
//                    val text = bytes.toPrettyText()
//                    val hex = bytes.joinToString("-") { b ->
//                        b.toUByte().toString(16).padStart(2, '0').uppercase()
//                    }
//                    log("📨 NOTIFICATION from $label: ${bytes.size} bytes")
//                    log("   HEX: $hex")
//                    log("   TXT: $text")
//
//                    label to (hex to text)
//                }
//                .catch { e ->
//                    if (e !is CancellationException) {
//                        log("❌ Observation error ($label): ${e.message ?: e}")
//                    }
//                }
//                .onCompletion { cause ->
//                    if (cause != null && cause !is CancellationException) {
//                        log("⚠️  Observation completed with error ($label): ${cause.message}")
//                    } else {
//                        log("🔕 Observation stopped: $label")
//                    }
//                }
//
//        observeJob = cs.launch {
//            try {
//                merge(
//                    createFlow("NOTIFY_FFF4", rxChar),
//                    createFlow("NOTIFY_ALT_RX", rxAltChar),
//                ).collect { (label, data) ->
//                    val (hex, text) = data
//                    log("📬 RX <$label>: $hex")
//
//                    // Convert hex to readable text (decode ASCII)
//                    val receivedText = hex.split("-")
//                        .mapNotNull { it.toIntOrNull(16) }
//                        .filter { it in 32..126 || it == 10 || it == 13 } // printable chars + newlines
//                        .map { it.toChar() }
//                        .joinToString("")
//                        .trim()
//
//                    if (receivedText.isNotBlank()) {
//                        _receivedMessages.value = _receivedMessages.value + receivedText
//                        log("✅ Received: $receivedText")
//                    }
//                }
//            } catch (e: Exception) {
//                if (e !is CancellationException) {
//                    log("❌ Observation collection error: ${e.message ?: e}")
//                }
//            }
//        }
//    }
//
//
//    fun resubscribeRx() {
//        val p = peripheral ?: return
//        val cs = connectionScope ?: return
//
//        observeJob?.cancel()
//        pollReadJob?.cancel()
//        hasReceivedNotification = false
//
//        cs.launch {
//            try {
//                log("Resubscribing to notifications...")
//                enableNotifications(p)
//                delay(300)
//                startRxObservation(cs, p)
//                startNotificationTest(cs, p)
//                log("Resubscribed successfully")
//            } catch (e: Exception) {
//                log("Resubscribe failed: ${e.message ?: e}")
//            }
//        }
//    }
//
//    private fun startAdvertisementMonitor(cs: CoroutineScope, identifier: Identifier) {
//        advMonitorJob?.cancel()
//        advMonitorJob = cs.launch {
//            log("📡 ADV monitor started")
//
//            sharedAdvertisements
//                .filter { it.identifier == identifier }
//                .catch { e ->
//                    if (e !is CancellationException) log("ADV monitor error: ${e.message ?: e}")
//                }
//                .collect { ad ->
//                    advCache[ad.identifier] = ad
//                    updateBroadcastFromAdvertisement(ad)
//                }
//        }
//    }
//
//    @OptIn(ExperimentalUuidApi::class)
//    private fun updateBroadcastFromAdvertisement(ad: Advertisement) {
//        val sb = StringBuilder()
//
//        sb.appendLine("ADV:")
//        sb.appendLine("name=${ad.name ?: "(no name)"}  rssi=${ad.rssi}")
//
//        val md = ad.manufacturerData
//        if (md != null) {
//            val mfgHex = md.data.joinToString("-") { b ->
//                b.toUByte().toString(16).padStart(2, '0').uppercase()
//            }
//
//            // Try to decode as text
//            val mfgText = md.data.toList().mapNotNull { byte ->
//                val int = byte.toInt() and 0xFF
//                if (int in 32..126) int.toChar() else null
//            }.joinToString("")
//
//            sb.appendLine("mfgCode=${md.code}")
//            sb.appendLine("mfgHex=$mfgHex")
//            if (mfgText.isNotBlank()) {
//                sb.appendLine("mfgText=$mfgText")
//
//                // Add manufacturer data text to received messages if it's real data
//                if (!mfgText.contains("CHAR") && mfgText.length >= 2) {
//                    _receivedMessages.value = _receivedMessages.value + mfgText
//                    log("📨 ADV Data: $mfgText")
//                }
//            }
//        } else {
//            sb.appendLine("mfg=(none)")
//        }
//
//        val uuids = ad.uuids
//        if (uuids.isNotEmpty()) {
//            sb.appendLine("uuids=${uuids.joinToString()}")
//            for (u in uuids) {
//                val sd = ad.serviceData(u)
//                if (sd != null && sd.isNotEmpty()) {
//                    val svcHex = sd.joinToString("-") { b ->
//                        b.toUByte().toString(16).padStart(2, '0').uppercase()
//                    }
//
//                    // Try to decode as text
//                    val svcText = sd.toList().mapNotNull { byte ->
//                        val int = byte.toInt() and 0xFF
//                        if (int in 32..126) int.toChar() else null
//                    }.joinToString("")
//
//                    sb.appendLine("svc[$u]Hex=$svcHex")
//                    if (svcText.isNotBlank()) {
//                        sb.appendLine("svc[$u]Text=$svcText")
//
//                        // Add service data text to received messages if it's real data
//                        if (!svcText.contains("CHAR") && svcText.length >= 2) {
//                            _receivedMessages.value = _receivedMessages.value + svcText
//                            log("📨 SVC Data: $svcText")
//                        }
//                    }
//                }
//            }
//        } else {
//            sb.appendLine("uuids=(none)")
//        }
//
//        _broadcastText.value = sb.toString().trimEnd()
//    }
//
//    suspend fun sendText(text: String) {
//        val p = peripheral ?: run {
//            _connState.value = ConnectionUiState.Error("Not connected")
//            return
//        }
//
//        val data = text.encodeToByteArray()
//
//        try {
//            p.write(txChar, data)
//            log("✅ TX sent (${data.size}B): $text")
//
//            // Add to sent messages list
//            _sentMessages.value = _sentMessages.value + text
//
//            // Start polling for response (max 5 seconds, every 200ms)
//            pollForResponse(p, maxAttempts = 25)
//        } catch (e: Exception) {
//            _connState.value = ConnectionUiState.Error("TX write failed: ${e.message}")
//            log("❌ TX failed: ${e.message}")
//        }
//    }
//
//    private suspend fun pollForResponse(p: Peripheral, maxAttempts: Int = 25) {
//        var attempts = 0
//        var lastData: String? = null
//
//        while (attempts < maxAttempts) {
//            delay(200) // Poll every 200ms
//            attempts++
//
//            try {
//                // Try reading from characteristics that might have the response
//                val readBytes = runCatching { p.read(rxAltChar) }.getOrNull()
//                    ?: runCatching { p.read(rxChar) }.getOrNull()
//
//                if (readBytes != null && readBytes.isNotEmpty()) {
//                    val hex = readBytes.joinToString("-") { b ->
//                        b.toUByte().toString(16).padStart(2, '0').uppercase()
//                    }
//
//                    // Decode hex to ASCII text
//                    val receivedText = readBytes.toList().mapNotNull { byte ->
//                        val int = byte.toInt() and 0xFF
//                        if (int in 32..126) int.toChar() else null
//                    }.joinToString("")
//
//                    // Check if this is new data (not the same as last read)
//                    if (receivedText.isNotBlank() && receivedText != lastData &&
//                        !receivedText.contains("CHAR") && receivedText != "VALUE") {
//
//                        log("📨 RX Response: $receivedText (HEX: $hex)")
//                        _receivedMessages.value = _receivedMessages.value + receivedText
//                        return // Got response, stop polling
//                    }
//
//                    lastData = receivedText
//                }
//            } catch (e: Exception) {
//                log("⚠️  Poll attempt $attempts failed: ${e.message}")
//            }
//        }
//
//        log("⏱️  Response timeout after ${maxAttempts * 200}ms")
//    }
//
//
//    suspend fun readNow() {
//        val p = peripheral ?: return
//
//        try {
//            // Try all readable characteristics
//            val readBytes =
//                runCatching { p.read(rxFff5Char) }.getOrNull()
//                    ?: runCatching { p.read(rxAltChar) }.getOrNull()
//                    ?: runCatching { p.read(rxChar) }.getOrNull()
//
//            if (readBytes != null && readBytes.isNotEmpty()) {
//                val text = readBytes.toPrettyText()
//                log("📖 RX <READ_NOW> (${readBytes.size}B): $text")
//                _receivedMessages.value = _receivedMessages.value + text
//            } else {
//                log("📭 RX <READ_NOW>: empty/no data")
//            }
//        } catch (e: Exception) {
//            log("❌ Read failed: ${e.message}")
//        }
//    }
//
//    fun clearIncoming() {
//        _sentMessages.value = emptyList()
//        _receivedMessages.value = emptyList()
//        _broadcastText.value = ""
//        log("🗑️  Cleared all messages")
//    }
//
//    suspend fun disconnectManual() {
//        log("👋 Manual disconnect requested")
//        keepConnected = false
//        cleanupPeripheral()
//    }
//
//    private suspend fun rediscoverOnce(identifier: Identifier): Advertisement? {
//        log("🔍 Rediscovering device...")
//        return withTimeoutOrNull(15_000) {
//            sharedAdvertisements.first { ad ->
//                advCache[ad.identifier] = ad
//                ad.identifier == identifier
//            }
//        }.also {
//            if (it != null) {
//                log("✅ Device rediscovered")
//            } else {
//                log("❌ Rediscovery timeout")
//            }
//        }
//    }
//
//    private suspend fun cleanupPeripheral() {
//        try { observeJob?.cancel() } catch (_: Throwable) {}
//        try { pollReadJob?.cancel() } catch (_: Throwable) {}
//        try { advMonitorJob?.cancel() } catch (_: Throwable) {}
//        try { notificationTestTimer?.cancel() } catch (_: Throwable) {}
//
//        observeJob = null
//        pollReadJob = null
//        advMonitorJob = null
//        notificationTestTimer = null
//
//        _notifyEnabled.value = false
//        hasReceivedNotification = false
//
//        try { peripheral?.disconnect() } catch (_: Throwable) {}
//        try { peripheral?.close() } catch (_: Throwable) {}
//
//        peripheral = null
//        connectionScope = null
//
//        log("🧹 Peripheral cleaned up")
//    }
//
//    private fun ByteArray.toPrettyText(): String {
//        val s = runCatching { decodeToString() }.getOrNull()?.trimEnd('\r', '\n')
//        if (!s.isNullOrEmpty() && s.isMostlyPrintable()) return s
//        return joinToString(" ") { b -> b.toUByte().toString(16).padStart(2, '0').uppercase() }
//    }
//
//    private fun String.isMostlyPrintable(): Boolean {
//        if (isEmpty()) return false
//        var printable = 0
//        for (c in this) {
//            if (c == '\n' || c == '\r' || c == '\t') printable++
//            else if (c.code in 32..126) printable++
//        }
//        return printable >= (length * 0.75)
//    }
//}