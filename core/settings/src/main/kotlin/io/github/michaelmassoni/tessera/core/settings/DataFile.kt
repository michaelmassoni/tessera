package io.github.michaelmassoni.tessera.core.settings

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** The file was written by a newer version of the app, so this one must not touch it. Thrown by a store's decoder. */
class NewerDataException(
    name: String,
) : IOException("$name is from a newer version")

/**
 * A text file holding someone's data (docs/decisions.md, 2026-12-22): it's replaced whole or not at
 * all, and never written over while what's in it couldn't be read. Every store keeps its file
 * through this. Blocking and thread-safe; a store still has to keep its own changes in order.
 *
 * A file that can't be decoded is set aside as `<name>.unreadable-<time>`, and the store starts
 * empty. One that can't be read just now (an I/O error), or is from a newer version
 * ([NewerDataException]), stays where it is, and [write] refuses until a read works.
 */
class DataFile(
    private val file: File,
) {
    /** The last read failed, so the file may hold data nobody has seen. */
    @Volatile private var unread = false

    /**
     * What [decode] makes of the text, or null if there's no file or it had to be set aside. Any
     * exception [decode] throws means the text is no good, except an [IOException].
     * @throws IOException if it can't be read now; it's left as it is.
     */
    @Throws(IOException::class)
    fun <T : Any> read(decode: (String) -> T): T? {
        try {
            while (true) {
                val text = if (file.exists()) file.readText() else null
                try {
                    val value = text?.let(decode)
                    unread = false
                    return value
                } catch (_: RuntimeException) {
                    // Unless it was replaced meanwhile: then read the new one.
                    if (setAside(text)) {
                        unread = false
                        return null
                    }
                }
            }
        } catch (e: IOException) {
            unread = true
            throw e
        }
    }

    /** [read], or null also when the file can't be read now: changes then stay in memory, as writes are refused. */
    fun <T : Any> readOrNull(decode: (String) -> T): T? =
        try {
            read(decode)
        } catch (_: IOException) {
            null
        }

    /**
     * Replaces the file with [text]: a temporary file, synced to disk, then renamed over it. If
     * anything fails, the file is as it was. [sync] false skips the sync, which can be slow: only for
     * what's rewritten every few seconds or can be fetched again, as a power cut may then lose it.
     * @throws IOException if it couldn't be saved, or the last [read] failed.
     */
    @Throws(IOException::class)
    fun write(
        text: String,
        sync: Boolean = true,
    ) {
        refuseIfUnread()
        file.parentFile?.mkdirs()
        val temp = claimTemp()
        try {
            FileOutputStream(temp).use {
                it.write(text.toByteArray())
                if (sync) it.fd.sync()
            }
            synchronized(renames) {
                if (!temp.renameTo(file)) throw IOException("Couldn't save ${file.name}")
            }
        } catch (e: IOException) {
            temp.delete()
            throw e
        } finally {
            synchronized(temps) { temps -= temp.absolutePath }
        }
    }

    /** [write], for a store that tries again with its next change. @return whether it was saved. */
    fun tryWrite(
        text: String,
        sync: Boolean = true,
    ): Boolean =
        try {
            write(text, sync)
            true
        } catch (_: IOException) {
            false
        }

    /** Deletes the file. @throws IOException if the last [read] failed. */
    @Throws(IOException::class)
    fun delete() {
        refuseIfUnread()
        file.delete()
    }

    /** Whether an earlier version of this file was ever set aside (it may name files nothing else does). */
    fun wasSetAside(): Boolean =
        file.absoluteFile.parentFile
            ?.list()
            .orEmpty()
            .any { it.startsWith(file.name + UNREADABLE) }

    private fun refuseIfUnread() {
        if (unread) throw IOException("${file.name} couldn't be read, so it isn't written over")
    }

    /** @return false if the file no longer holds [text]. */
    private fun setAside(text: String?): Boolean =
        synchronized(renames) {
            if (!file.exists() || file.readText() != text) return false
            var time = System.currentTimeMillis()
            while (aside(time).exists()) time++
            if (!file.renameTo(aside(time))) throw IOException("Couldn't set ${file.name} aside")
            true
        }

    private fun aside(time: Long) = File(file.path + UNREADABLE + time)

    /**
     * A temporary file no other write in this process is using. Names are used again, so one left by
     * a crash is written over in time.
     */
    private fun claimTemp(): File =
        synchronized(temps) {
            val names = generateSequence(1) { it + 1 }.map { "${file.absolutePath}.$it$TEMP" }
            val free = (sequenceOf(file.absolutePath + TEMP) + names).first { it !in temps }
            temps += free
            File(free)
        }

    companion object {
        /** In the name of a file that was set aside, before the time. */
        const val UNREADABLE = ".unreadable-"

        /** Backups leave these out. */
        internal const val TEMP = ".tmp"

        private val temps = mutableSetOf<String>()

        /** So a file just replaced isn't the one set aside. */
        private val renames = Any()
    }
}
