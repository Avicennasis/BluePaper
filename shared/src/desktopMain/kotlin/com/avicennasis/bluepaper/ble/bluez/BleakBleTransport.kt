package com.avicennasis.bluepaper.ble.bluez

import com.avicennasis.bluepaper.ble.BleTransport
import com.avicennasis.bluepaper.ble.ConnectionState
import com.avicennasis.bluepaper.ble.ScannedDevice
import com.avicennasis.bluepaper.config.DeviceRegistry
import com.avicennasis.bluepaper.config.PrinterProtocol
import com.avicennasis.bluepaper.printer.PrinterException
import com.avicennasis.bluepaper.printer.PrinterNotConnectedException
import com.avicennasis.bluepaper.printer.PrinterTimeoutException
import com.avicennasis.bluepaper.protocol.NiimbotPacket
import com.avicennasis.bluepaper.protocol.PrinterErrors
import com.avicennasis.bluepaper.protocol.ResponseCodes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The bridge profile for a printer: "tspl" for TSPL models, else "niimbot". */
internal fun bridgeProfile(deviceName: String): String {
    val protocol = DeviceRegistry.modelForName(deviceName)?.let(DeviceRegistry::get)?.protocol
    return if (protocol == PrinterProtocol.TSPL) "tspl" else "niimbot"
}

/** A command as logged: a write_stream carries a whole print job, so log its size instead. */
internal fun describeForLog(cmd: JsonObject): String {
    if (cmd["cmd"]?.jsonPrimitive?.content != "write_stream") return cmd.toString()
    val bytes = (cmd["data"]?.jsonPrimitive?.content?.length ?: 0) / 2
    return """{"cmd":"write_stream","bytes":$bytes}"""
}

private val HEX_DIGITS = "0123456789abcdef".toCharArray()

/** Lower-case hex; a lookup table because `"%02x".format` per byte is slow on a 120 KB job. */
internal fun ByteArray.toHex(): String {
    val out = CharArray(size * 2)
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        out[i * 2] = HEX_DIGITS[v ushr 4]
        out[i * 2 + 1] = HEX_DIGITS[v and 0x0F]
    }
    return String(out)
}

/**
 * BLE transport using Python Bleak via persistent subprocess.
 * More reliable than dbus-java for GATT operations.
 */
class BleakBleTransport internal constructor(private val bridgeCommand: () -> List<String>) : BleTransport {

    constructor() : this({ listOf("python3", findBridgeScript()) })

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<ConnectionState> = _connectionState

    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private val commandMutex = Mutex()

    private suspend fun ensureProcess(): Pair<BufferedWriter, BufferedReader> = withContext(Dispatchers.IO) {
        if (process == null || !process!!.isAlive) {
            val command = bridgeCommand()
            println("[BleakBleTransport] Starting bridge: ${command.joinToString(" ")}")

            process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()

            writer = process!!.outputStream.bufferedWriter()
            reader = process!!.inputStream.bufferedReader()

            // Wait for ready signal
            val ready = reader!!.readLine()
            println("[BleakBleTransport] Bridge: $ready")

            val readyJson = Json.parseToJsonElement(ready).jsonObject
            if (!readyJson.containsKey("ready")) {
                throw PrinterException("Bridge failed to start: $ready")
            }
        }
        Pair(writer!!, reader!!)
    }

    private suspend fun sendCommand(cmd: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val (w, r) = ensureProcess()

        val cmdStr = cmd.toString()
        println("[BleakBleTransport] Sending: ${describeForLog(cmd)}")
        w.write(cmdStr)
        w.newLine()
        w.flush()

        val response = try { r.readLine() } catch (_: IOException) { null }
        if (response == null) {
            // disconnect() stops the bridge under a running command.
            val closing = _connectionState.value.let { it == ConnectionState.DISCONNECTING || it == ConnectionState.DISCONNECTED }
            throw if (closing) PrinterNotConnectedException() else PrinterException("Bridge closed unexpectedly")
        }
        println("[BleakBleTransport] Received: $response")

        try {
            Json.parseToJsonElement(response).jsonObject
        } catch (e: Exception) {
            throw PrinterException("Invalid JSON from bridge: $response")
        }
    }

    override suspend fun connect(device: ScannedDevice) {
        println("[BleakBleTransport] connect() called for ${device.name} (${device.address})")
        _connectionState.value = ConnectionState.CONNECTING

        try {
            val cmd = buildJsonObject {
                put("cmd", "connect")
                put("address", device.address)
                put("profile", bridgeProfile(device.name))
            }

            val result = commandMutex.withLock { sendCommand(cmd) }

            if (result.containsKey("error")) {
                throw PrinterException(result["error"]!!.jsonPrimitive.content)
            }

            _connectionState.value = ConnectionState.CONNECTED
            println("[BleakBleTransport] Connection established successfully")

        } catch (e: PrinterException) {
            _connectionState.value = ConnectionState.DISCONNECTED
            throw e
        } catch (e: Exception) {
            _connectionState.value = ConnectionState.DISCONNECTED
            throw PrinterException("Failed to connect: ${e.message}", e)
        }
    }

