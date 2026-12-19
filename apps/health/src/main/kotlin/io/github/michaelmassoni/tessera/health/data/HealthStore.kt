package io.github.michaelmassoni.tessera.health.data

import android.content.Context
import io.github.michaelmassoni.tessera.health.engine.HealthData
import io.github.michaelmassoni.tessera.health.engine.StepState
import io.github.michaelmassoni.tessera.health.engine.StepsSeen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * Health's own data: one JSON file in the app's files (docs/health.md, Data), so the suite backup
 * carries it. Reads and writes are blocking: call them off the main thread.
 */
class HealthStore(
    context: Context,
) {
    private val file = File(context.filesDir, FILE)

    /** The step counter's last reading belongs to this phone, so it's kept out of backups. */
    private val stepFile = File(context.noBackupFilesDir, STEP_FILE)

    /** The widget's copy of today's steps: a cache, so it's kept out of backups too. */
    private val seenFile = File(context.noBackupFilesDir, SEEN_FILE)

    private val _data = MutableStateFlow<HealthData?>(null)
    val data: StateFlow<HealthData?> = _data.asStateFlow()

    private val _seen = MutableStateFlow<StepsSeen?>(null)

    @Synchronized
    fun load() {
        _data.value =
            if (!file.exists()) {
                HealthData()
            } else {
                // A file that won't read is kept aside rather than written over.
                runCatching { json.decodeFromString<HealthFile>(file.readText()).data }.getOrElse {
                    file.renameTo(File(file.parentFile, "$FILE.unreadable-${System.currentTimeMillis()}"))
                    HealthData()
                }
            }
    }

    fun current(): HealthData {
        if (_data.value == null) load()
        return _data.value ?: HealthData()
    }

    /** Applies [change] and saves. @return false if it couldn't be saved. */
    @Synchronized
    fun update(change: (HealthData) -> HealthData): Boolean {
        val next = change(current())
        return runCatching {
            write(file, json.encodeToString(HealthFile(VERSION, next)))
            _data.value = next
        }.isSuccess
    }

    @Synchronized
    fun stepState(): StepState? = runCatching { json.decodeFromString<StepState>(stepFile.readText()) }.getOrNull()

    @Synchronized
    fun saveStepState(state: StepState) {
        val _ = runCatching { write(stepFile, json.encodeToString(state)) }
    }

    /** Today's step total as last read, for the widget (docs/health.md, Widget). */
    @Synchronized
    fun stepsSeen(): StepsSeen? =
        runCatching { json.decodeFromString<StepsSeen>(seenFile.readText()) }.getOrNull().also { _seen.value = it }

    /** The same, as it changes: the widget redraws from it. Null until [stepsSeen] or [saveStepsSeen]. */
    val seen: StateFlow<StepsSeen?> get() = _seen.asStateFlow()

    @Synchronized
    fun saveStepsSeen(seen: StepsSeen) {
        if (runCatching { write(seenFile, json.encodeToString(seen)) }.isSuccess) _seen.value = seen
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
    private data class HealthFile(
        val version: Int,
        val data: HealthData,
    )

    private companion object {
        const val FILE = "health.json"
        const val STEP_FILE = "step-counter.json"
        const val SEEN_FILE = "steps-seen.json"
        const val VERSION = 1
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
    }
}
