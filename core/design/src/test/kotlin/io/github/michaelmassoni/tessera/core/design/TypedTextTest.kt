package io.github.michaelmassoni.tessera.core.design

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypedTextTest {
    private val text = TypedText("")

    @Test
    fun `values that come back late don't undo fast typing`() {
        listOf("s", "se", "ses").forEach { assertTrue(text.typed(it)) }
        assertFalse(text.isFromOutside("s"))
        assertTrue(text.typed("sesa"))
        // A frame can skip values.
        assertFalse(text.isFromOutside("ses"))
        assertFalse(text.isFromOutside("sesa"))
    }

    @Test
    fun `a change from outside is taken`() {
        text.typed("wrong")
        assertFalse(text.isFromOutside("wrong"))
        // The form was cleared.
        assertTrue(text.isFromOutside(""))
        // The field now shows it, which isn't typing.
        assertFalse(text.typed(""))
        assertTrue(text.typed("r"))
    }

    @Test
    fun `typing and deleting before the value comes back is reported`() {
        assertTrue(text.typed("a"))
        assertTrue(text.typed("ab"))
        assertTrue(text.typed("a"))
        assertFalse(text.isFromOutside("ab"))
        assertFalse(text.isFromOutside("a"))
    }
}
