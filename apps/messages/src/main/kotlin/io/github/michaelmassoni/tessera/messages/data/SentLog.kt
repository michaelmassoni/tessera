package io.github.michaelmassoni.tessera.messages.data

import android.content.Context
import androidx.core.content.edit
import io.github.michaelmassoni.tessera.messages.engine.Addresses
import io.github.michaelmassoni.tessera.messages.engine.Message
import org.json.JSONArray
import org.json.JSONObject

/**
 * Messages this app sent. Android records them in the shared SMS database, where every other
 * messaging app sees them, but hides them from a non-default app that sent them. Keeping a
 * private copy lets the conversation show them here too, and keeps the ones that failed so they
 * can be sent again. Capped at the most recent [MAX].
 */
class SentLog(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("sent", Context.MODE_PRIVATE)

    private fun read(): List<JSONObject> {
        val array = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrDefault(JSONArray())
        return (0 until array.length()).map { array.getJSONObject(it) }
    }

    private fun write(entries: List<JSONObject>) = prefs.edit { putString(KEY, JSONArray(entries.takeLast(MAX)).toString()) }

    /** Keeps a message being sent and returns its id: the time, moved on if another has it. */
    fun add(
        address: String,
        body: String,
        date: Long,
    ): Long =
        synchronized(LOCK) {
            val entries = read()
            val taken = entries.map { it.optLong("d") }.toSet()
            val id = generateSequence(date) { it + 1 }.first { it !in taken }
            write(entries + JSONObject().put("a", address).put("b", body).put("d", id))
            id
        }

    /** Marks a message as not sent. False if it already was (another part failed) or is gone. */
    fun setFailed(id: Long): Boolean =
        synchronized(LOCK) {
            val entries = read()
            val entry = entries.firstOrNull { it.optLong("d") == id && !it.optBoolean("f") } ?: return false
            entry.put("f", true)
            write(entries)
            true
        }

    /** The address and text of a message that failed, or null. */
    fun failed(id: Long): Pair<String, String>? =
        read().firstOrNull { it.optLong("d") == id && it.optBoolean("f") }?.let { it.optString("a") to it.optString("b") }

    fun remove(id: Long) = synchronized(LOCK) { write(read().filterNot { it.optLong("d") == id }) }

    /** Sent messages to [address], as outgoing messages. */
    fun messages(address: String): List<Message> =
        read()
            .filter { Addresses.same(it.optString("a"), address) }
            .map {
                Message(
                    id = "l" + it.optLong("d"),
                    body = it.optString("b"),
                    date = it.optLong("d"),
                    outgoing = true,
                    failed = it.optBoolean("f"),
                )
            }

    private companion object {
        const val KEY = "sent"
        const val MAX = 1000

        /** Receivers and the screen each have their own SentLog over the same preferences. */
        val LOCK = Any()
    }
}
