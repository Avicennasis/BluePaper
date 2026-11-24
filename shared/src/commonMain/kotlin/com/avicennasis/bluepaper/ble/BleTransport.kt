package com.avicennasis.bluepaper.ble

import com.avicennasis.bluepaper.printer.PrinterException
import com.avicennasis.bluepaper.protocol.NiimbotPacket
import kotlinx.coroutines.flow.StateFlow

interface BleTransport {
    val connectionState: StateFlow<ConnectionState>
    suspend fun connect(device: ScannedDevice)
    suspend fun disconnect()
    suspend fun sendCommand(packet: NiimbotPacket, timeoutMs: Long = 10_000L): NiimbotPacket
    suspend fun writeRaw(packet: NiimbotPacket)

    /**
     * Sends a whole print job as raw bytes (a TSPL job), returning once every byte is out.
     * Only connections to printers that take raw jobs implement it.
     */
    suspend fun writeStream(data: ByteArray): Unit =
        throw PrinterException("This connection can't send raw print data.")
}
