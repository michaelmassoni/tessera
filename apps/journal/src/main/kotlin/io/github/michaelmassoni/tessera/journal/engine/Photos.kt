package io.github.michaelmassoni.tessera.journal.engine

import kotlin.math.max
import kotlin.math.roundToInt

/** Photos on a page: how big they're stored and what their files may be called. */
object Photos {
    /** The longest side a photo is stored at: sharp on a tablet, a few hundred KB as JPEG. */
    const val MAX_SIDE = 2048

    /** The most photos picked at once. */
    const val PICK_LIMIT = 10

    /** [width] × [height] scaled down (never up) so the longer side is at most [MAX_SIDE]. */
    fun storedSize(
        width: Int,
        height: Int,
    ): Pair<Int, Int> {
        val longest = max(width, height)
        if (longest <= MAX_SIDE) return width to height
        val scale = MAX_SIDE.toDouble() / longest
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    /** A plain file name of a picture: nothing from a backup or an import may lead out of its folder. */
    fun isName(name: String): Boolean = NAME.matches(name)

    private val NAME = Regex("[A-Za-z0-9_-]+\\.(jpg|jpeg|png)")
}
