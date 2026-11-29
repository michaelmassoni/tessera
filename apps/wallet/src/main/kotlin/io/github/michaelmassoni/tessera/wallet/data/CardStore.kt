package io.github.michaelmassoni.tessera.wallet.data

import android.content.Context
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
    private val file = File(context.filesDir, FILE)
    private val _cards = MutableStateFlow<List<Card>?>(null)
    val cards: StateFlow<List<Card>?> = _cards.asStateFlow()

    @Synchronized
    fun load() {
        _cards.value =
            if (!file.exists()) {
                emptyList()
            } else {
                // A file that won't read is kept aside rather than written over.
                runCatching { json.decodeFromString<CardsFile>(file.readText()).cards }.getOrElse {
                    file.renameTo(File(file.parentFile, "$FILE.unreadable-${System.currentTimeMillis()}"))
                    emptyList()
                }
            }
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
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "$FILE.tmp")
            tmp.writeText(json.encodeToString(CardsFile(VERSION, next)))
            if (!tmp.renameTo(file)) throw IOException("Couldn't save the cards")
            _cards.value = next
        }.isSuccess
    }

    @Serializable
    private data class CardsFile(
        val version: Int,
        val cards: List<Card>,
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
