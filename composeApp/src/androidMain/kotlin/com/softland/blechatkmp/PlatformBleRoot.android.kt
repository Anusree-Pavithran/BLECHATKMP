package com.softland.blechatkmp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.softland.blechatkmp.android.BleChatScreen
import com.softland.blechatkmp.android.NativeBleChatViewModel

@Composable
actual fun PlatformBleRoot() {
    val context = LocalContext.current
    val vm = remember { NativeBleChatViewModel(context) }

    // BleChatScreen handles BT and permissions internally
    BleChatScreen(vm = vm)
}