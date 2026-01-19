package com.softland.blechatkmp.android

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat

/**
 * Helper class for Android Bluetooth operations
 * Handles bonded devices and pairing
 */
class AndroidBtHelper(private val context: Context) {

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private val adapter: BluetoothAdapter? = bluetoothManager.adapter

    /**
     * Check if we have BLUETOOTH_CONNECT permission
     */
    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= 31) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true // Permission not required on older versions
        }
    }

    /**
     * Get list of bonded (paired) devices
     */
    fun bondedDevices(): List<BondedUiDevice> {
        if (!hasConnectPermission()) {
            println("AndroidBtHelper: Missing BLUETOOTH_CONNECT permission")
            return emptyList()
        }

        return try {
            adapter?.bondedDevices
                ?.map { device ->
                    BondedUiDevice(
                        address = device.address,
                        name = tryGetDeviceName(device)
                    )
                }
                ?: emptyList()
        } catch (e: SecurityException) {
            println("AndroidBtHelper: SecurityException getting bonded devices: ${e.message}")
            emptyList()
        }
    }

    /**
     * Try to get device name, returns null if permission denied
     */
    private fun tryGetDeviceName(device: BluetoothDevice): String? {
        return try {
            device.name
        } catch (e: SecurityException) {
            null
        }
    }

    /**
     * Try to get device name by address
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun tryGetName(address: String): String? {
        if (!hasConnectPermission()) return null

        return try {
            adapter?.getRemoteDevice(address)?.name
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Check if a device is bonded/paired
     */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun isBonded(address: String): Boolean {
        if (!hasConnectPermission()) return false

        return try {
            val device = adapter?.getRemoteDevice(address) ?: return false
            device.bondState == BluetoothDevice.BOND_BONDED
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Initiate pairing with a device
     */
    fun createBond(address: String): Boolean {
        if (!hasConnectPermission()) {
            println("AndroidBtHelper: Missing BLUETOOTH_CONNECT permission for pairing")
            return false
        }

        return try {
            val device = adapter?.getRemoteDevice(address) ?: return false
            device.createBond()
        } catch (e: SecurityException) {
            println("AndroidBtHelper: SecurityException creating bond: ${e.message}")
            false
        } catch (e: Exception) {
            println("AndroidBtHelper: Exception creating bond: ${e.message}")
            false
        }
    }
}