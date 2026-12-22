package io.github.michaelmassoni.tessera.journal.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.michaelmassoni.tessera.journal.engine.Photos
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** Copies photos into the journal and decodes them to show. Call it off the main thread. */
class JournalPhotos(
    context: Context,
    private val store: JournalStore,
) {
    private val resolver = context.applicationContext.contentResolver

    // By name and width: the timeline shows the same few again and again as it scrolls.
    private val cache =
        object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ) = value.width * value.height * 4
        }

    /** Copies a picked photo in, scaled to [Photos.storedSize]. @return its name, or null if it couldn't be read or saved. */
    fun add(uri: Uri): String? =
        decoding {
            val bitmap =
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                    val (width, height) = Photos.storedSize(info.size.width, info.size.height)
                    decoder.setTargetSize(width, height)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            // Transparency needs PNG; photos are smaller as JPEG.
            val png = bitmap.hasAlpha()
            val out = ByteArrayOutputStream()
            bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, QUALITY, out)
            bitmap.recycle()
            store.addPhoto(out.toByteArray(), png)
        }

    /** The photo, no wider than [width], or null if it can't be shown. */
    fun load(
        name: String,
        width: Int,
    ): ImageBitmap? {
        val key = "$name@$width"
        cache.get(key)?.let { return it }
        val bytes = store.photo(name) ?: return null
        return decoding {
            ImageDecoder
                .decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                    if (info.size.width > width) {
                        decoder.setTargetSize(width, (info.size.height.toLong() * width / info.size.width).toInt().coerceAtLeast(1))
                    }
                }.asImageBitmap()
        }?.also { cache.put(key, it) }
    }

    private fun <T> decoding(block: () -> T?): T? =
        try {
            block()
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }

    private companion object {
        const val QUALITY = 85
    }
}
