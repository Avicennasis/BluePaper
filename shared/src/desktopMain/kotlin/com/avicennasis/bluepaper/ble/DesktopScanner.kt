package com.avicennasis.bluepaper.ble

import com.avicennasis.bluepaper.ble.serial.UsbPrinterFinder
import com.avicennasis.bluepaper.config.PrinterProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** Bluetooth discovery plus printers on USB, which are listed alongside paired Bluetooth printers. */
class DesktopScanner(
    private val bluetooth: BleScanner,
    private val usb: UsbPrinterFinder,
    /** Label printers on /dev/usb/lp (see [com.avicennasis.bluepaper.ble.usblp.UsbLabelPrinterFinder]). */
    private val labelPrinters: () -> List<ScannedDevice>,
) : BleScanner {

    override val supportedProtocols: Set<PrinterProtocol> = setOf(PrinterProtocol.NIIMBOT, PrinterProtocol.TSPL)

    override fun scan(namePrefix: String): Flow<ScannedDevice> = bluetooth.scan(namePrefix)

    override suspend fun pairedDevices(): List<ScannedDevice> {
        val bluetoothResult = runCatching { bluetooth.pairedDevices() }
        val usbPrinters = withContext(Dispatchers.IO) {
            lookup("USB serial") { usb.find() } + lookup("USB label printer") { labelPrinters() }
        }
        val paired = bluetoothResult.getOrElse { error ->
            if (usbPrinters.isEmpty()) throw error // nothing to show; let the UI report it
            println("[DesktopScanner] Bluetooth lookup failed: ${error.message}")
            emptyList()
        }
        return paired + usbPrinters
    }

    private fun lookup(what: String, find: () -> List<ScannedDevice>): List<ScannedDevice> =
        runCatching(find).getOrElse {
            println("[DesktopScanner] $what lookup failed: ${it.message}")
            emptyList()
        }
}
