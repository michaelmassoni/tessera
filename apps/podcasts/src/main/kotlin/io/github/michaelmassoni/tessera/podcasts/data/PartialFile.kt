package io.github.michaelmassoni.tessera.podcasts.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** Which version of which file a partial download holds, kept beside it to carry on safely. */
@Serializable
data class PartialInfo(
    /** The address asked for, before redirects. */
    val url: String,
    /** The server's mark of this version, for `If-Range`: a strong ETag (quoted), or a Last-Modified date. */
    val validator: String,
    /** The whole file's length, when the server said. */
    val total: Long? = null,
)

/**
 * The unfinished download of [target]: its bytes so far in `<target>.part`, and what they are in
 * `<target>.part.json`. Bytes without a readable description can't be carried on.
 * Not a `DataFile`, as nothing here is anyone's data: whatever is lost is downloaded again.
 */
class PartialFile(
    private val target: File,
) {
    val data = File(target.path + DATA)
    private val description = File(target.path + INFO)

    val length: Long get() = data.length()

    fun info(): PartialInfo? =
        try {
            if (description.exists()) Json.decodeFromString(PartialInfo.serializer(), description.readText()) else null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null // Cut short while it was written.
        }

    /** What's here of [url], when a download of it can carry on. */
    fun resumable(url: String): PartialInfo? = info()?.takeIf { it.url == url && length > 0 && (it.total == null || length <= it.total) }

    /** How much is here, of 100; 0 when that isn't known. */
    fun percent(url: String): Int {
        val total = resumable(url)?.total ?: return 0
        return (length * 100 / total).toInt()
    }

    /** Empties the file for a new version, described by [info] (null when it couldn't be carried on). */
    fun begin(info: PartialInfo?) {
        // The old description goes first and the new one comes last, so neither ever describes other bytes.
        discard()
        data.outputStream().close()
        if (info != null) description.writeText(Json.encodeToString(PartialInfo.serializer(), info))
    }

    /** The whole file is here: gives it its real name. */
    fun finish() {
        if (!data.renameTo(target)) throw IOException("rename failed")
        description.delete()
    }

    fun discard() {
        description.delete()
        data.delete()
    }

    companion object {
        private const val DATA = ".part"
        private const val INFO = ".part.json"

        /** The start of the names of [episodeId]'s files. */
        fun baseName(episodeId: String) = episodeId.replace(':', '-')

        /** The partial files among [names]. */
        fun partials(names: List<String>): List<String> = names.filter { it.endsWith(DATA) || it.endsWith(INFO) }

        /** The partial files among [names] that no download of [queued] (episode ids) will carry on. */
        fun leftovers(
            names: List<String>,
            queued: Set<String>,
        ): List<String> {
            val kept = queued.map(::baseName).toSet()
            return partials(names).filter { it.substringBefore('.') !in kept }
        }
    }
}
