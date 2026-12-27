package com.avicennasis.bluepaper.integration

import com.avicennasis.bluepaper.ble.BleTransport
import com.avicennasis.bluepaper.ble.DeviceTransport
import com.avicennasis.bluepaper.ble.ScannedDevice
import com.avicennasis.bluepaper.ble.bluez.BleakBleTransport
import com.avicennasis.bluepaper.ble.usblp.UsbLpTransport
import com.avicennasis.bluepaper.config.DeviceRegistry
import com.avicennasis.bluepaper.image.MonochromeEncoder
import com.avicennasis.bluepaper.protocol.tspl.TsplJob
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

/**
 * Prints a calibration label on a real Y813BT with the app's own size and offsets. Skipped unless
 * BLUEPAPER_LIVE_PRINT is "usb" or "ble" (address from BLUEPAPER_LIVE_ADDRESS). For USB, run from
 * a shell that has the lp group:
 *   sg lp -c "BLUEPAPER_LIVE_PRINT=usb ./gradlew :shared:desktopTest --tests '*LivePrintTest*' --rerun --no-daemon"
 *
 * Reading the label: a 4-dot frame runs around the edge of the canvas, so all four sides should
 * print, just inside the label's edges. A solid square sits top-left (mirroring) and a triangle
 * points at the top (orientation). Black on white means the bitmap polarity is right.
 */
class LivePrintTest {

    private val config = DeviceRegistry.get("y813bt")!!
    private val size = config.labelSizes.first()

    private fun pattern(): List<ByteArray> {
        val width = size.widthPx
        val height = size.heightPx
        val black = 0xFF000000.toInt()
        val pixels = IntArray(width * height) { -1 }
        fun dot(x: Int, y: Int) { pixels[y * width + x] = black }
        for (y in 0 until height) for (x in 0 until width) {
            if (x < 4 || x >= width - 4 || y < 4 || y >= height - 4) dot(x, y) // frame
        }
        for (y in 12..131) for (x in 12..131) dot(x, y) // top-left square
        val mid = width / 2
        for (y in 150..350) { // triangle pointing up
            val half = (y - 150) / 2
            for (x in mid - half..mid + half) dot(x, y)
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
                "Y813BT-3456_LE",
                System.getenv("BLUEPAPER_LIVE_ADDRESS") ?: error("Set BLUEPAPER_LIVE_ADDRESS to the printer's LE address"),
                0, emptyList(),
            )
            else -> error("BLUEPAPER_LIVE_PRINT must be usb or ble, was $mode")
        }
        val job = TsplJob.build(pattern(), size, config.defaultDensity, quantity = 1, config.tspl)
        transport.connect(device)
        try {
            val started = System.currentTimeMillis()
            transport.writeStream(job)
            println("LIVE PRINT SENT via $mode: ${job.size} bytes in ${System.currentTimeMillis() - started} ms")
        } finally {
            transport.disconnect()
        }
    }
}
