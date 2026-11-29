package io.github.michaelmassoni.tessera.gallery.engine

/**
 * Motion photos: a JPEG with a short MP4 appended after the image (Pixel "Top Shot"/motion, and
 * Samsung). Where the video starts is found from the photo's XMP or, for older Samsung files, a
 * marker before the video. Pure, so it is unit tested.
 */
object MotionPhoto {
    /** How much of the start of a file is read to find its XMP (it sits near the top, in APP1). */
    const val HEAD_BYTES = 256 * 1024

    private val xmp = Regex("<x:xmpmeta[\\s\\S]*?</x:xmpmeta>")

    // Current format (Android motion photo 1.0): a container directory whose MotionPhoto item has a length.
    private val itemTag = Regex("<Container:Item\\b[^>]*?>", RegexOption.IGNORE_CASE)
    private val semantic = Regex("Item:Semantic\\s*=\\s*\"([^\"]*)\"")
    private val length = Regex("Item:Length\\s*=\\s*\"(\\d+)\"")
    private val padding = Regex("Item:Padding\\s*=\\s*\"(\\d+)\"")

    // Older Pixel format: the video's distance from the end of the file.
    private val microVideo = Regex("GCamera:MicroVideo\\s*=\\s*\"1\"|<GCamera:MicroVideo>\\s*1\\s*<")
    private val microOffset = Regex("GCamera:MicroVideoOffset\\s*=\\s*\"(\\d+)\"|<GCamera:MicroVideoOffset>\\s*(\\d+)\\s*<")

    /** Samsung's marker; the MP4 starts right after it. */
    val SAMSUNG_MARKER = "MotionPhoto_Data".toByteArray(Charsets.US_ASCII)

    /** The XMP packet in the first bytes of a file, if any. */
    fun xmp(head: ByteArray): String? = xmp.find(String(head, Charsets.ISO_8859_1))?.value

    /**
     * Where the video starts, from the photo's [xmp] and the file's [size]: an offset into the
     * file, or null if the XMP doesn't describe a motion photo.
     */
    fun videoStart(
        xmp: String,
        size: Long,
    ): Long? {
        // Items after the primary image follow it in order: the video's offset from the end is its
        // length plus everything stored after it.
        val items = itemTag.findAll(xmp).map { it.value }.toList()
        val video = items.indexOfFirst { semantic.find(it)?.groupValues?.get(1) == "MotionPhoto" }
        if (video >= 0) {
            val fromEnd =
                items.drop(video).sumOf { item ->
                    (
                        length
                            .find(item)
                            ?.groupValues
                            ?.get(1)
                            ?.toLongOrNull() ?: 0
                    ) +
                        (
                            padding
                                .find(item)
                                ?.groupValues
                                ?.get(1)
                                ?.toLongOrNull() ?: 0
                        )
                } - (
                    padding
                        .find(items[video])
                        ?.groupValues
                        ?.get(1)
                        ?.toLongOrNull() ?: 0
                )
            return checked(size - fromEnd, size)
        }
        if (microVideo.containsMatchIn(xmp)) {
            val offset =
                microOffset
                    .find(xmp)
                    ?.groupValues
                    ?.drop(1)
                    ?.firstOrNull { it.isNotEmpty() }
                    ?.toLongOrNull() ?: return null
            return checked(size - offset, size)
        }
        return null
    }

    /**
     * Where the video starts in a Samsung motion photo: just after the last [SAMSUNG_MARKER] in
     * [bytes], which were read from [at] in the file. Null without one.
     */
    fun samsungVideoStart(
        bytes: ByteArray,
        at: Long,
    ): Long? {
        var found = -1
        outer@ for (i in bytes.size - SAMSUNG_MARKER.size downTo 0) {
            for (j in SAMSUNG_MARKER.indices) if (bytes[i + j] != SAMSUNG_MARKER[j]) continue@outer
            found = i
            break
        }
        return if (found < 0) null else at + found + SAMSUNG_MARKER.size
    }

    /** A start inside the file, leaving room for a video. */
    private fun checked(
        start: Long,
        size: Long,
    ): Long? = start.takeIf { it in 1 until size }
}
