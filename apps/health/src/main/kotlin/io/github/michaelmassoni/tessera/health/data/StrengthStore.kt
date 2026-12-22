package io.github.michaelmassoni.tessera.health.data

import android.content.Context
import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.core.settings.NewerDataException
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.engine.strength.Exercise
import io.github.michaelmassoni.tessera.health.engine.strength.Library
import io.github.michaelmassoni.tessera.health.engine.strength.StrengthData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Strength workouts (docs/health.md, Strength workouts): routines, history and settings in
 * `strength.json`, the workout in progress in `strength-active.json`, so typing a set rewrites a
 * small file. Both are in the app's files, so the suite backup carries them.
 *
 * Changes apply in memory at once ([update] is cheap, fine on the main thread once [load] has run)
 * and are written in order on a background thread.
 */
class StrengthStore(
    private val context: Context,
) {
    private val file = DataFile(File(context.filesDir, FILE))
    private val activeFile = DataFile(File(context.filesDir, ACTIVE_FILE))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = Channel<StrengthData>(Channel.CONFLATED)

    private val _data = MutableStateFlow<StrengthData?>(null)
    val data: StateFlow<StrengthData?> = _data.asStateFlow()

    /** The bundled exercises, read once. */
    @Volatile
    private var builtIn: List<Exercise>? = null

    private var written: StrengthData? = null

    init {
        scope.launch {
            for (next in pending) save(next)
        }
    }

    /** Reads the files and the library. Blocking: call it off the main thread. */
    @Synchronized
    fun load() {
        if (_data.value != null) return
        if (builtIn ==
            null
        ) {
            builtIn =
                runCatching { context.assets.open(LIBRARY).use { Library.parse(it.reader().readText()) } }.getOrDefault(emptyList())
        }
        // One that can't be read now isn't written over.
        val main = file.readOrNull(::decode) ?: StrengthData()
        val active = activeFile.readOrNull { json.decodeFromString<ActiveFile>(it) }?.active
        val loaded = main.copy(active = active)
        written = loaded
        _data.value = loaded
    }

    fun library(data: StrengthData): Library = Library(builtIn.orEmpty(), data.custom, data.names)

    fun current(): StrengthData {
        if (_data.value == null) load()
        return _data.value ?: StrengthData()
    }

    /** Applies [change] now and saves it in the background. */
    @Synchronized
    fun update(change: (StrengthData) -> StrengthData) {
        val next = change(current())
        _data.value = next
        val _ = pending.trySend(next)
    }

    private fun save(next: StrengthData) {
        val before = written
        val _ =
            runCatching {
                if (before == null || before.copy(active = null) != next.copy(active = null)) {
                    file.write(json.encodeToString(StrengthFile(VERSION, next.copy(active = null))))
                }
                if (before?.active != next.active) {
                    if (next.active == null) activeFile.delete() else activeFile.write(json.encodeToString(ActiveFile(next.active)))
                }
                written = next
            }
    }

    private fun decode(text: String): StrengthData {
        if (json.decodeFromString<FileVersion>(text).version > VERSION) throw NewerDataException(FILE)
        return json.decodeFromString<StrengthFile>(text).data
    }

    @Serializable
    private data class StrengthFile(
        val version: Int,
        val data: StrengthData,
    )

    @Serializable
    private data class FileVersion(
        val version: Int = VERSION,
    )

    @Serializable
    private data class ActiveFile(
        val active: ActiveSession? = null,
    )

    private companion object {
        const val FILE = "strength.json"
        const val ACTIVE_FILE = "strength-active.json"
        const val LIBRARY = "exercises.json"
        const val VERSION = 1
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = false
            }
    }
}
