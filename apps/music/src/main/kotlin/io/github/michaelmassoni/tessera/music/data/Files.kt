package io.github.michaelmassoni.tessera.music.data

import java.io.File
import java.io.IOException

/**
 * Replaces the file with [text], whole or not at all: a temporary file, then a rename. Callers take
 * turns (a lock, or one thread), as they'd share the temporary file. @return whether it was saved.
 */
internal fun File.replaceText(text: String): Boolean =
    try {
        val temp = File("$path.tmp")
        temp.writeText(text)
        temp.renameTo(this)
    } catch (_: IOException) {
        false
    }

/**
 * What [decode] makes of the file, or null if there is none. A file that won't read is set aside as
 * `<name>.unreadable-<time>`, so the next save doesn't write over it.
 */
internal fun <T> File.readOrSetAside(decode: (String) -> T): T? {
    if (!exists()) return null
    return runCatching { decode(readText()) }.getOrElse {
        renameTo(File(parentFile, "$name.unreadable-${System.currentTimeMillis()}"))
        null
    }
}
