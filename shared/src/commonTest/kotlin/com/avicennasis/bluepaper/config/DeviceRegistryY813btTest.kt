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
        assertEquals(TsplSettings(gapMm = 3, speed = 4), c.tspl)
    }

    @Test
    fun `y813bt sizes are the two 4x6 variants, 100x150 first`() {
        val s = DeviceRegistry.get("y813bt")!!.labelSizes
        assertEquals(listOf("4x6 (100x150 mm)", "4x6 in"), s.map { it.displayName })
        assertEquals(799 to 1198, s[0].widthPx to s[0].heightPx)
        assertEquals(812 to 1218, s[1].widthPx to s[1].heightPx)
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
