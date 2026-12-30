package io.github.michaelmassoni.tessera.health.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class AmountsTest {
    private val before = Locale.getDefault()

    @After fun restore() = Locale.setDefault(before)

    @Test fun `an amount to edit is read back as it was`() {
        listOf("en-AU", "de-DE", "fr-FR", "de-CH", "en-IN", "pt-BR").forEach { tag ->
            Locale.setDefault(Locale.forLanguageTag(tag))
            listOf(0.0125, 0.125, 0.5, 1.0, 2.25, 1_000.0, 5_000.0, 12_500.5, 1_000_000.0).forEach {
                assertEquals(tag, it, parseNumber(editableAmount(it)))
            }
        }
    }

    @Test fun `thousands typed with a separator aren't decimals`() {
        Locale.setDefault(Locale.forLanguageTag("en-AU"))
        assertEquals(5_000.0, parseNumber("5,000"))
        assertEquals(1_000_000.0, parseNumber("1,000,000"))
        assertEquals(72.4, parseNumber("72,4"))
        assertEquals(0.125, parseNumber("0,125"))
        assertEquals(0.125, parseNumber("0.125"))
        Locale.setDefault(Locale.GERMANY)
        assertEquals(5_000.0, parseNumber("5.000"))
        assertEquals(72.4, parseNumber("72.4"))
        assertEquals(2.5, parseNumber("2,5"))
        assertNull(parseNumber("two"))
    }

    @Test fun `a small dose isn't rounded`() {
        Locale.setDefault(Locale.forLanguageTag("en-AU"))
        assertEquals("0.125", plainAmount(0.125))
        assertEquals("0.0125", plainAmount(0.0125))
        assertEquals("5,000", plainAmount(5_000.0))
        assertEquals("1", plainAmount(1.0))
    }
}
