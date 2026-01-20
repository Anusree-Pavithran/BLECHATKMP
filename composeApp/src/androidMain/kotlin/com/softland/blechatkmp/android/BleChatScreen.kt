package com.softland.blechatkmp.android

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.core.content.ContextCompat
import com.softland.blechatkmp.shared.ble.ConnectionUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PendingAction { OPEN_DEVICES, QUICK_CONNECT }

private sealed class ChatItem {
    data class Sent(val text: String) : ChatItem()
    data class Received(val text: String) : ChatItem()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BleChatScreen(vm: NativeBleChatViewModel) {
    val context = LocalContext.current
    val prefs = remember { BlePrefs(context) }
    val btHelper = remember { AndroidBtHelper(context) }
    val scope = rememberCoroutineScope()

    val clipboardManager = LocalClipboardManager.current

    val bluetoothManager = remember {
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    }
    val adapter = bluetoothManager.adapter

    // --------- Dark / Neon colors (ONLY color changes) ----------
    val appBlack = Color(0xFF000000)
    val panelBlack = Color(0xFF0E0E0E)
    val panelBlack2 = Color(0xFF121212)
    val outlineDark = Color(0xFF2A2A2A)

    val textWhite = Color(0xFFEDEDED)
    val textGrey = Color(0xFFB5B5B5)

    val neonGreen = Color(0xFF00FF66) // incoming
    val neonBlue = Color(0xFF00B0FF)  // outgoing

    val errorRed = Color(0xFFFF3B30)
    // -----------------------------------------------------------

    // State
    val connState by vm.connState.collectAsState()
    val sentMessages by vm.sentMessages.collectAsState()
    val receivedMessages by vm.receivedMessages.collectAsState()
    val rxStatus by vm.rxStatus.collectAsState()
    val notifyEnabled by vm.notifyEnabled.collectAsState()
    val nearby by vm.devices.collectAsState()

    var messageText by remember { mutableStateOf("") }
    var showDevices by remember { mutableStateOf(false) }
    var tabIndex by remember { mutableStateOf(0) }
    var bonded by remember { mutableStateOf(emptyList<BondedUiDevice>()) }
    var lastAddress by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<PendingAction?>(null) }

    // Compact button style (padding + 2sp smaller)
    val compactBtnPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
    val baseBtnText = MaterialTheme.typography.labelLarge
    val compactBtnText: TextStyle =
        if (baseBtnText.fontSize != TextUnit.Unspecified) {
            baseBtnText.copy(fontSize = (baseBtnText.fontSize))
        } else {
            baseBtnText
        }

    // WhatsApp-like mixed chat list
    val listState = rememberLazyListState()
    val chatItems = remember { mutableStateListOf<ChatItem>() }
    var lastSentCount by remember { mutableStateOf(0) }
    var lastRecvCount by remember { mutableStateOf(0) }

    LaunchedEffect(sentMessages.size, receivedMessages.size) {
        if (sentMessages.isEmpty() && receivedMessages.isEmpty()) {
            chatItems.clear()
            lastSentCount = 0
            lastRecvCount = 0
            return@LaunchedEffect
        }

        if (sentMessages.size < lastSentCount || receivedMessages.size < lastRecvCount) {
            chatItems.clear()
            lastSentCount = 0
            lastRecvCount = 0
        }

        for (i in lastSentCount until sentMessages.size) {
            chatItems.add(ChatItem.Sent(sentMessages[i]))
        }
        for (i in lastRecvCount until receivedMessages.size) {
            chatItems.add(ChatItem.Received(receivedMessages[i]))
        }

        lastSentCount = sentMessages.size
        lastRecvCount = receivedMessages.size

        if (chatItems.isNotEmpty()) {
            listState.animateScrollToItem(chatItems.size - 1)
        }
    }

    // Permissions
    fun requiredPermissions() = if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun hasAllPermissions() = requiredPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun isBtEnabled() = try { adapter?.isEnabled == true } catch (_: Exception) { false }

    fun openDevices() {
        bonded = btHelper.bondedDevices()
        showDevices = true
        tabIndex = 0
        vm.stopScan()
    }

    fun runPending() {
        if (!hasAllPermissions() || !isBtEnabled()) return
        when (pending) {
            PendingAction.OPEN_DEVICES -> openDevices()
            PendingAction.QUICK_CONNECT -> {
                lastAddress?.let { vm.connectToDevice(it) } ?: openDevices()
            }
            null -> Unit
        }
        pending = null
    }

    val enableBtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { runPending() }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { runPending() }

