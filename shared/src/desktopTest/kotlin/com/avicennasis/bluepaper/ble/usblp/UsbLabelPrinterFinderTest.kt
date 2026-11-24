package com.avicennasis.bluepaper.ble.usblp

import com.avicennasis.bluepaper.ble.DeviceTransport
import com.avicennasis.bluepaper.ble.ScannedDevice
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class UsbLabelPrinterFinderTest {

    private val root: Path = Files.createTempDirectory("usbmisc-test")
    private val usbmisc: Path = root.resolve("sys/class/usbmisc")
    private val dev: Path = root.resolve("dev/usb")

    private fun lp(name: String, id: String?) {
        val device = usbmisc.resolve(name).resolve("device").createDirectories()
        if (id != null) device.resolve("ieee1284_id").writeText(id)
    }

    private val y813btId = "MFG:YXWL ;CMD: ;MODEL:Y813BT;DES:LabelPrinter;"

    @Test
    fun `parses the Y813BT id`() {
        assertEquals(
            mapOf("MFG" to "YXWL", "CMD" to "", "MODEL" to "Y813BT", "DES" to "LabelPrinter"),
            UsbLabelPrinterFinder.parseIeee1284(y813btId),
        )
    }

    @Test
    fun `finds only known TSPL printers`() {
        lp("lp0", "MFG:HP;MDL:LaserJet 1020;")
        lp("lp1", null)
        lp("lp2", y813btId)
        lp("lp3", "MFG:NIIMBOT;MODEL:D110_M;")
        assertEquals(
            listOf(
                ScannedDevice(
                    "Y813BT (USB)", dev.resolve("lp2").toString(), 0, emptyList(),
                    transport = DeviceTransport.USB_PRINTER,
                ),
            ),
            UsbLabelPrinterFinder(usbmisc, dev).find(),
        )
    }

    @Test
    fun `no usbmisc directory`() {
        assertEquals(emptyList(), UsbLabelPrinterFinder(root.resolve("nope"), dev).find())
    }

    @Test
    fun `identity check at connect time`() {
        lp("lp0", "MFG:HP;MDL:LaserJet 1020;")
        lp("lp2", y813btId)
        val finder = UsbLabelPrinterFinder(usbmisc, dev)
        assertEquals(true, finder.isLabelPrinter(dev.resolve("lp2")))
        assertEquals(false, finder.isLabelPrinter(dev.resolve("lp0")))
        assertEquals(false, finder.isLabelPrinter(dev.resolve("lp7")))
    }

    @Test
    fun `MDL key is accepted`() {
        lp("lp0", "MFG:YXWL;MDL:Y813BT;")
        assertEquals(listOf("Y813BT (USB)"), UsbLabelPrinterFinder(usbmisc, dev).find().map { it.name })
    }
}
