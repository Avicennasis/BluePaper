package com.avicennasis.bluepaper.integration

import com.avicennasis.bluepaper.ble.BleTransport
import com.avicennasis.bluepaper.ble.DeviceTransport
import com.avicennasis.bluepaper.ble.ScannedDevice
import com.avicennasis.bluepaper.ble.bluez.BleakBleTransport
import com.avicennasis.bluepaper.ble.usblp.UsbLpTransport
import com.avicennasis.bluepaper.config.LabelSize
import com.avicennasis.bluepaper.config.TsplSettings
import com.avicennasis.bluepaper.image.MonochromeEncoder
import com.avicennasis.bluepaper.protocol.tspl.TsplJob
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

/**
 * Prints a calibration label on a real Y813BT. Skipped unless BLUEPAPER_LIVE_PRINT is "usb" or
 * "ble" (address from BLUEPAPER_LIVE_ADDRESS). Run, for USB, from a shell that has the lp group:
 *   sg lp -c "BLUEPAPER_LIVE_PRINT=usb ./gradlew :shared:desktopTest --tests '*LivePrintTest*' --rerun --no-daemon"
 *
 * Reading the label: a 4-dot frame marks the 100 mm x 150 mm box; a bar at dots 808-811 marks the
 * 4 in edge (does the head reach it, is there paper under it?); a solid square sits at the
 * top-left (mirroring); a triangle points at the top (orientation). Black on white means the
 * bitmap polarity is right; a negative means drop the inversion in TsplJob.
 */
class LivePrintTest {

    private val width = 812 // 4 in at 203 dpi
    private val height = 1198 // 150 mm

    private fun pattern(): List<ByteArray> {
        val black = 0xFF000000.toInt()
        val pixels = IntArray(width * height) { -1 }
        fun dot(x: Int, y: Int) { pixels[y * width + x] = black }
        for (y in 0 until height) for (x in 0..798) {
            if (x < 4 || x > 794 || y < 4 || y >= height - 4) dot(x, y) // 100x150 mm frame
        }
        for (y in 0 until 400) for (x in 808..811) dot(x, y) // 4 in edge
        for (y in 8..127) for (x in 8..127) dot(x, y) // top-left square
        for (y in 150..350) { // triangle pointing up
            val half = (y - 150) / 2
            for (x in 399 - half..399 + half) dot(x, y)
        }
        return MonochromeEncoder.encode(pixels, width, height)
    }

    @Test
    fun `print calibration label`() = runBlocking {
        val mode = System.getenv("BLUEPAPER_LIVE_PRINT") ?: return@runBlocking
        val (transport: BleTransport, device) = when (mode) {
            "usb" -> UsbLpTransport() to ScannedDevice(
                "Y813BT (USB)", System.getenv("BLUEPAPER_LIVE_ADDRESS") ?: "/dev/usb/lp2", 0, emptyList(),
                transport = DeviceTransport.USB_PRINTER,
            )
            "ble" -> BleakBleTransport() to ScannedDevice(
                "Y813BT-3456_LE", System.getenv("BLUEPAPER_LIVE_ADDRESS") ?: "E8:D4:1E:12:34:56", 0, emptyList(),
            )
            else -> error("BLUEPAPER_LIVE_PRINT must be usb or ble, was $mode")
        }
        // 4 in wide so the 4 in bar fits; 150 mm tall so it never runs past a 100x150 mm label.
        val job = TsplJob.build(pattern(), LabelSize(101.6, 150.0, 203), density = 10, quantity = 1, TsplSettings())
        transport.connect(device)
        try {
            transport.writeStream(job)
            println("LIVE PRINT SENT via $mode: ${job.size} bytes")
        } finally {
            transport.disconnect()
        }
    }
}
