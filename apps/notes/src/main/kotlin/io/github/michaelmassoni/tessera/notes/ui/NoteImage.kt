package io.github.michaelmassoni.tessera.notes.ui

import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.notes.data.NoteImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

// Decoded images by file and width: the grid shows the same few again and again as it scrolls.
private val cache =
    object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(
            key: String,
            value: ImageBitmap,
        ) = value.width * value.height * 4
    }

/**
 * A note's image [name], as wide as it's allowed and as tall as its shape needs (up to
 * [maxHeight], cropped beyond that). Decoded off the main thread at the width shown. A missing
 * file (an import from another phone) shows nothing.
 */
@Composable
fun NoteImage(
    name: String,
    modifier: Modifier = Modifier,
    maxHeight: Dp = Dp.Unspecified,
) {
    val dir = NoteImages.dir(LocalContext.current)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.coerceAtLeast(1)
        val key = "$name@$width"
        // Null while loading; Unit once known to be missing.
        val loaded by produceState<Any?>(cache.get(key), key) {
            if (value == null) value = withContext(Dispatchers.IO) { decode(File(dir, name), width) }?.also { cache.put(key, it) } ?: Unit
        }
        val image = loaded as? ImageBitmap
        if (loaded == Unit) return@BoxWithConstraints
        if (image == null) {
            Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        } else {
            Image(
                image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxHeight)
                        .aspectRatio(image.width.toFloat() / image.height, matchHeightConstraintsFirst = false),
            )
        }
    }
}

private fun decode(
    file: File,
    width: Int,
): ImageBitmap? {
    if (!file.exists()) return null
    return try {
        ImageDecoder
            .decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                if (info.size.width > width) {
                    decoder.setTargetSize(width, (info.size.height.toLong() * width / info.size.width).toInt().coerceAtLeast(1))
                }
            }.asImageBitmap()
    } catch (_: IOException) {
        null
    }
}
