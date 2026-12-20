package io.github.michaelmassoni.tessera.health.data

import android.content.Context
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
import java.io.IOException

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
    private val file = File(context.filesDir, FILE)
    private val activeFile = File(context.filesDir, ACTIVE_FILE)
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
        val main = read<StrengthFile>(file)?.data ?: StrengthData()
        val active = read<ActiveFile>(activeFile)?.active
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
                    write(file, json.encodeToString(StrengthFile(VERSION, next.copy(active = null))))
                }
                if (before?.active != next.active) {
                    if (next.active == null) activeFile.delete() else write(activeFile, json.encodeToString(ActiveFile(next.active)))
                }
                written = next
            }
    }

    private inline fun <reified T> read(target: File): T? {
        if (!target.exists()) return null
        // A file that won't read is kept aside rather than written over.
        return runCatching { json.decodeFromString<T>(target.readText()) }.getOrElse {
            target.renameTo(File(target.parentFile, "${target.name}.unreadable-${System.currentTimeMillis()}"))
            null
        }
    }

    private fun write(
        target: File,
        text: String,
    ) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) throw IOException("Couldn't save ${target.name}")
    }

    @Serializable
    private data class StrengthFile(
        val version: Int,
        val data: StrengthData,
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
