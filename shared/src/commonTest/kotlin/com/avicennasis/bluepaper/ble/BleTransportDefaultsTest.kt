package com.avicennasis.bluepaper.ble

import com.avicennasis.bluepaper.printer.PrinterException
import com.avicennasis.bluepaper.protocol.NiimbotPacket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BleTransportDefaultsTest {

    private val niimbotOnly = object : BleTransport {
        override val connectionState = MutableStateFlow(ConnectionState.CONNECTED)
        override suspend fun connect(device: ScannedDevice) {}
        override suspend fun disconnect() {}
        override suspend fun sendCommand(packet: NiimbotPacket, timeoutMs: Long) = packet
        override suspend fun writeRaw(packet: NiimbotPacket) {}
    }

    @Test
    fun `transports without a raw path refuse writeStream`() = runTest {
        val e = assertFailsWith<PrinterException> { niimbotOnly.writeStream(byteArrayOf(1)) }
        assertTrue("can't send raw print data" in e.message!!, e.message)
    }
}
