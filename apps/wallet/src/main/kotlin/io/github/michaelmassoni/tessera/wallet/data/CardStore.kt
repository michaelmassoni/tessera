package io.github.michaelmassoni.tessera.wallet.data

import android.content.Context
import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.core.settings.NewerDataException
import io.github.michaelmassoni.tessera.wallet.engine.Card
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * The cards: one JSON file in the app's files (docs/wallet.md, Storage), so the suite backup
 * carries it. Null until read. Reads and writes are blocking: call them off the main thread.
 */
class CardStore(
    context: Context,
) {
    private val file = DataFile(File(context.filesDir, FILE))
    private val _cards = MutableStateFlow<List<Card>?>(null)
    val cards: StateFlow<List<Card>?> = _cards.asStateFlow()

    /** Whether [cards] is every card there ever was here: false if the file couldn't be read, now or earlier. */
    @Volatile
    var complete = false
        private set

    @Synchronized
    fun load() {
        val (cards, read) =
            try {
                file.read(::decode).orEmpty() to true
            } catch (_: IOException) {
                // Left as it is, and [update] won't write over it.
                emptyList<Card>() to false
            }
        complete = read && !file.wasSetAside()
        _cards.value = cards
    }

    private fun decode(text: String): List<Card> {
        if (json.decodeFromString<FileVersion>(text).version > VERSION) throw NewerDataException(FILE)
        return json.decodeFromString<CardsFile>(text).cards
    }

    fun all(): List<Card> {
        if (_cards.value == null) load()
        return _cards.value.orEmpty()
    }

    /** Applies [change] to the cards and saves them. @return false if they couldn't be saved. */
    @Synchronized
    fun update(change: (List<Card>) -> List<Card>): Boolean {
        val next = change(all())
        return runCatching {
            file.write(json.encodeToString(CardsFile(VERSION, next)))
            _cards.value = next
        }.isSuccess
    }

    @Serializable
    private data class CardsFile(
        val version: Int,
        val cards: List<Card>,
    )

    @Serializable
    private data class FileVersion(
        val version: Int = VERSION,
    )

    private companion object {
        const val FILE = "cards.json"
        const val VERSION = 1
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
    }
}
