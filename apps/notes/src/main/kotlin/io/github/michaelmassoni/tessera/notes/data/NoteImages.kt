package io.github.michaelmassoni.tessera.notes.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import io.github.michaelmassoni.tessera.notes.engine.Images
import io.github.michaelmassoni.tessera.notes.engine.Note
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Images in notes, kept in the app's own storage (`files/images`), so backups include them and
 * nothing else on the phone can see them. Each is a copy, scaled down to [Images.MAX_SIDE]: the
 * original in the gallery can be deleted without the note losing it.
 */
class NoteImages(
    context: Context,
) {
    private val context = context.applicationContext
    val dir: File = dir(context)

    fun file(name: String): File = File(dir, name)

    /** Copies a picked image in; its new file name, or null if it couldn't be read. Call off the main thread. */
    fun import(uri: Uri): String? =
        try {
            val bitmap =
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    val (w, h) = Images.storedSize(info.size.width, info.size.height)
                    decoder.setTargetSize(w, h)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            // Transparency (a screenshot of a sticker, say) needs PNG; photos are smaller as JPEG.
            val png = bitmap.hasAlpha()
            val name = UUID.randomUUID().toString() + if (png) ".png" else ".jpg"
            dir.mkdirs()
            val tmp = File(dir, "$name.tmp")
            tmp.outputStream().use { bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            bitmap.recycle()
            if (tmp.renameTo(file(name))) name else null.also { tmp.delete() }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    /** Deletes image files no note uses (see [Images.unused]), and half-written ones. */
    fun prune(notes: Collection<Note>) {
        val files = dir.listFiles().orEmpty()
        files.filter { it.name.endsWith(".tmp") }.forEach { it.delete() }
        Images.unused(files.map { it.name }.filterNot { it.endsWith(".tmp") }, notes).forEach { file(it).delete() }
    }

    companion object {
        private const val JPEG_QUALITY = 85

        fun dir(context: Context): File = File(context.filesDir, "images")
    }
}
