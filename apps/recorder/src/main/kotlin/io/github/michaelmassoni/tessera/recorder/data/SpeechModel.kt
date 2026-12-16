package io.github.michaelmassoni.tessera.recorder.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The speech model transcription uses (docs/recorder.md, "Turning it on"): Whisper base.en,
 * quantised to 5 bits, downloaded once from a pinned Hugging Face revision and checked against
 * its SHA-256. This download is Recorder's only network use.
 */
class SpeechModel(
    context: Context,
) {
    private val dir = File(context.filesDir, "models")
    val file = File(dir, FILE_NAME)
    private val partial = File(dir, "$FILE_NAME.part")

    val installed: Boolean get() = file.length() == SIZE

    fun remove() {
        file.delete()
        partial.delete()
    }

    enum class Result { Done, Failed, Cancelled }

    /**
     * Downloads the model, carrying on from a partial download, and reports [progress] (0..100).
     * The file only takes its final name once its checksum matches.
     */
    fun download(
        cancelled: () -> Boolean,
        progress: (Int) -> Unit,
    ): Result {
        if (installed) return Result.Done
        dir.mkdirs()
        if (partial.length() > SIZE) partial.delete()
        var connection: HttpURLConnection? = null
        try {
            var have = partial.length()
            if (have < SIZE) {
                connection = (URL(URL).openConnection() as HttpURLConnection)
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
                val code = connection.responseCode
                // A server that ignores the range sends the whole file again.
                if (code == HttpURLConnection.HTTP_OK) {
                    have = 0
                } else if (code != HttpURLConnection.HTTP_PARTIAL) {
                    return Result.Failed
                }
                connection.inputStream.use { input ->
                    FileOutputStream(partial, have > 0).use { out ->
                        val buffer = ByteArray(BUFFER)
                        var lastPercent = -1
                        while (true) {
                            if (cancelled()) return Result.Cancelled
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            have += n
                            val percent = (have * 100 / SIZE).toInt().coerceAtMost(99)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                progress(percent)
                            }
                        }
                    }
                }
            }
            if (partial.length() != SIZE || sha256(partial) != SHA256) {
                partial.delete()
                return Result.Failed
            }
            if (!partial.renameTo(file)) return Result.Failed
            progress(100)
            return Result.Done
        } catch (_: Exception) {
            return Result.Failed
        } finally {
            connection?.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val FILE_NAME = "ggml-base.en-q5_1.bin"
        const val SIZE = 59_721_011L

        /** The download size in MB, for the prompt. */
        const val SIZE_MB = 57
        private const val SHA256 = "4baf70dd0d7c4247ba2b81fafd9c01005ac77c2f9ef064e00dcf195d0e2fdd2f"

        /** whisper.cpp's model repository at a fixed revision, so the file can't change under us. */
        private const val URL =
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/$FILE_NAME"
        private const val TIMEOUT_MS = 30_000
        private const val BUFFER = 64 * 1024
    }
}
