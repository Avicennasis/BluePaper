package com.avicennasis.bluepaper.ble.bluez

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BleakBridgeCommandsTest {

    @Test
    fun `bridge profile follows the printer's language`() {
        assertEquals("tspl", bridgeProfile("Y813BT-3456_LE"))
        assertEquals("niimbot", bridgeProfile("D110_M-HC23072563"))
        assertEquals("niimbot", bridgeProfile("Mystery"))
    }

    @Test
    fun `write_stream is logged by size, not payload`() {
        val data = ByteArray(120_000)
        val cmd = buildJsonObject {
            put("cmd", "write_stream")
            put("data", data.toHex())
        }
        val line = describeForLog(cmd)
        assertTrue("120000" in line, line)
        assertTrue(line.length < 200, "log line is ${line.length} chars")
    }

    @Test
    fun `other commands are logged as sent`() {
        val cmd = buildJsonObject {
            put("cmd", "connect")
            put("address", "E8:D4:1E:12:34:56")
        }
        assertEquals(cmd.toString(), describeForLog(cmd))
    }

    @Test
    fun `hex encoding`() {
        assertEquals("000fff", byteArrayOf(0, 0x0f, -1).toHex())
        assertEquals("", ByteArray(0).toHex())
    }
}
