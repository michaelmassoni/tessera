package io.github.michaelmassoni.tessera.core.settings

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetSettingsTest {
    private val widget = DpSize(300.dp, 400.dp)

    @Test
    fun `a widget that fits keeps its size`() = assertEquals(1f, fitScale(widget, 380.dp, 500.dp), 0f)

    @Test
    fun `a widget too tall or too wide shrinks to fit`() {
        assertEquals(0.5f, fitScale(widget, 380.dp, 200.dp), 0.001f)
        assertEquals(0.5f, fitScale(widget, 150.dp, 500.dp), 0.001f)
    }

    @Test
    fun `no room is nothing, not a mirror image`() = assertEquals(0f, fitScale(widget, 100.dp, (-8).dp), 0f)
}
