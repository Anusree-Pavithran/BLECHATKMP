package com.softland.blechatkmp

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
fun App() {
    MaterialTheme {
        PlatformBleRoot()
    }
}

@Composable
expect fun PlatformBleRoot()

@Preview
@Composable
fun AppPreview() {
    App()
}
