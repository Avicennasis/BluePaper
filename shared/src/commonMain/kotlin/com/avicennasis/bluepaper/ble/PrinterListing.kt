package com.avicennasis.bluepaper.ble

import com.avicennasis.bluepaper.config.DeviceRegistry
import com.avicennasis.bluepaper.config.PrinterProtocol

/** Decides which discovered devices appear in the printer list. */
object PrinterListing {

    /** GATT services a TSPL printer prints over (the Y813BT's `18f0` and `ff00`). */
    private val TSPL_SERVICE_PREFIXES = listOf("000018f0-", "0000ff00-")

    /**
     * True for a supported printer in a language this platform prints ([protocols]). A TSPL
     * printer over Bluetooth must also be its LE side: dual-mode printers like the Y813BT show up
     * twice in discovery ("Y813BT-3456_LE" and the classic "Y813BT-3456"), and only the LE one
     * connects over GATT.
     */
    fun isListable(device: ScannedDevice, protocols: Set<PrinterProtocol>): Boolean {
        val config = DeviceRegistry.modelForName(device.name)?.let(DeviceRegistry::get) ?: return false
        if (config.protocol !in protocols) return false
        if (config.protocol == PrinterProtocol.TSPL && device.transport == DeviceTransport.BLUETOOTH) {
            return device.name.endsWith("_LE", ignoreCase = true) ||
                device.serviceUuids.any { uuid -> TSPL_SERVICE_PREFIXES.any { uuid.lowercase().startsWith(it) } }
        }
        return true
    }
}
