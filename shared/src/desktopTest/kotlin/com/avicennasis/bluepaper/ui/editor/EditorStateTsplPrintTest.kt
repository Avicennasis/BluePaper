package com.avicennasis.bluepaper.ui.editor

import com.avicennasis.bluepaper.ble.MockBleTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EditorStateTsplPrintTest {

    private val transport = MockBleTransport()
    private val state = EditorState(transport, CoroutineScope(Dispatchers.Unconfined))
    private val fullLabel = List(1202) { ByteArray(101) }

    @Test
    fun `y813bt prints as one TSPL job`() {
        transport.connectMock()
        state.selectModel("y813bt")
        state.print(fullLabel, 808, 1202)

        assertEquals(1, transport.sentStreams.size)
        val text = transport.sentStreams.single().decodeToString()
        assertTrue(text.startsWith("SIZE 102 mm,152 mm\r\n"), text.take(40))
        assertTrue("BITMAP 4,12,101,1202,1," in text)
        assertTrue("DENSITY 10\r\n" in text)
        assertTrue(text.endsWith("PRINT 1,1\r\n"))
        assertTrue(transport.sentCommands.isEmpty())
        assertEquals(PrintProgress(1, 1, false, sentOnly = true), state.printProgress.value)
    }

    @Test
    fun `quantity goes into PRINT`() {
        transport.connectMock()
        state.selectModel("y813bt")
        state.setQuantity(3)
        state.print(fullLabel, 808, 1202)
        assertTrue(transport.sentStreams.single().decodeToString().endsWith("PRINT 1,3\r\n"))
    }

    @Test
    fun `not connected shows an error`() {
        state.selectModel("y813bt")
        state.print(fullLabel, 808, 1202)
        assertNotNull(state.printProgress.value.error)
        assertFalse(state.printProgress.value.isPrinting)
        assertTrue(transport.sentStreams.isEmpty())
    }

    @Test
    fun `niimbot models never use writeStream`() {
        transport.connectMock()
        state.selectModel("d110")
        state.print(List(96) { ByteArray(30) }, 240, 96)
        assertTrue(transport.sentStreams.isEmpty())
        assertTrue(transport.sentCommands.isNotEmpty())
    }
}
