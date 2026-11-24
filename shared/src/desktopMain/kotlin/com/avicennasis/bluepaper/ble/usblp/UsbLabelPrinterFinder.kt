package com.avicennasis.bluepaper.ble.usblp

import com.avicennasis.bluepaper.ble.DeviceTransport
import com.avicennasis.bluepaper.ble.ScannedDevice
import com.avicennasis.bluepaper.config.DeviceRegistry
import com.avicennasis.bluepaper.config.PrinterProtocol
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText

/**
 * Finds label printers on the kernel's USB printer driver from the IEEE-1284 device id each
 * `/sys/class/usbmisc/lpN` publishes (world-readable), e.g. a Y813BT's
 * `MFG:YXWL ;CMD: ;MODEL:Y813BT;DES:LabelPrinter;`. Only reads sysfs: it never opens a device,
 * so nothing is written to a printer it doesn't know. Lists only models that speak TSPL, the
 * only language BluePaper can send over this path.
 */
class UsbLabelPrinterFinder(
    private val usbmiscDir: Path = Path.of("/sys/class/usbmisc"),
    private val devDir: Path = Path.of("/dev/usb"),
) {
    fun find(): List<ScannedDevice> {
        if (!usbmiscDir.isDirectory()) return emptyList()
        return usbmiscDir.listDirectoryEntries("lp*").sortedBy { it.name }.mapNotNull { entry ->
            val idFile = entry.resolve("device").resolve("ieee1284_id")
            val id = try {
                idFile.readText()
            } catch (e: Exception) {
                println("[UsbLabelPrinterFinder] ${entry.name}: no device id (${e.message})")
                return@mapNotNull null
            }
            val fields = parseIeee1284(id)
            val model = fields["MODEL"] ?: fields["MDL"] ?: return@mapNotNull null
            val config = DeviceRegistry.modelForName(model)?.let(DeviceRegistry::get)
            if (config?.protocol != PrinterProtocol.TSPL) return@mapNotNull null
            ScannedDevice(
                name = "$model (USB)",
                address = devDir.resolve(entry.name).toString(),
                rssi = 0,
                serviceUuids = emptyList(),
                transport = DeviceTransport.USB_PRINTER,
            )
        }
    }

    companion object {
        /** `KEY:value;KEY:value;` with keys upper-cased and both sides trimmed. */
        fun parseIeee1284(id: String): Map<String, String> =
            id.split(';').mapNotNull { field ->
                val colon = field.indexOf(':')
                if (colon < 0) return@mapNotNull null
                val key = field.substring(0, colon).trim().uppercase()
                if (key.isEmpty()) null else key to field.substring(colon + 1).trim()
            }.toMap()
    }
}
