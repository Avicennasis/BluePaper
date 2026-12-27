package com.avicennasis.bluepaper.protocol.tspl

import com.avicennasis.bluepaper.config.LabelSize
import com.avicennasis.bluepaper.config.MAX_LABEL_QUANTITY
import com.avicennasis.bluepaper.config.TsplSettings
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TsplJobTest {

    private fun ascii(b: ByteArray) = b.decodeToString()
    private val label = LabelSize(100.0, 150.0, 203)

    @Test
    fun `exact job bytes`() {
        val rows = listOf(byteArrayOf(0xF0.toByte(), 0x00), byteArrayOf(0x00, 0x01))
        val job = TsplJob.build(rows, label, density = 10, quantity = 3, settings = TsplSettings())
        val header = "SIZE 100 mm,150 mm\r\nGAP 3 mm,0 mm\r\nREFERENCE 0,0\r\nDENSITY 10\r\nSPEED 4\r\nCLS\r\n" +
            "BITMAP 0,0,2,2,1,"
        // Editor rows are 1 = black; TSPL bitmaps print 0 bits, so every byte is inverted.
        val expected = header.encodeToByteArray() +
            byteArrayOf(0x0F, 0xFF.toByte(), 0xFF.toByte(), 0xFE.toByte()) +
            "\r\nPRINT 1,3\r\n".encodeToByteArray()
        assertContentEquals(expected, job)
    }

    @Test
    fun `inch size rounds to whole mm`() {
        val job = TsplJob.build(listOf(byteArrayOf(0)), LabelSize(101.6, 152.4, 203), 10, 1, TsplSettings())
        assertTrue(ascii(job).startsWith("SIZE 102 mm,152 mm\r\n"))
    }

    @Test
    fun `density is clamped to 0-15`() {
        assertTrue("DENSITY 15\r\n" in ascii(TsplJob.build(listOf(byteArrayOf(0)), label, 20, 1, TsplSettings())))
        assertTrue("DENSITY 0\r\n" in ascii(TsplJob.build(listOf(byteArrayOf(0)), label, -1, 1, TsplSettings())))
    }

    @Test
    fun `gap and speed come from the settings`() {
        val text = ascii(TsplJob.build(listOf(byteArrayOf(0)), label, 10, 1, TsplSettings(gapMm = 2, speed = 3)))
        assertTrue("GAP 2 mm,0 mm\r\n" in text)
        assertTrue("SPEED 3\r\n" in text)
    }

    @Test
    fun `bitmap is placed at the printer offset`() {
        val job = TsplJob.build(listOf(byteArrayOf(0)), label, 10, 1, TsplSettings(xOffsetDots = 4, yOffsetDots = 5))
        assertTrue("CLS\r\nBITMAP 4,5,1,1,1," in ascii(job))
    }

    @Test
    fun `full 100x150 label size`() {
        val job = TsplJob.build(List(1198) { ByteArray(100) }, label, 10, 1, TsplSettings())
        val header = "SIZE 100 mm,150 mm\r\nGAP 3 mm,0 mm\r\nREFERENCE 0,0\r\nDENSITY 10\r\nSPEED 4\r\nCLS\r\n" +
            "BITMAP 0,0,100,1198,1,"
        assertEquals(header.length + 119_800 + "\r\nPRINT 1,1\r\n".length, job.size)
    }

    @Test
    fun `rejects bad input`() {
        assertFailsWith<IllegalArgumentException> { TsplJob.build(emptyList(), label, 10, 1, TsplSettings()) }
        assertFailsWith<IllegalArgumentException> {
            TsplJob.build(listOf(ByteArray(2), ByteArray(3)), label, 10, 1, TsplSettings())
        }
        assertFailsWith<IllegalArgumentException> { TsplJob.build(listOf(ByteArray(2)), label, 10, 0, TsplSettings()) }
    }

    @Test
    fun `quantity is capped at the editor's limit`() {
        val rows = listOf(ByteArray(2))
        TsplJob.build(rows, label, 10, MAX_LABEL_QUANTITY, TsplSettings())
        assertFailsWith<IllegalArgumentException> {
            TsplJob.build(rows, label, 10, MAX_LABEL_QUANTITY + 1, TsplSettings())
        }
    }
}
