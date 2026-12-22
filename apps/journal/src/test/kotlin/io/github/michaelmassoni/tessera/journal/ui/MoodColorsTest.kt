package io.github.michaelmassoni.tessera.journal.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.michaelmassoni.tessera.journal.engine.Mood
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodColorsTest {
    /** A light tertiary container beside a dark primary one, as some wallpapers' dark themes have. */
    private val opposed =
        darkColorScheme(
            primaryContainer = Color(0xFF435478),
            onPrimaryContainer = Color(0xFFD8E2FF),
            tertiaryContainer = Color(0xFFE0C6F0),
            onTertiaryContainer = Color(0xFF3A2948),
        )

    @Test
    fun `every mood's face and day can be read on its colour`() {
        listOf(lightColorScheme(), darkColorScheme(), opposed).forEach { scheme ->
            Mood.entries.forEach { mood ->
                val (container, content) = mood.colors(scheme)
                assertTrue("$mood: ${contrast(container, content)}", contrast(container, content) >= 4.5f)
            }
        }
    }

    private fun contrast(
        a: Color,
        b: Color,
    ): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
