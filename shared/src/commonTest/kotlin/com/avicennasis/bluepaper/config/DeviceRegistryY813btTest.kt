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
        assertEquals(TsplSettings(gapMm = 3, speed = 4, xOffsetDots = 14, yOffsetDots = 12), c.tspl)
    }

    @Test
    fun `y813bt prints 4x6 in labels within the measured printable area`() {
        // Calibration prints 2026-11-24 on the owner's roll: the label's left edge wandered
        // between head dots ~4 and ~7 from label to label, its right edge sat at ~811, and its top
        // ~5 rows into the job. So the canvas keeps ~1.5 mm clear of every edge: 788 x 1202 dots
        // placed at (14, 12) (centred on the measured edges), inside the 1214 rows SIZE 152 mm gives.
        val s = DeviceRegistry.get("y813bt")!!.labelSizes
        assertEquals(listOf("4x6 in"), s.map { it.displayName })
        assertEquals(101.6 to 152.4, s[0].widthMm to s[0].heightMm)
        assertEquals(788 to 1202, s[0].widthPx to s[0].heightPx)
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
