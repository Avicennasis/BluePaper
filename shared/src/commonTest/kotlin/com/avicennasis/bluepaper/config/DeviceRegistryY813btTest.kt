package com.avicennasis.bluepaper.config

import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceRegistryY813btTest {

    @Test
    fun `y813bt names map to the model`() {
        assertEquals("y813bt", DeviceRegistry.modelForName("Y813BT-3456_LE"))
        assertEquals("y813bt", DeviceRegistry.modelForName("Y813BT (USB)"))
    }

    @Test
    fun `y813bt config`() {
        val c = DeviceRegistry.get("y813bt")!!
        assertEquals(PrinterProtocol.TSPL, c.protocol)
        assertEquals(203, c.dpi)
        assertEquals(0, c.rotation)
        assertEquals(15, c.maxDensity)
        assertEquals(10, c.defaultDensity)
        assertEquals(TsplSettings(gapMm = 3, speed = 4, xOffsetDots = 4, yOffsetDots = 5), c.tspl)
    }

    @Test
    fun `y813bt prints 4x6 in labels within the measured printable area`() {
        // Calibration print 2026-11-24 on the owner's roll: the left 4 dots fell off the label
        // and printing began ~5 rows before it, so the canvas is 808 x 1208 placed at (4, 5).
        val s = DeviceRegistry.get("y813bt")!!.labelSizes
        assertEquals(listOf("4x6 in"), s.map { it.displayName })
        assertEquals(101.6 to 152.4, s[0].widthMm to s[0].heightMm)
        assertEquals(808 to 1208, s[0].widthPx to s[0].heightPx)
    }

    @Test
    fun `niimbot models keep protocol and default density`() {
        for (c in DeviceRegistry.all().filter { it.model != "y813bt" }) {
            assertEquals(PrinterProtocol.NIIMBOT, c.protocol, c.model)
            assertEquals(3, c.defaultDensity, c.model)
        }
    }

    @Test
    fun `unlabelled sizes keep the mm display name`() {
        assertEquals("50x30mm", LabelSize(50.0, 30.0, 203).displayName)
    }
}
