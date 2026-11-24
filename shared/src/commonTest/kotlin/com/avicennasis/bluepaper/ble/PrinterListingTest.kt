package com.avicennasis.bluepaper.ble

import com.avicennasis.bluepaper.config.PrinterProtocol.NIIMBOT
import com.avicennasis.bluepaper.config.PrinterProtocol.TSPL
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrinterListingTest {

    private val both = setOf(NIIMBOT, TSPL)
    private val niimbot = setOf(NIIMBOT)
    private fun bt(name: String, vararg uuids: String) = ScannedDevice(name, "AA:BB", -50, uuids.toList())

    @Test
    fun `niimbot printers are listed and other devices are not`() {
        assertTrue(PrinterListing.isListable(bt("D110_M-HC23072563"), niimbot))
        assertFalse(PrinterListing.isListable(bt("JBL Flip 5"), both))
    }

    @Test
    fun `y813bt LE device needs a platform that prints TSPL`() {
        assertFalse(PrinterListing.isListable(bt("Y813BT-3456_LE"), niimbot)) // Android, iOS
        assertTrue(PrinterListing.isListable(bt("Y813BT-3456_LE"), both))
    }

    @Test
    fun `y813bt classic twin is not listed`() {
        // BlueZ discovery also reports the classic-Bluetooth side, which has no GATT to print over.
        assertFalse(PrinterListing.isListable(bt("Y813BT-3456"), both))
    }

    @Test
    fun `y813bt advertising its print services is listed`() {
        assertTrue(PrinterListing.isListable(bt("Y813BT-ABCD", "000018f0-0000-1000-8000-00805f9b34fb"), both))
        assertTrue(PrinterListing.isListable(bt("Y813BT-ABCD", "0000FF00-0000-1000-8000-00805F9B34FB"), both))
    }

    @Test
    fun `y813bt on usb is listed`() {
        val usb = ScannedDevice("Y813BT (USB)", "/dev/usb/lp2", 0, emptyList(), transport = DeviceTransport.USB_PRINTER)
        assertTrue(PrinterListing.isListable(usb, both))
    }
}
