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
            val model = labelPrinterModel(entry.name) ?: return@mapNotNull null
            ScannedDevice(
                name = "$model (USB)",
                address = devDir.resolve(entry.name).toString(),
                rssi = 0,
                serviceUuids = emptyList(),
                transport = DeviceTransport.USB_PRINTER,
            )
        }
    }

    /**
     * True if [device] (e.g. /dev/usb/lp2) is still a known TSPL label printer. Checked again just
     * before connecting: after a replug the same lpN can belong to a different printer.
     */
    fun isLabelPrinter(device: Path): Boolean = labelPrinterModel(device.name) != null

    /** The TSPL model the printer behind usbmisc entry [lpName] reports, or null. */
    private fun labelPrinterModel(lpName: String): String? {
        val id = try {
            usbmiscDir.resolve(lpName).resolve("device").resolve("ieee1284_id").readText()
        } catch (e: Exception) {
            println("[UsbLabelPrinterFinder] $lpName: no device id (${e.message})")
            return null
        }
        val fields = parseIeee1284(id)
        val model = fields["MODEL"] ?: fields["MDL"] ?: return null
        val config = DeviceRegistry.modelForName(model)?.let(DeviceRegistry::get)
        return model.takeIf { config?.protocol == PrinterProtocol.TSPL }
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
