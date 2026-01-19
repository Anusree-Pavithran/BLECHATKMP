package com.softland.blechatkmp.shared.ble

object BleUuids {
    // Freqchip Simple Profile
    const val SERVICE_UUID = "0000fff0-0000-1000-8000-00805f9b34fb"

    // Phone -> Device (WRITE)  (SP_IDX_CHAR3_VALUE = 0xFFF3)
    const val TX_CHAR_UUID = "0000fff3-0000-1000-8000-00805f9b34fb"

    // Device -> Phone (NOTIFY) (SP_IDX_CHAR4_VALUE = 0xFFF4)
    const val RX_CHAR_UUID = "0000fff4-0000-1000-8000-00805f9b34fb"
}
