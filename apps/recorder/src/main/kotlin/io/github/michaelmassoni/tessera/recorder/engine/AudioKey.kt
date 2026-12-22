package io.github.michaelmassoni.tessera.recorder.engine

import java.io.InputStream
import java.security.MessageDigest

/**
 * What identifies a recording wherever its file goes: its size and the SHA-256 of its bytes. Names
 * change, MediaStore's ids differ between phones, and two recordings can have the same length.
 * The size is only there to tell most recordings apart without reading them.
 */
data class AudioKey(
    val size: Long,
    val sha256: String,
) {
    override fun toString() = "$size-$sha256"

    companion object {
        private val FORMAT = Regex("""(\d+)-([0-9a-f]{64})""")
        private const val BUFFER = 64 * 1024

        /** Reads [toString]'s form; null for anything else. */
        fun parse(text: String): AudioKey? =
            FORMAT.matchEntire(text)?.let { m -> m.groupValues[1].toLongOrNull()?.let { AudioKey(it, m.groupValues[2]) } }

        /** Reads all of [audio]. */
        fun of(audio: InputStream): AudioKey {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BUFFER)
            var size = 0L
            while (true) {
                val n = audio.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                size += n
            }
            return AudioKey(size, digest.digest().joinToString("") { "%02x".format(it) })
        }
    }
}
