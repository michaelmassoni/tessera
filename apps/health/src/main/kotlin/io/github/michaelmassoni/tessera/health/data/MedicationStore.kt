package io.github.michaelmassoni.tessera.health.data

import android.content.Context
import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.core.settings.NewerDataException
import io.github.michaelmassoni.tessera.health.engine.DoseUnitUpgrade
import io.github.michaelmassoni.tessera.health.engine.MedicationData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * Medications and their answered doses, in `medications.json` (docs/health.md, Medications): a file
 * of its own, so ticking a dose doesn't rewrite the habits. The suite backup carries it. Reads and
 * writes are blocking: call them off the main thread.
 */
class MedicationStore(
    context: Context,
) {
    private val file = DataFile(File(context.filesDir, FILE))

    private val _data = MutableStateFlow<MedicationData?>(null)
    val data: StateFlow<MedicationData?> = _data.asStateFlow()

    @Synchronized
    fun load() {
        // If it can't be read now, [update] won't write over it.
        _data.value = file.readOrNull(::decode) ?: MedicationData()
    }

    private fun decode(text: String): MedicationData {
        if (json.decodeFromString<FileVersion>(text).version > VERSION) throw NewerDataException(FILE)
        val file = json.parseToJsonElement(text).jsonObject
        val data = file["data"]?.jsonObject ?: return MedicationData()
        val old = json.decodeFromString<FileVersion>(text).version < UNITS_VERSION
        return json.decodeFromJsonElement(if (old) DoseUnitUpgrade.upgrade(data) else data)
    }

    fun current(): MedicationData {
        if (_data.value == null) load()
        return _data.value ?: MedicationData()
    }

    /** Applies [change] and saves. @return false if it couldn't be saved. */
    @Synchronized
    fun update(change: (MedicationData) -> MedicationData): Boolean {
        val next = change(current())
        return runCatching {
            file.write(json.encodeToString(MedicationFile(VERSION, next)))
            _data.value = next
        }.isSuccess
    }

    @Serializable
    private data class MedicationFile(
        val version: Int,
        val data: MedicationData,
    )

    @Serializable
    private data class FileVersion(
        val version: Int = 1,
    )

    private companion object {
        const val FILE = "medications.json"
        const val VERSION = 2

        /** From when amounts have units. */
        const val UNITS_VERSION = 2
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
    }
}
