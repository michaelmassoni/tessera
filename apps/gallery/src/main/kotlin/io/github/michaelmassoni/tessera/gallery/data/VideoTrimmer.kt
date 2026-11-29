package io.github.michaelmassoni.tessera.gallery.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaItem.ClippingConfiguration
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import io.github.michaelmassoni.tessera.gallery.engine.MediaItem
import io.github.michaelmassoni.tessera.gallery.engine.VideoTrim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import androidx.media3.common.MediaItem as Media3Item

/**
 * Saves part of a video as a new video beside it (docs/gallery.md). Media3 Transformer copies the
 * frames without re-encoding where the cut allows (trim optimisation), and re-encodes only the
 * stretch up to the first key frame when it doesn't. (Trim optimisation is still marked
 * experimental in Media3; without it every trim re-encodes the whole video.)
 */
@OptIn(UnstableApi::class, ExperimentalApi::class)
class VideoTrimmer(
    context: Context,
) {
    private val context = context.applicationContext

    /** Trims [item] to [startMs]..[endMs]; the new video's URI, or null if it failed. Call on the main thread. */
    suspend fun trim(
        item: MediaItem,
        startMs: Long,
        endMs: Long,
        progress: (Float) -> Unit,
    ): Uri? {
        val out = File(context.cacheDir, "trim-${item.id}.mp4")
        out.delete()
        val clipped =
            Media3Item
                .Builder()
                .setUri(item.uri.toUri())
                .setClippingConfiguration(
                    ClippingConfiguration
                        .Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(endMs)
                        .build(),
                ).build()
        val ok =
            suspendCancellableCoroutine { done ->
                val transformer =
                    Transformer
                        .Builder(context)
                        .experimentalSetTrimOptimizationEnabled(true)
                        .addListener(
                            object : Transformer.Listener {
                                override fun onCompleted(
                                    composition: Composition,
                                    result: ExportResult,
                                ) {
                                    if (done.isActive) done.resume(true)
                                }

                                override fun onError(
                                    composition: Composition,
                                    result: ExportResult,
                                    exception: ExportException,
                                ) {
                                    if (done.isActive) done.resume(false)
                                }
                            },
                        ).build()
                transformer.start(EditedMediaItem.Builder(clipped).build(), out.path)
                // Progress, polled while it runs.
                val handler = Handler(Looper.getMainLooper())
                val holder = ProgressHolder()
                val poll =
                    object : Runnable {
                        override fun run() {
                            if (!done.isActive) return
                            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100f)
                            handler.postDelayed(this, POLL_MS)
                        }
                    }
                handler.post(poll)
                done.invokeOnCancellation {
                    handler.post { transformer.cancel() }
                }
            }
        return try {
            if (ok) withContext(Dispatchers.IO) { publish(item, out) } else null
        } finally {
            out.delete()
        }
    }

    /** Copies the trimmed file into MediaStore beside the original, dated like it so they sit together. */
    private fun publish(
        item: MediaItem,
        file: File,
    ): Uri? {
        val resolver = context.contentResolver
        val values =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, VideoTrim.copyName(item.name))
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, item.relativePath.ifEmpty { "Movies/" })
                put(MediaStore.MediaColumns.DATE_TAKEN, item.date)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { o -> file.inputStream().use { it.copyTo(o) } } ?: throw IOException("No stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (_: IOException) {
            resolver.delete(uri, null, null)
            null
        }
    }

    private companion object {
        const val POLL_MS = 200L
    }
}
