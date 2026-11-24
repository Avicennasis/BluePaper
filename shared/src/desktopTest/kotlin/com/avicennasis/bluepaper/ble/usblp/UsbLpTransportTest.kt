package com.avicennasis.bluepaper.ble.usblp

import com.avicennasis.bluepaper.ble.ConnectionState
import com.avicennasis.bluepaper.ble.DeviceTransport
import com.avicennasis.bluepaper.ble.ScannedDevice
import com.avicennasis.bluepaper.printer.PrinterException
import com.avicennasis.bluepaper.printer.PrinterNotConnectedException
import com.avicennasis.bluepaper.printer.PrinterTimeoutException
import com.avicennasis.bluepaper.protocol.CommandBuilder
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.WritableByteChannel
import java.nio.file.Files
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class UsbLpTransportTest {

    private val dir = Files.createTempDirectory("usblp-test").toFile()

    @AfterTest
    fun cleanup() {
        dir.walkBottomUp().forEach { it.setWritable(true); it.delete() }
    }

    private fun device(path: String) =
        ScannedDevice("Y813BT (USB)", path, 0, emptyList(), transport = DeviceTransport.USB_PRINTER)

    /** A channel whose writes do whatever [onWrite] says. */
    private class FakeChannel(private val onWrite: (ByteBuffer) -> Int) : WritableByteChannel {
        var open = true
        override fun write(src: ByteBuffer) = onWrite(src)
        override fun isOpen() = open
        override fun close() { open = false }
    }

    @Test
    fun `writes the job to the device file`() = runBlocking {
        val file = File(dir, "lp2").apply { createNewFile() }
        val job = Random(1).nextBytes(200_000)
        val transport = UsbLpTransport(isLabelPrinter = { true })
        transport.connect(device(file.path))
        transport.writeStream(job)
        assertContentEquals(job, file.readBytes())
        assertEquals(ConnectionState.CONNECTED, transport.connectionState.value)
    }

    @Test
    fun `unwritable device explains the lp group`() = runBlocking {
        val file = File(dir, "lp2").apply { createNewFile(); setWritable(false) }
        val e = assertFailsWith<PrinterException> { UsbLpTransport(isLabelPrinter = { true }).connect(device(file.path)) }
        assertEquals(
            "Can't open ${file.path}. Add yourself to the lp group (`sudo usermod -aG lp \$USER`) and log in again.",
            e.message,
        )
    }

    @Test
    fun `missing device`() = runBlocking {
        val path = File(dir, "lp9").path
        assertFailsWith<PrinterNotConnectedException> { UsbLpTransport(isLabelPrinter = { true }).connect(device(path)) }
        // Opening must never create a regular file where the device node should be.
        assertTrue(!File(path).exists())
    }

    @Test
    fun `write that never finishes times out`() = runBlocking {
        val stuck = FakeChannel { Thread.sleep(10_000); 0 }
        val transport = UsbLpTransport(openChannel = { stuck }, writeTimeoutMs = 200, isLabelPrinter = { true })
        transport.connect(device("/dev/usb/lp2"))
        val started = System.currentTimeMillis()
        assertFailsWith<PrinterTimeoutException> { transport.writeStream(ByteArray(1000)) }
        assertTrue(System.currentTimeMillis() - started < 2_000, "timeout took too long")
        assertEquals(ConnectionState.DISCONNECTED, transport.connectionState.value)
        assertTrue(!stuck.open)
    }

    @Test
    fun `write error disconnects`() = runBlocking {
        val broken = FakeChannel { throw IOException("No such device") }
        val transport = UsbLpTransport(openChannel = { broken }, isLabelPrinter = { true })
        transport.connect(device("/dev/usb/lp2"))
        val e = assertFailsWith<PrinterNotConnectedException> { transport.writeStream(ByteArray(10)) }
        assertEquals("The printer was disconnected.", e.message)
        assertEquals(ConnectionState.DISCONNECTED, transport.connectionState.value)
    }

    @Test
    fun `a real blocked device write reports the timeout`() = runBlocking {
        // A FIFO whose reader never reads blocks the write like a printer that stopped taking data.
        // The real FileChannel throws ClosedByInterruptException (an IOException) when interrupted;
        // that must still read as a timeout, not a disconnect.
        val fifo = File(dir, "lp-fifo")
        check(ProcessBuilder("mkfifo", fifo.path).start().waitFor() == 0)
        var reader: java.io.FileInputStream? = null
        val opener = thread { reader = java.io.FileInputStream(fifo) } // never reads
        val transport = UsbLpTransport(writeTimeoutMs = 500, isLabelPrinter = { true })
        transport.connect(device(fifo.path))
        opener.join()
        try {
            val e = assertFailsWith<PrinterTimeoutException> { transport.writeStream(ByteArray(1_000_000)) }
            assertTrue("didn't take the job" in e.message!!, e.message)
            assertEquals(ConnectionState.DISCONNECTED, transport.connectionState.value)
        } finally {
            reader?.close()
        }
    }

    @Test
    fun `a path that is no longer a label printer is never opened`() = runBlocking {
        // /dev/usb/lpN can belong to a different printer after a replug.
        val opened = mutableListOf<Path>()
        val transport = UsbLpTransport(
            openChannel = { opened.add(it); FakeChannel { 0 } },
            isLabelPrinter = { false },
        )
        assertFailsWith<PrinterNotConnectedException> { transport.connect(device("/dev/usb/lp2")) }
        assertEquals(emptyList(), opened)
        assertEquals(ConnectionState.DISCONNECTED, transport.connectionState.value)
    }

    @Test
    fun `niimbot commands are refused`() = runBlocking {
        val transport = UsbLpTransport(
            openChannel = { FakeChannel { it.remaining().also { _ -> it.position(it.limit()) } } },
            isLabelPrinter = { true },
        )
        transport.connect(device("/dev/usb/lp2"))
        assertFailsWith<PrinterException> { transport.sendCommand(CommandBuilder.heartbeat()) }
        Unit
    }
}
