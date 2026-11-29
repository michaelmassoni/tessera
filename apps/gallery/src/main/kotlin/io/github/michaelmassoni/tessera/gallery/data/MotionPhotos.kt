package io.github.michaelmassoni.tessera.gallery.data

import android.content.Context
import android.net.Uri
import android.util.LruCache
import io.github.michaelmassoni.tessera.gallery.engine.MotionPhoto
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Finds and plays the video in a motion photo (docs/gallery.md). Call off the main thread. The
 * video is copied once into the cache, where the player reads it.
 */
class MotionPhotos(
    context: Context,
) {
    private val context = context.applicationContext
    private val dir = File(context.cacheDir, "motion")

    // Whether a photo version is a motion photo, so swiping back and forth doesn't read it again.
    private val known = LruCache<String, Boolean>(256)

    /** Whether the photo's XMP says it's a motion photo (Samsung's older files only show on playing). */
    fun isMotionPhoto(
        uri: Uri,
        version: String,
    ): Boolean = known.get(version) ?: (xmpStart(uri) != null).also { known.put(version, it) }

    /** The photo's video as a file, or null if it hasn't one. */
    fun video(
        uri: Uri,
        version: String,
    ): File? {
        val out = File(dir, version.hashCode().toUInt().toString(16) + ".mp4")
        if (out.exists()) return out
        val start = xmpStart(uri) ?: samsungStart(uri) ?: return null
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                FileInputStream(fd.fileDescriptor).use { input ->
                    input.channel.position(start)
                    val head = ByteArray(MP4_CHECK)
                    val read = input.read(head)
                    // An MP4 opens with a box whose type is "ftyp": anything else isn't a video we can play.
                    if (read < MP4_CHECK || String(head, 4, 4, Charsets.US_ASCII) != "ftyp") return null
                    dir.mkdirs()
                    val tmp = File(dir, out.name + ".tmp")
                    tmp.outputStream().use { o ->
                        o.write(head, 0, read)
                        input.copyTo(o)
                    }
                    if (tmp.renameTo(out)) out else null
                }
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun xmpStart(uri: Uri): Long? =
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                val size = fd.statSize
                val head = ByteArray(minOf(size, MotionPhoto.HEAD_BYTES.toLong()).toInt())
                FileInputStream(fd.fileDescriptor).use { readFully(it, head) }
                MotionPhoto.xmp(head)?.let { MotionPhoto.videoStart(it, size) }
            }
        } catch (_: IOException) {
            null
        }

    private fun samsungStart(uri: Uri): Long? =
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                val size = fd.statSize
                if (size <= 0 || size > SAMSUNG_MAX) return null
                val bytes = ByteArray(size.toInt())
                FileInputStream(fd.fileDescriptor).use { readFully(it, bytes) }
                MotionPhoto.samsungVideoStart(bytes, 0)
            }
        } catch (_: IOException) {
            null
        }

    private fun readFully(
        input: FileInputStream,
        into: ByteArray,
    ) {
        var at = 0
        while (at < into.size) {
            val n = input.read(into, at, into.size - at)
            if (n < 0) break
            at += n
        }
    }

    private companion object {
        const val MP4_CHECK = 8

        // Samsung's older files are searched whole for the marker, so only up to this size.
        const val SAMSUNG_MAX = 48L * 1024 * 1024
    }
}
