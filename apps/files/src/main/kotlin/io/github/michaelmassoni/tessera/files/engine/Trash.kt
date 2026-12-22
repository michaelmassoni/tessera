package io.github.michaelmassoni.tessera.files.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.UUID

/** Something in the trash: where it came from and where it is now. */
@Serializable
data class TrashedItem(
    val id: String,
    val originalPath: String,
    val trashedPath: String,
    val deletedAt: Long,
    val isDirectory: Boolean,
    val size: Long,
    /** Found by [Trash.recover]: [originalPath] and [deletedAt] are stand-ins, not where and when it was deleted. */
    val recovered: Boolean = false,
) {
    val name: String get() = File(originalPath).name

    /** When it will be deleted for good. */
    fun expiresAt(): Long = deletedAt + Trash.KEEP_MILLIS
}

/**
 * A recycle bin for the file browser. Deleting moves an item into a hidden `.Trash-tessera`
 * folder at the root of its own volume (a rename, so it's instant and needs no extra space) and
 * records it in [index]. A `.nomedia` file there keeps trashed photos out of galleries. Items are
 * restored to where they were (with a new name if that's taken) or deleted for good after
 * [KEEP_MILLIS]. An item leaves the index only once its file is restored or really gone: one that
 * can't be seen because its volume isn't in [mounted] (the roots of the volumes that can be read
 * now) waits for it to come back. Thread-safe (each call is synchronized).
 */
class Trash(
    private val index: File,
    private val mounted: () -> List<File>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(TrashedItem.serializer())

    /**
     * Everything in the index, newest first, including what's on volumes that aren't mounted. An
     * index that won't read is set aside, not written over; [recover] then finds its items again.
     */
    @Synchronized
    fun items(): List<TrashedItem> {
        if (!index.exists()) return emptyList()
        return runCatching { json.decodeFromString(serializer, index.readText()) }
            .getOrElse {
                val aside = File(index.path + ".unreadable-" + System.currentTimeMillis())
                if (!index.renameTo(aside)) throw IOException("Can't read the trash index", it)
                emptyList()
            }.sortedByDescending { it.deletedAt }
    }

    /** The items that can be restored or deleted now: those whose files can be seen. */
    fun available(): List<TrashedItem> = items().filter { File(it.trashedPath).exists() }

    private fun save(items: List<TrashedItem>) {
        index.parentFile?.mkdirs()
        val temp = File(index.path + ".tmp")
        temp.writeText(json.encodeToString(serializer, items))
        if (!temp.renameTo(index)) throw IOException("Couldn't save the trash index")
    }

    /**
     * Moves [files] to the trash of the volume each is on ([rootOf]). Stops at the first failure,
     * keeping what was already moved. @return the new items.
     */
    @Synchronized
    fun move(
        files: List<File>,
        rootOf: (File) -> File,
    ): List<TrashedItem> {
        // Read first: if the index can't be, nothing has moved yet.
        val before = items()
        val added = mutableListOf<TrashedItem>()
        try {
            for (file in files) {
                val dir = File(rootOf(file), DIR_NAME)
                if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Can't create $dir")
                File(dir, ".nomedia").takeUnless { it.exists() }?.createNewFile()
                val id = UUID.randomUUID().toString()
                val prefix = "$id-"
                val target = File(dir, prefix + Naming.shorten(file.name, Naming.MAX_BYTES - prefix.length))
                val size = sizeOf(file)
                val directory = file.isDirectory
                if (!file.renameTo(target)) throw IOException("Can't move ${file.path} to the trash")
                added += TrashedItem(id, file.absolutePath, target.absolutePath, now(), directory, size)
            }
        } finally {
            if (added.isNotEmpty()) save(before + added)
        }
        return added
    }

    /**
     * Puts items back where they were; any that can't be (their volume isn't mounted, say) stay in
     * the trash. @return the restored files (renamed if their place was taken).
     */
    @Synchronized
    fun restore(ids: Collection<String>): List<File> {
        val all = items()
        val restored = mutableListOf<File>()
        val kept =
            all.filter { item ->
                if (item.id !in ids || !File(item.trashedPath).exists()) return@filter true
                val original = File(item.originalPath)
                val parent = original.parentFile ?: return@filter true
                parent.mkdirs()
                val target =
                    if (original.exists()) {
                        // Leaves room for the " (1)".
                        File(parent, Naming.uniqueName(parent, Naming.shorten(original.name, Naming.MAX_BYTES - COUNTER_BYTES)))
                    } else {
                        original
                    }
                if (File(item.trashedPath).renameTo(target)) {
                    restored += target
                    false
                } else {
                    true
                }
            }
        if (kept.size != all.size) save(kept)
        return restored
    }

    /** Deletes items for good, keeping any that can't be deleted now. @return how many went. */
    @Synchronized
    fun delete(ids: Collection<String>): Int = drop { it.id in ids }

    @Synchronized
    fun empty(): Int = drop { true }

    /** Deletes items older than [KEEP_MILLIS], and forgets ones that are already gone. @return how many went. */
    @Synchronized
    fun purge(): Int = drop { it.expiresAt() <= now() || !File(it.trashedPath).exists() }

    /** Deletes the items [unwanted] picks; one whose file can't be seen goes only if its volume is mounted. */
    private fun drop(unwanted: (TrashedItem) -> Boolean): Int {
        val roots = mounted()
        val all = items()
        val kept =
            all.filterNot { item ->
                if (!unwanted(item)) return@filterNot false
                val file = File(item.trashedPath)
                if (file.exists()) {
                    file.deleteRecursively()
                } else {
                    // Gone, or only out of sight with its volume?
                    roots.any { file.startsWith(it) && it.isDirectory }
                }
            }
        if (kept.size != all.size) save(kept)
        return all.size - kept.size
    }

    /**
     * Lists again what's in the mounted volumes' trash folders but not in the index (lost with the
     * index, or left by an earlier install). Where each came from isn't recorded there, so it
     * restores to its volume's Download folder, and its [KEEP_MILLIS] start now.
     * @return how many were found.
     */
    @Synchronized
    fun recover(): Int {
        val all = items()
        val known = all.mapTo(mutableSetOf()) { it.id }
        val found =
            mounted().flatMap { root ->
                File(root, DIR_NAME).listFiles().orEmpty().mapNotNull { file ->
                    val id = file.name.take(ID_LENGTH)
                    val name = file.name.drop(ID_LENGTH + 1)
                    val ours = ID.matches(id) && file.name.getOrNull(ID_LENGTH) == '-' && Naming.validate(name) == null
                    if (!ours || !known.add(id)) return@mapNotNull null
                    TrashedItem(
                        id = id,
                        originalPath = File(root, "$RECOVERED_DIR/$name").absolutePath,
                        trashedPath = file.absolutePath,
                        deletedAt = now(),
                        isDirectory = file.isDirectory,
                        size = sizeOf(file),
                        recovered = true,
                    )
                }
            }
        if (found.isNotEmpty()) save(all + found)
        return found.size
    }

    private fun sizeOf(file: File): Long =
        if (file.isDirectory) file.walkTopDown().filter { it.isFile }.sumOf { it.length() } else file.length()

    companion object {
        const val DIR_NAME = ".Trash-tessera"
        const val KEEP_DAYS = 30
        const val KEEP_MILLIS = KEEP_DAYS * 24 * 60 * 60 * 1000L

        /** Android's Downloads folder, the same on every volume (Environment.DIRECTORY_DOWNLOADS). */
        private const val RECOVERED_DIR = "Download"
        private const val COUNTER_BYTES = 10
        private const val ID_LENGTH = 36
        private val ID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
    }
}
