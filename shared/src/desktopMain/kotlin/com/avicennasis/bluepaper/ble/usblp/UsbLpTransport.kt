package com.avicennasis.bluepaper.ble.usblp

import com.avicennasis.bluepaper.ble.BleTransport
import com.avicennasis.bluepaper.ble.ConnectionState
import com.avicennasis.bluepaper.ble.ScannedDevice
import com.avicennasis.bluepaper.printer.PrinterException
import com.avicennasis.bluepaper.printer.PrinterNotConnectedException
import com.avicennasis.bluepaper.printer.PrinterTimeoutException
import com.avicennasis.bluepaper.protocol.NiimbotPacket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.ClosedByInterruptException
import java.nio.channels.FileChannel
import java.nio.channels.WritableByteChannel
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Sends print jobs straight to a printer on the kernel's USB printer driver (`/dev/usb/lpN`).
 *
 * The device node is `root:lp 0660`, so the user must be in the `lp` group. The printer never
 * answers, so this transport only writes. Writes go through a [FileChannel], which is
 * interruptible: a printer that stops taking data (off, lid open, out of labels) can block a
 * write, and the timeout has to be able to unblock it.
 */
class UsbLpTransport(
    private val openChannel: (Path) -> WritableByteChannel = { FileChannel.open(it, StandardOpenOption.WRITE) },
    private val writeTimeoutMs: Long = 60_000,
    /** Identity check right before opening; see [UsbLabelPrinterFinder.isLabelPrinter]. */
    private val isLabelPrinter: (Path) -> Boolean = UsbLabelPrinterFinder()::isLabelPrinter,
) : BleTransport {

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<ConnectionState> = _connectionState

    private var channel: WritableByteChannel? = null

    override suspend fun connect(device: ScannedDevice) {
        disconnect()
        _connectionState.value = ConnectionState.CONNECTING
        val path = Path.of(device.address)
        // Never write to a device that isn't (or is no longer) a recognised label printer.
        if (!withContext(Dispatchers.IO) { isLabelPrinter(path) }) {
            _connectionState.value = ConnectionState.DISCONNECTED
            throw PrinterNotConnectedException(
                "No label printer at $path any more. Is it plugged in and switched on? Then look for printers again.",
            )
        }
        try {
            // WRITE without CREATE: a missing device node must never turn into a regular file.
            channel = withContext(Dispatchers.IO) { openChannel(path) }
            _connectionState.value = ConnectionState.CONNECTED
        } catch (e: AccessDeniedException) {
            _connectionState.value = ConnectionState.DISCONNECTED
            throw PrinterException(
                "Can't open $path. Add yourself to the lp group (`sudo usermod -aG lp \$USER`) and log in again.",
                e,
            )
        } catch (e: NoSuchFileException) {
            _connectionState.value = ConnectionState.DISCONNECTED
            throw PrinterNotConnectedException("$path is gone. Is the printer plugged in and switched on?")
        } catch (e: IOException) {
            _connectionState.value = ConnectionState.DISCONNECTED
            throw PrinterException("Can't open $path: ${e.message}", e)
        }
    }

    override suspend fun disconnect() {
        closeChannel()
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    override suspend fun writeStream(data: ByteArray) {
        val out = channel ?: throw PrinterNotConnectedException()
        try {
            withTimeout(writeTimeoutMs) {
                runInterruptible(Dispatchers.IO) {
                    try {
                        var offset = 0
                        while (offset < data.size) {
                            val buffer = ByteBuffer.wrap(data, offset, minOf(CHUNK_BYTES, data.size - offset))
                            while (buffer.hasRemaining()) out.write(buffer)
                            offset = buffer.position()
                        }
                    } catch (e: ClosedByInterruptException) {
                        // The timeout interrupted a blocked write. This is an IOException, so
                        // without this it would be reported as a disconnect.
                        throw InterruptedException("write interrupted")
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            disconnect()
            throw PrinterTimeoutException(
                "The printer didn't take the job within ${writeTimeoutMs / 1000} s. " +
                    "Check it's on, has labels, and the lid is shut.",
            )
        } catch (e: IOException) {
            disconnect()
            throw PrinterNotConnectedException("The printer was disconnected.")
        }
    }

    override suspend fun sendCommand(packet: NiimbotPacket, timeoutMs: Long): NiimbotPacket =
        throw PrinterException("This printer doesn't use Niimbot commands.")

    override suspend fun writeRaw(packet: NiimbotPacket) =
        throw PrinterException("This printer doesn't use Niimbot commands.")

    private fun closeChannel() {
        runCatching { channel?.close() }
        channel = null
    }

    private companion object {
        const val CHUNK_BYTES = 16 * 1024
    }
}
