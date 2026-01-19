package com.softland.blechatkmp.android

/**
 * Represents a paired/bonded Bluetooth device
 */
data class BondedUiDevice(
    val address: String,
    val name: String?
)