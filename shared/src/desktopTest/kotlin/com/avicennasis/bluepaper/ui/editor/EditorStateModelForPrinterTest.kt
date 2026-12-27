package com.avicennasis.bluepaper.ui.editor

import com.avicennasis.bluepaper.ble.MockBleTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals

class EditorStateModelForPrinterTest {
    private val state = EditorState(MockBleTransport(), CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun `connecting a D110_M selects the D110_M model`() {
        // The editor used to stay on its D110 default, so a D110_M got the D110 sequence.
        state.selectModelForPrinter("D110_M-HC23072563")
        assertEquals("d110_m", state.selectedModel.value.model)
    }

    @Test
    fun `an unknown printer name keeps the current model`() {
        state.selectModelForPrinter("Some Speaker")
        assertEquals("d110", state.selectedModel.value.model)
    }

    @Test
    fun `switching to y813bt sets density 10`() {
        // Clamping alone would keep a D110's 3, which prints a shipping label far too light.
        state.selectModel("d110")
        state.setDensity(2)
        state.selectModelForPrinter("Y813BT-3456_LE")
        assertEquals("y813bt", state.selectedModel.value.model)
        assertEquals(10, state.density.value)
        assertEquals("4x6 in", state.selectedLabelSize.value.displayName)
    }

    @Test
    fun `switching back to d110 sets density 3`() {
        state.selectModel("y813bt")
        state.selectModel("d110")
        assertEquals(3, state.density.value)
    }

    @Test
    fun `reselecting the same model keeps the chosen density`() {
        state.selectModel("y813bt")
        state.setDensity(12)
        state.selectModel("y813bt")
        assertEquals(12, state.density.value)
    }

    @Test
    fun `loading a y813bt design keeps its density and size`() {
        state.loadDesign(
            LabelDesign(
                version = 2, model = "y813bt", labelWidthMm = 101.6, labelHeightMm = 152.4,
                density = 7, quantity = 1, elements = emptyList(),
            ),
        )
        assertEquals("y813bt", state.selectedModel.value.model)
        assertEquals(7, state.density.value)
        assertEquals("4x6 in", state.selectedLabelSize.value.displayName)
    }

    @Test
    fun `loading a design keeps its quantity within the editor's limits`() {
        fun loaded(quantity: Int): Int {
            state.loadDesign(LabelDesign(version = 2, model = "y813bt", quantity = quantity))
            return state.quantity.value
        }
        assertEquals(5, loaded(5))
        assertEquals(100, loaded(999_999))
        assertEquals(1, loaded(0))
        assertEquals(1, loaded(-3))
    }
}
