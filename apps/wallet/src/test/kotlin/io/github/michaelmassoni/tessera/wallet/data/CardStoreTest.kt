package io.github.michaelmassoni.tessera.wallet.data

import android.app.Application
import io.github.michaelmassoni.tessera.wallet.engine.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class CardStoreTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val file = File(app.filesDir, "cards.json")
    private val card = Card(id = "c1", name = "Library", number = "123")

    @Test fun `cards are saved and read back`() {
        assertTrue(CardStore(app).update { it + card })
        val again = CardStore(app)
        assertEquals(listOf(card), again.all())
        assertTrue(again.complete)
    }

    @Test fun `an unreadable file is set aside, and its pictures aren't up for deletion`() {
        file.writeText("""{"version":1,"cards":[{"id":""")
        val store = CardStore(app)
        assertTrue(store.update { it + card })
        assertFalse(store.complete)
        assertEquals(listOf(card), CardStore(app).all())
        val aside = app.filesDir.listFiles()!!.single { it.name.startsWith("cards.json.unreadable-") }
        assertEquals("""{"version":1,"cards":[{"id":""", aside.readText())
        assertFalse(CardStore(app).apply { load() }.complete)
    }

    @Test fun `a file from a newer version isn't touched`() {
        val newer = """{"version":2,"wallets":[]}"""
        file.writeText(newer)
        val store = CardStore(app)
        assertFalse(store.update { it + card })
        assertFalse(store.complete)
        assertEquals(newer, file.readText())
        assertFalse(app.filesDir.list()!!.any { "unreadable" in it })
    }
}
