package io.github.michaelmassoni.tessera.recorder.data

import io.github.michaelmassoni.tessera.recorder.engine.AudioKey
import io.github.michaelmassoni.tessera.recorder.engine.Transcript
import io.github.michaelmassoni.tessera.recorder.engine.Waveform
import java.io.File

/** A recording's file as MediaStore lists it: enough to notice that it changed. */
data class AudioFile(
    val id: Long,
    val size: Long,
    /** When it was last changed, in whatever unit: it's only compared. */
    val modified: Long,
)

/**
 * The transcripts, each filed under the [AudioKey] of its recording's audio
 * (docs/recorder.md, "Where transcripts live"): it can only ever show on that audio, on any phone,
 * and one whose recording isn't there just waits.
 *
 * `transcripts/<key>.tsv` is in Tessera backups. The index in [noBackup] isn't: it remembers the key
 * of each recording on this phone, by MediaStore id, so that a file is read once.
 *
 * Up to 1.0.1, transcripts and waveforms were filed by id (`transcripts/<id>.tsv`,
 * `waves/<id>.bin`), and both were in backups. Those already here when this version first runs are
 * this phone's own. One that arrives in a backup later could be any phone's, so it's believed only
 * if the waveform that came with it is the very one this phone kept for that recording.
 */
class TranscriptStore(
    files: File,
    noBackup: File,
    /** Changes when MediaStore starts its ids afresh. */
    private val mediaVersion: () -> String,
    /** When this app's data was last restored from a backup, if it was. */
    private val restoredAt: () -> Long?,
    /** Reads a recording to identify it; null if it can't be read. */
    private val keyOf: (Long) -> AudioKey?,
) {
    private val dir = File(files, "transcripts")
    private val oldWaves = File(files, "waves")

    /** The waveforms, by id: only for this phone, so not in backups. */
    val waveforms = File(files, "waveforms")
    private val indexFile = File(noBackup, "transcripts.index")

    private data class Known(
        val size: Long,
        val modified: Long,
        val key: AudioKey,
    )

    private class Index(
        /** Each recording's key, as long as its file hasn't changed. */
        val known: MutableMap<Long, Known> = mutableMapOf(),
        /** Transcripts still filed by this phone's own ids, with their files' dates (a restore changes those). */
        val own: MutableMap<Long, Long> = mutableMapOf(),
    )

    /** The transcript of each of [recordings] that has one, by id. */
    fun all(recordings: List<AudioFile>): Map<Long, Transcript> =
        synchronized(LOCK) {
            val index = open()
            val sizes = filed().mapTo(mutableSetOf()) { it.size }
            val found = mutableMapOf<Long, Transcript>()
            var changed = false
            for (r in recordings) {
                val old = oldFile(r.id).takeIf { it.exists() && believed(r.id, index) }
                var key = index.known[r.id]?.takeIf { it.size == r.size && it.modified == r.modified }?.key
                if (key == null && (old != null || r.size in sizes)) {
                    // A size that differs from MediaStore's: the file is changing, so not now.
                    key = keyOf(r.id)?.takeIf { it.size == r.size } ?: continue
                    index.known[r.id] = Known(r.size, r.modified, key)
                    changed = true
                }
                if (key == null) continue
                if (old != null) {
                    if (file(key).exists()) old.delete() else old.renameTo(file(key))
                    File(oldWaves, "${r.id}.bin").delete()
                    index.own.remove(r.id)
                    changed = true
                }
                read(file(key))?.let { found[r.id] = it }
            }
            if (changed) write(index)
            found
        }

    /** Files [transcript] under [key], the audio it was made from, which [recording] holds. */
    fun save(
        recording: AudioFile,
        key: AudioKey,
        transcript: Transcript,
    ) = synchronized(LOCK) {
        val index = open()
        dir.mkdirs()
        val tmp = File(dir, "$key.tmp")
        tmp.writeText(transcript.encode())
        tmp.renameTo(file(key))
        if (index.own.remove(recording.id) != null) oldFile(recording.id).delete()
        // If the file has changed meanwhile, all() finds out what it is now.
        if (key.size == recording.size) index.known[recording.id] = Known(recording.size, recording.modified, key)
        write(index)
    }

    /** The audio of recording [id] is gone or replaced: so is its transcript, unless a copy of it has the same audio. */
    fun delete(id: Long) =
        synchronized(LOCK) {
            val index = open()
            val own = index.own.remove(id)
            if (own != null) oldFile(id).delete()
            val key = index.known.remove(id)?.key
            if (key != null && index.known.values.none { it.key == key }) file(key).delete()
            if (own != null || key != null) write(index)
        }

    /** Sorts out what 1.0.1 left, once. Call before using [waveforms]. */
    fun prepare() {
        // Without the lock: a recording mustn't wait to start while others are being read.
        if (indexFile.exists()) return
        synchronized(LOCK) { if (!indexFile.exists()) write(firstIndex()) }
    }

    private fun firstIndex(): Index {
        val restored = restoredAt()

        fun isOwn(file: File) = restored == null || file.lastModified() > restored
        oldWaves.listFiles { f -> f.extension == "bin" && isOwn(f) }?.forEach {
            waveforms.mkdirs()
            it.renameTo(File(waveforms, it.name))
        }
        val index = Index()
        dir.listFiles { f -> f.extension == "tsv" && isOwn(f) }?.forEach { f ->
            f.nameWithoutExtension.toLongOrNull()?.let { index.own[it] = f.lastModified() }
        }
        return index
    }

    /** Whether the transcript filed under [id] is about this phone's recording of that id. */
    private fun believed(
        id: Long,
        index: Index,
    ): Boolean {
        if (index.own[id] == oldFile(id).lastModified()) return true
        val theirs = wave(File(oldWaves, "$id.bin")) ?: return false
        val ours = wave(File(waveforms, "$id.bin")) ?: return false
        // Silence, or a second or two, could be the same by chance.
        return theirs.size >= MIN_LEVELS && theirs.toSet().size >= MIN_DISTINCT && theirs.contentEquals(ours)
    }

    private fun wave(file: File): ByteArray? = runCatching { Waveform.decode(file.readBytes())?.levels }.getOrNull()

    private fun filed(): List<AudioKey> =
        dir
            .listFiles { f -> f.extension == "tsv" }
            ?.mapNotNull { AudioKey.parse(it.nameWithoutExtension) }
            .orEmpty()

    private fun file(key: AudioKey) = File(dir, "$key.tsv")

    private fun oldFile(id: Long) = File(dir, "$id.tsv")

    private fun read(file: File): Transcript? =
        file.takeIf { it.exists() }?.let { f -> runCatching { Transcript.decode(f.readText()) }.getOrNull() }

    private fun open(): Index {
        prepare()
        val index = Index()
        val lines = runCatching { indexFile.readLines() }.getOrDefault(emptyList()).map { it.split('\t') }
        // Other ids than this index was made with: every file has to be read again.
        if (lines.firstOrNull() != listOf(VERSION, mediaVersion())) return index
        for (line in lines.drop(1)) {
            val numbers = line.drop(1).map { it.toLongOrNull() }
            val id = numbers.getOrNull(0) ?: continue
            if (line[0] == OWN) {
                index.own[id] = numbers.getOrNull(1) ?: continue
            } else if (line[0] == KNOWN && line.size == 5) {
                index.known[id] = Known(numbers[1] ?: continue, numbers[2] ?: continue, AudioKey.parse(line[4]) ?: continue)
            }
        }
        return index
    }

    private fun write(index: Index) {
        val text =
            buildString {
                append("$VERSION\t${mediaVersion()}\n")
                index.own.forEach { (id, date) -> append("$OWN\t$id\t$date\n") }
                index.known.forEach { (id, k) -> append("$KNOWN\t$id\t${k.size}\t${k.modified}\t${k.key}\n") }
            }
        indexFile.parentFile?.mkdirs()
        val tmp = File(indexFile.path + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(indexFile)
    }

    private companion object {
        /** The activity and the services each have their own store over the same files. */
        val LOCK = Any()
        const val VERSION = "media"
        const val OWN = "own"
        const val KNOWN = "known"
        const val MIN_LEVELS = 60
        const val MIN_DISTINCT = 10
    }
}