    override suspend fun disconnect() {
        println("[BleakBleTransport] disconnect() called")
        _connectionState.value = ConnectionState.DISCONNECTING

        if (commandMutex.tryLock()) {
            try {
                sendCommand(buildJsonObject { put("cmd", "disconnect") })
            } catch (_: Exception) {
            } finally {
                commandMutex.unlock()
            }

            try {
                val cmd = buildJsonObject { put("cmd", "quit") }
                writer?.write(cmd.toString())
                writer?.newLine()
                writer?.flush()
            } catch (_: Exception) { }
        } else {
            // A command is running, and a print job can hold the bridge for minutes. Don't wait for
            // it: on SIGTERM the bridge drops it, closes the Bluetooth link and exits. Killing the
            // bridge outright would leave BlueZ connected to the printer. The process handle is used
            // because Process.destroy() also closes the pipes.
            process?.let { bridge ->
                withContext(Dispatchers.IO) {
                    bridge.toHandle().destroy()
                    bridge.waitFor(BRIDGE_STOP_SECONDS, TimeUnit.SECONDS)
                }
            }
        }

        process?.destroyForcibly()
        process = null
        writer = null
        reader = null

        _connectionState.value = ConnectionState.DISCONNECTED
        println("[BleakBleTransport] Disconnected")
    }

    override suspend fun sendCommand(packet: NiimbotPacket, timeoutMs: Long): NiimbotPacket {
        val data = packet.toBytes()
        val hexData = data.toHex()
        println("[BleakBleTransport] sendCommand: type=0x${packet.type.toString(16)}, data=$hexData")

        val expected = ResponseCodes.expectedReplies(packet)
        val cmd = buildJsonObject {
            put("cmd", "write")
            put("data", hexData)
            // Only these reply types answer this request; the bridge skips anything else.
            if (expected != null) put("expect", JsonArray(expected.map { JsonPrimitive(it) }))
        }

        val result = commandMutex.withLock { sendCommand(cmd) }

        if (result.containsKey("error")) {
            val error = result["error"]!!.jsonPrimitive.content
            if (error == "timeout") {
                throw PrinterTimeoutException("No response within ${timeoutMs}ms")
            }
            if (error == "not connected") {
                throw PrinterNotConnectedException()
            }
            throw PrinterException(error)
        }

        val responseHex = result["response"]?.jsonPrimitive?.content
            ?: throw PrinterException("No response data")

        val responseBytes = responseHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        println("[BleakBleTransport] Response: $responseHex")

        val reply = NiimbotPacket.fromBytes(responseBytes)
        if (reply.type == ResponseCodes.PRINT_ERROR) {
            val code = reply.data.firstOrNull()?.let { it.toInt() and 0xFF } ?: -1
            throw PrinterException(PrinterErrors.describe(code))
        }
        return reply
    }

    override suspend fun writeRaw(packet: NiimbotPacket) {
        val data = packet.toBytes()
        val hexData = data.toHex()

        val cmd = buildJsonObject {
            put("cmd", "write")
            put("data", hexData)
            put("wait", false)  // Don't wait for response on raw writes
        }

        commandMutex.withLock { sendCommand(cmd) }
    }

    override suspend fun writeStream(data: ByteArray) {
        val cmd = buildJsonObject {
            put("cmd", "write_stream")
            put("data", data.toHex())
        }
        val result = commandMutex.withLock { sendCommand(cmd) }
        val error = result["error"]?.jsonPrimitive?.content ?: return
        if (error == "not connected") throw PrinterNotConnectedException()
        throw PrinterException(error)
    }

    private companion object {
        /** The bridge allows itself 2 s to close the link. */
        const val BRIDGE_STOP_SECONDS = 3L

        private fun findBridgeScript(): String {
            // Try to find the script in various locations
            val locations = listOf(
                "ble_bridge.py",
                "shared/src/desktopMain/resources/ble_bridge.py",
                System.getProperty("user.home") + "/.local/share/bluepaper/ble_bridge.py",
            )
            for (loc in locations) {
                if (File(loc).exists()) return loc
            }
            // Fall back to classpath resource
            val resource = BleakBleTransport::class.java.getResource("/ble_bridge.py")
            if (resource != null) {
                // Extract to temp file
                val tempFile = File.createTempFile("ble_bridge", ".py")
                tempFile.deleteOnExit()
                resource.openStream().use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                return tempFile.absolutePath
            }
            throw PrinterException("ble_bridge.py not found")
        }
    }
}
