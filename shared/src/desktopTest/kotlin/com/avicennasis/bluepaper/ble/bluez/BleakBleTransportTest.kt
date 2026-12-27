package com.avicennasis.bluepaper.ble.bluez

import com.avicennasis.bluepaper.ble.ConnectionState
import com.avicennasis.bluepaper.ble.ScannedDevice
import com.avicennasis.bluepaper.printer.PrinterNotConnectedException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** Drives the transport against a stand-in bridge whose print job never finishes. */
class BleakBleTransportTest {

    private val dir = kotlin.io.path.createTempDirectory("bridge-test").toFile()
    private val log = File(dir, "log").apply { createNewFile() }
    private val script = File(dir, "fake_bridge.py").apply {
        writeText(
            """
            import json, signal, sys
            def log(event):
                with open('${log.absolutePath}', "a") as f: f.write(event + "\n")
            def stop(*_):
                log("terminated")
                sys.exit(0)
            signal.signal(signal.SIGTERM, stop)
            print(json.dumps({"ready": True}), flush=True)
            for line in sys.stdin:
                cmd = json.loads(line)["cmd"]
                log(cmd)
                if cmd == "write_stream": continue
                if cmd == "quit": break
                print(json.dumps({"ok": True}), flush=True)
            """.trimIndent(),
        )
    }
    private val transport = BleakBleTransport(bridgeCommand = { listOf("python3", script.absolutePath) })
    private val printer = ScannedDevice("Y813BT-3456_LE", "E8:D4:1E:12:34:56", 0, emptyList())

    private fun events() = log.readLines()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `disconnect during a print job is immediate and ends the job`() = runBlocking {
        transport.connect(printer)
        val job = async(Dispatchers.IO) { runCatching { transport.writeStream(ByteArray(1000)) } }
        withTimeout(10.seconds) { while ("write_stream" !in events()) delay(20) }

        val took = measureTime { withTimeout(10.seconds) { transport.disconnect() } }

        assertTrue(took < 3.seconds, "disconnect took $took")
        assertEquals(ConnectionState.DISCONNECTED, transport.connectionState.value)
        assertIs<PrinterNotConnectedException>(withTimeout(5.seconds) { job.await() }.exceptionOrNull())
        assertEquals(listOf("connect", "write_stream", "terminated"), events())
    }

    @Test
    fun `disconnect when idle asks the bridge to close the link`() = runBlocking {
        transport.connect(printer)
        withTimeout(10.seconds) { transport.disconnect() }
        assertEquals(ConnectionState.DISCONNECTED, transport.connectionState.value)
        assertEquals(listOf("connect", "disconnect"), events().take(2))
    }
}
