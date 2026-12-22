package io.github.michaelmassoni.tessera.clock.data

import io.github.michaelmassoni.tessera.core.settings.DataFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * A small JSON document on disk with an in-memory [StateFlow] copy. Writes are synchronous and
 * atomic ([DataFile]): data is tiny, and receivers that run while an alarm fires need it on disk
 * before they return. A corrupt file is set aside and replaced by [default]. A change that can't be
 * saved still applies here, so an alarm goes on; the next change saves everything again.
 *
 * [sync] false skips syncing to disk, for what only matters while it happens.
 */
class JsonStore<T>(
    file: File,
    private val serializer: KSerializer<T>,
    private val default: T,
    private val sync: Boolean = true,
) {
    private val disk = DataFile(file)
    private val lock = Any()
    private val flow = MutableStateFlow(read())

    val state: StateFlow<T> = flow.asStateFlow()

    val value: T get() = flow.value

    fun update(transform: (T) -> T): T =
        synchronized(lock) {
            val next = transform(flow.value)
            if (next != flow.value) {
                val _ = disk.tryWrite(json.encodeToString(serializer, next), sync)
                flow.value = next
            }
            next
        }

    /** Wrapped, as the value itself may be null ("null" in the file). */
    private fun read(): T {
        val saved = disk.readOrNull { Saved(json.decodeFromString(serializer, it)) } ?: return default
        return saved.value
    }

    private class Saved<T>(
        val value: T,
    )

    private companion object {
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
    }
}
