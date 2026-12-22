package io.github.michaelmassoni.tessera.music.data

import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.music.engine.LikeChange
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/** The like changes by song id, read once from their file and saved with each change, one change at a time. */
class LikeChanges {
    private val lock = Any()
    private val changes = MutableStateFlow<Map<Long, LikeChange>?>(null)

    /** Kept from the read to the writes, so a file that can't be read isn't written over. Guarded by [lock]. */
    private var disk: DataFile? = null

    private fun disk(file: File) = disk ?: DataFile(file).also { disk = it }

    /** Every change from now on (null until [read]). */
    val flow: StateFlow<Map<Long, LikeChange>?> = changes.asStateFlow()

    fun read(file: File): Map<Long, LikeChange> =
        changes.value ?: synchronized(lock) {
            changes.value ?: disk(file)
                .readOrNull { Json.decodeFromString(serializer, it) }
                .orEmpty()
                .also { changes.value = it }
        }

    /** Applies [change] and saves. Others wait meanwhile, so nothing slow (the network) belongs in it. */
    fun update(
        file: File,
        change: (Map<Long, LikeChange>) -> Map<Long, LikeChange>,
    ) {
        synchronized(lock) {
            val updated = change(read(file))
            changes.value = updated
            val _ = disk(file).tryWrite(Json.encodeToString(serializer, updated))
        }
    }

    private companion object {
        val serializer = MapSerializer(Long.serializer(), LikeChange.serializer())
    }
}
