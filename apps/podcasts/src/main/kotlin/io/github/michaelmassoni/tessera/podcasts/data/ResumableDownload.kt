package io.github.michaelmassoni.tessera.podcasts.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream

/**
 * Downloads a file, carrying on from what a [PartialFile] already holds when the server confirms
 * it still has the same version (docs/podcasts.md, Downloads). Otherwise it starts again, so bytes
 * of two versions never end up in one file.
 */
class ResumableDownload(
    private val client: OkHttpClient,
    private val append: (File) -> OutputStream = { FileOutputStream(it, true) },
) {
    /** Writing failed, most likely because the storage is full. */
    private class WriteException(
        cause: IOException,
    ) : IOException(cause)

    /**
     * Returns once [partial] holds all of [url]; its caller then calls [PartialFile.finish]. Blocks
     * its thread: call from [Dispatchers.IO]. [onProgress] gets each new percentage, if the length is known.
     * @throws IOException when interrupted. What arrived stays in [partial] if it can be carried on.
     */
    suspend fun fetch(
        url: String,
        partial: PartialFile,
        onProgress: suspend (Int) -> Unit = {},
    ) {
        val saved = partial.resumable(url)
        if (saved != null && partial.length == saved.total) return onProgress(100)
        var complete = false
        try {
            complete = saved != null && request(url, partial, saved, onProgress)
            if (!complete) {
                val _ = request(url, partial, null, onProgress)
                complete = true
            }
        } catch (e: WriteException) {
            partial.discard()
            throw e
        } finally {
            if (!complete && partial.info() == null) partial.discard()
        }
    }

    /**
     * Asks for the rest of [saved], or for the whole file if that's null.
     * @return false if the server won't carry on from here, so the whole file has to be asked for.
     */
    private suspend fun request(
        url: String,
        partial: PartialFile,
        saved: PartialInfo?,
        onProgress: suspend (Int) -> Unit,
    ): Boolean =
        coroutineScope {
            val from = if (saved != null) partial.length else 0
            val request =
                Request
                    .Builder()
                    .url(url)
                    // Asked for as it is, so the positions of its bytes are the file's.
                    .header("Accept-Encoding", "identity")
                    .apply {
                        if (saved != null) {
                            header("Range", "bytes=$from-")
                            header("If-Range", saved.validator)
                        }
                    }.build()
            val call = client.newCall(request)
            // Reading blocks for up to a minute when the network has gone: cancelling ends it at once.
            var over = false
            val watcher =
                launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        if (!over) call.cancel()
                    }
                }
            try {
                call.execute().use { receive(it, url, partial, saved, from, onProgress) }
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                throw e
            } finally {
                over = true
                watcher.cancel()
            }
        }

    private suspend fun receive(
        response: Response,
        url: String,
        partial: PartialFile,
        saved: PartialInfo?,
        from: Long,
        onProgress: suspend (Int) -> Unit,
    ): Boolean {
        if (saved != null && response.code == 206) {
            val total = continues(response, saved, from) ?: return false
            save(response.body.byteStream(), partial, from, total, onProgress)
            return true
        }
        if (saved != null && response.code == 416) return false
        // Anything else but the whole file is a failure, and what's here can wait for the next try.
        if (response.code != 200) throw IOException("HTTP ${response.code}")
        val zipped = response.header("Content-Encoding").equals("gzip", ignoreCase = true)
        val total = response.body.contentLength().takeIf { it > 0 && !zipped }
        partial.begin(if (zipped) null else response.validator()?.let { PartialInfo(url, it, total) })
        val body = response.body.byteStream()
        save(if (zipped) GZIPInputStream(body) else body, partial, 0, total, onProgress)
        return true
    }

    /** The whole file's length, if [response] is exactly the rest of [saved] from byte [from]; otherwise null. */
    private fun continues(
        response: Response,
        saved: PartialInfo,
        from: Long,
    ): Long? {
        if (saved.validator != response.header("ETag") && saved.validator != response.header("Last-Modified")) return null
        val encoding = response.header("Content-Encoding")
        if (encoding != null && !encoding.equals("identity", ignoreCase = true)) return null
        val range = RANGE.matchEntire(response.header("Content-Range").orEmpty().trim()) ?: return null
        val (first, last, total) = range.destructured.toList().map { it.toLongOrNull() ?: return null }
        return total.takeIf { first == from && last == total - 1 && (saved.total == null || saved.total == total) }
    }

    private suspend fun save(
        input: InputStream,
        partial: PartialFile,
        from: Long,
        total: Long?,
        onProgress: suspend (Int) -> Unit,
    ) {
        var done = from
        var shown = -1
        val output = writing { append(partial.data) }
        try {
            val buffer = ByteArray(BUFFER)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                writing { output.write(buffer, 0, n) }
                done += n
                val percent = if (total != null) (done * 100 / total).toInt() else continue
                if (percent != shown) {
                    shown = percent
                    onProgress(percent)
                }
            }
        } finally {
            writing { output.close() }
        }
        if (total != null && done != total) throw IOException("Got $done bytes of $total")
    }

    private inline fun <T> writing(block: () -> T): T =
        try {
            block()
        } catch (e: IOException) {
            throw WriteException(e)
        }

    /** What tells this version of the file from another, if the server says: never a weak mark, which can be the same for two. */
    private fun Response.validator(): String? {
        header("ETag")?.takeIf { it.startsWith('"') }?.let { return it }
        // Dates count seconds: a file changed just now could change again within the same one.
        val modified = headers.getDate("Last-Modified") ?: return null
        val sent = headers.getDate("Date") ?: return null
        return header("Last-Modified")?.takeIf { sent.time - modified.time >= SETTLED_MS }
    }

    private companion object {
        const val BUFFER = 64 * 1024
        const val SETTLED_MS = 60_000L
        val RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
    }
}