    fun ensureBtAndPerms(action: PendingAction) {
        pending = action
        if (!hasAllPermissions()) {
            permLauncher.launch(requiredPermissions())
            return
        }
        if (!isBtEnabled()) {
            enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }
        runPending()
    }

    LaunchedEffect(showDevices, tabIndex) {
        if (showDevices && tabIndex == 1) {
            delay(15_000)
            vm.stopScan()
        }
    }

    Scaffold(
        containerColor = appBlack,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("BLE Chat", style = MaterialTheme.typography.titleLarge, color = textWhite)
                        Text(
                            when (connState) {
                                is ConnectionUiState.Connected -> (connState as ConnectionUiState.Connected).name
                                is ConnectionUiState.Connecting -> "Connecting..."
                                is ConnectionUiState.Error -> "Error"
                                else -> "Not connected"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = textGrey
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = appBlack,
                    titleContentColor = textWhite,
                    actionIconContentColor = textWhite
                ),
                actions = {
                    Box(
                        modifier = Modifier
                            .padding(end = 16.dp)
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(
                                when (connState) {
                                    is ConnectionUiState.Connected -> Color(0xFF4CAF50)
                                    is ConnectionUiState.Connecting -> Color(0xFFFFC107)
                                    is ConnectionUiState.Error -> Color(0xFFF44336)
                                    else -> Color(0xFF9E9E9E)
                                }
                            )
                    )
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(appBlack)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = panelBlack,
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            if (notifyEnabled) "✅" else "⚠️",
                            style = MaterialTheme.typography.titleMedium,
                            color = textWhite
                        )
                        Text(
                            if (notifyEnabled) "Notifications ON" else "Notifications OFF",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (notifyEnabled) neonGreen else errorRed
                        )
                    }

                    Text(
                        rxStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = textGrey,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(appBlack)
            ) {
                if (chatItems.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("💬", style = MaterialTheme.typography.displayLarge, color = textGrey.copy(alpha = 0.6f))
                        Spacer(Modifier.height(16.dp))
                        Text("No messages yet", style = MaterialTheme.typography.bodyLarge, color = textGrey)
                        Spacer(Modifier.height(8.dp))
                        Text("Send a message to start chatting", style = MaterialTheme.typography.bodyMedium, color = textGrey.copy(alpha = 0.8f))
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(chatItems) { item ->
                            val isSent = item is ChatItem.Sent
                            val bubbleColor = if (isSent) neonBlue else neonGreen
                            val textColor = Color.Black

                            val msgText = when (item) {
                                is ChatItem.Sent -> item.text
                                is ChatItem.Received -> item.text
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isSent) Arrangement.End else Arrangement.Start
                            ) {
                                Surface(
                                    shape = if (isSent) {
                                        RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
                                    } else {
                                        RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
                                    },
                                    color = bubbleColor,
                                    modifier = Modifier
                                        .widthIn(max = 300.dp)
                                        .pointerInput(msgText) {
                                            detectTapGestures(
                                                onLongPress = {
                                                    clipboardManager.setText(AnnotatedString(msgText))
                                                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                        }
                                ) {
                                    Text(
                                        text = msgText,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = textColor
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = panelBlack2,
                tonalElevation = 0.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = messageText,
                            onValueChange = { messageText = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Type a message...", color = textGrey) },
                            enabled = connState is ConnectionUiState.Connected,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (messageText.isNotBlank()) {
                                        vm.sendText(messageText)
                                        messageText = ""
                                    }
                                }
                            ),
                            shape = RoundedCornerShape(24.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = textWhite,
                                unfocusedTextColor = textWhite,
                                disabledTextColor = textGrey,
                                cursorColor = neonBlue,
                                focusedBorderColor = neonBlue,
                                unfocusedBorderColor = outlineDark,
                                disabledBorderColor = outlineDark,
                                focusedContainerColor = appBlack,
                                unfocusedContainerColor = appBlack,
                                disabledContainerColor = appBlack
                            )
                        )

                        Button(
                            onClick = {
                                if (messageText.isNotBlank()) {
                                    vm.sendText(messageText)
                                    messageText = ""
                                }
                            },
                            modifier = Modifier.size(56.dp),
                            enabled = messageText.isNotBlank() && connState is ConnectionUiState.Connected,
                            contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = neonBlue,
                                contentColor = Color.Black,
                                disabledContainerColor = outlineDark,
                                disabledContentColor = textGrey
                            )
                        ) {
                            Text("📤", style = MaterialTheme.typography.titleLarge)
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                when (connState) {
                                    is ConnectionUiState.Connected -> vm.disconnectManual()
                                    else -> ensureBtAndPerms(PendingAction.QUICK_CONNECT)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = compactBtnPadding,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = neonBlue,
                                contentColor = Color.Black,
                                disabledContainerColor = outlineDark,
                                disabledContentColor = textGrey
                            )
                        ) {
                            Text(
                                when (connState) {
                                    is ConnectionUiState.Connected -> "🔌 Disconnect"
                                    else -> if (lastAddress == null) "🔗 Connect" else "🔗 Reconnect"
                                },
                                style = compactBtnText
                            )
                        }

                        OutlinedButton(
                            onClick = { ensureBtAndPerms(PendingAction.OPEN_DEVICES) },
                            modifier = Modifier.weight(1f),
                            contentPadding = compactBtnPadding,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = neonGreen,
                                containerColor = Color.Transparent
                            )
                        ) {
                            Text("📱 Devices", style = compactBtnText)
                        }

                        if (chatItems.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { vm.clearIncoming() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = textGrey,
                                    containerColor = Color.Transparent
                                )
                            ) {
                                Text("🗑️")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDevices) {
        AlertDialog(
            onDismissRequest = {
                showDevices = false
                vm.stopScan()
            },
            title = { Text("Select Device", color = textWhite) },
            text = {
                Column {
                    TabRow(
                        selectedTabIndex = tabIndex,
                        containerColor = appBlack,
                        contentColor = textWhite
                    ) {
                        Tab(
                            selected = tabIndex == 0,
                            onClick = {
                                tabIndex = 0
                                bonded = btHelper.bondedDevices()
                                vm.stopScan()
                            },
                            text = { Text("Paired", color = if (tabIndex == 0) neonGreen else textGrey) }
                        )
                        Tab(
                            selected = tabIndex == 1,
                            onClick = {
                                tabIndex = 1
                                vm.startScan()
                            },
                            text = { Text("Nearby", color = if (tabIndex == 1) neonGreen else textGrey) }
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    //need copying message
                    if (tabIndex == 0) {
                        if (bonded.isEmpty()) {
                            Text(
                                "No paired devices",
                                modifier = Modifier.padding(16.dp),
                                textAlign = TextAlign.Center,
                                color = textGrey
                            )
                        } else {
                            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                                items(bonded) { device ->
                                    ListItem(
                                        headlineContent = { Text(device.name ?: "Unknown", color = textWhite) },
                                        supportingContent = { Text(device.address, color = textGrey) },
                                        modifier = Modifier
                                            .background(appBlack)
                                            .clickable {
                                                lastAddress = device.address
                                                prefs.saveLastIdentifier(device.address)
                                                vm.connectToDevice(device.address)
                                                showDevices = false
                                            },
                                        colors = ListItemDefaults.colors(
                                            containerColor = appBlack,
                                            headlineColor = textWhite,
                                            supportingColor = textGrey
                                        )
                                    )
                                    HorizontalDivider(color = outlineDark)
                                }
                            }
                        }
                    } else {
                        if (nearby.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CircularProgressIndicator(color = neonGreen)
                                Spacer(Modifier.height(16.dp))
                                Text("Scanning for devices...", color = textGrey)
                            }
                        } else {
                            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                                items(nearby) { device ->
                                    val address = device.identifier
                                    ListItem(
                                        headlineContent = { Text(device.name ?: "Unknown", color = textWhite) },
                                        supportingContent = {
                                            Column {
                                                Text(address, color = textGrey)
                                                Text(
                                                    "RSSI: ${device.rssi} dBm",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = textGrey
                                                )
                                            }
                                        },
                                        trailingContent = {
                                            Button(
                                                onClick = {
                                                    lastAddress = address
                                                    prefs.saveLastIdentifier(address)
                                                    vm.connectToDevice(address)
                                                    showDevices = false
                                                },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = neonBlue,
                                                    contentColor = Color.Black
                                                )
                                            ) {
                                                Text("Connect")
                                            }
                                        },
                                        colors = ListItemDefaults.colors(
                                            containerColor = appBlack,
                                            headlineColor = textWhite,
                                            supportingColor = textGrey
                                        )
                                    )
                                    HorizontalDivider(color = outlineDark)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDevices = false
                        vm.stopScan()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = neonBlue)
                ) {
                    Text("Close")
                }
            },
            containerColor = panelBlack2,
            titleContentColor = textWhite,
            textContentColor = textWhite
        )
    }
}
