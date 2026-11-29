package io.github.michaelmassoni.tessera.notes.engine

import kotlin.math.max
import kotlin.math.roundToInt

/** Images in notes: how big they're stored, and which files no note uses. Pure, so it is unit tested. */
object Images {
    /** The longest side an image is stored at: sharp on a tablet, a few hundred KB as JPEG. */
    const val MAX_SIDE = 2048

    /** The most images picked at once. */
    const val PICK_LIMIT = 10

    /** [width] × [height] scaled down (never up) so the longer side is at most [maxSide]. */
    fun storedSize(
        width: Int,
        height: Int,
        maxSide: Int = MAX_SIDE,
    ): Pair<Int, Int> {
        val longest = max(width, height)
        if (longest <= maxSide || longest <= 0) return width to height
        val scale = maxSide.toDouble() / longest
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    /**
     * Image files no note refers to (the note was deleted, or the image removed and the change kept):
     * safe to delete. Trashed notes still count, so restoring one keeps its images.
     */
    fun unused(
        files: Collection<String>,
        notes: Collection<Note>,
    ): Set<String> {
        val used = notes.flatMapTo(HashSet()) { it.images }
        return files.filterTo(HashSet()) { it !in used }
    }
}
