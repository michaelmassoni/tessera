package io.github.michaelmassoni.tessera.gallery.engine

/** Trimming a video to the part between a start and an end. Pure, so it is unit tested. */
object VideoTrim {
    /** The shortest a trimmed video can be. */
    const val MIN_MS = 1_000L

    /**
     * [start] and [end] kept inside the video and at least [MIN_MS] apart; a video shorter than
     * that is kept whole.
     */
    fun clamp(
        start: Long,
        end: Long,
        duration: Long,
    ): Pair<Long, Long> {
        if (duration <= MIN_MS) return 0L to duration.coerceAtLeast(0)
        val s = start.coerceIn(0, duration - MIN_MS)
        return s to end.coerceIn(s + MIN_MS, duration)
    }

    /** Whether the range leaves anything out. */
    fun changes(
        start: Long,
        end: Long,
        duration: Long,
    ): Boolean = start > 0 || end < duration

    /** "VID_1234.mp4" → "VID_1234-trimmed.mp4". MediaStore adds " (1)" if it's taken. */
    fun copyName(original: String): String = "${original.substringBeforeLast('.').ifEmpty { "Video" }}-trimmed.mp4"
}
