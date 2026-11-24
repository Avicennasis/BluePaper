package com.avicennasis.bluepaper.ble

import com.avicennasis.bluepaper.ble.serial.FakeSerialLink
import com.avicennasis.bluepaper.ble.serial.SerialPortInfo
import com.avicennasis.bluepaper.ble.serial.UsbPrinterFinder
import com.avicennasis.bluepaper.config.PrinterProtocol
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DesktopScannerTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val brokenBluetooth = object : BleScanner {
        override fun scan(namePrefix: String): Flow<ScannedDevice> = emptyFlow()
        override suspend fun pairedDevices(): List<ScannedDevice> = throw IllegalStateException("no adapter")
    }
    private val pairedD110 = ScannedDevice("D110_M-HC23072563", "AA:BB", 0, emptyList(), paired = true)
    private val workingBluetooth = object : BleScanner {
        override fun scan(namePrefix: String): Flow<ScannedDevice> = emptyFlow()
        override suspend fun pairedDevices(): List<ScannedDevice> = listOf(pairedD110)
    }
    private val y813btUsb =
        ScannedDevice("Y813BT (USB)", "/dev/usb/lp2", 0, emptyList(), transport = DeviceTransport.USB_PRINTER)

    private fun usb(vararg ports: SerialPortInfo) = UsbPrinterFinder(
        listPorts = { ports.toList() },
        openLink = { FakeSerialLink { listOf(hex("55554802091053aaaa")) } },
    )
    private val noLabelPrinters: () -> List<ScannedDevice> = { emptyList() }

    @Test
    fun `usb printers are listed even when bluetooth fails`() = runBlocking {
        val found = DesktopScanner(brokenBluetooth, usb(SerialPortInfo("/dev/ttyACM0", 0x3513, 0x0001)), noLabelPrinters)
            .pairedDevices()
        assertEquals(listOf("D110_M (USB)"), found.map { it.name })
    }

    @Test
    fun `bluetooth failure surfaces when nothing else was found`() = runBlocking {
        assertFailsWith<IllegalStateException> {
            runBlocking { DesktopScanner(brokenBluetooth, usb(), noLabelPrinters).pairedDevices() }
        }
        Unit
    }

    @Test
    fun `label printers are listed with paired bluetooth printers`() = runBlocking {
        val found = DesktopScanner(workingBluetooth, usb(), { listOf(y813btUsb) }).pairedDevices()
        assertEquals(listOf(pairedD110, y813btUsb), found)
    }

    @Test
    fun `a failing label-printer lookup doesn't hide bluetooth`() = runBlocking {
        val found = DesktopScanner(workingBluetooth, usb(), { throw IllegalStateException("sysfs") }).pairedDevices()
        assertEquals(listOf(pairedD110), found)
    }

    @Test
    fun `bluetooth error is hidden when a label printer was found`() = runBlocking {
        val found = DesktopScanner(brokenBluetooth, usb(), { listOf(y813btUsb) }).pairedDevices()
        assertEquals(listOf(y813btUsb), found)
    }

    @Test
    fun `desktop lists niimbot and tspl printers`() {
        assertEquals(
            setOf(PrinterProtocol.NIIMBOT, PrinterProtocol.TSPL),
            DesktopScanner(workingBluetooth, usb(), noLabelPrinters).supportedProtocols,
        )
    }
}
