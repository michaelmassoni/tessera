package io.github.michaelmassoni.tessera.core.design

/**
 * Tells a field's own typing, coming back as its value, from a change made outside it. The value comes back
 * a frame or more after the typing, so during fast typing it's older than what's in the field: taking it for
 * an outside change would undo the letters typed since. Pure, so it's unit tested.
 */
internal class TypedText(
    initial: String,
) {
    /** What was reported and may still come back, oldest first; the first one is the value now. */
    private val reported = ArrayDeque(listOf(initial))

    /** The field's text is now [text]. Returns whether that's news to report. */
    fun typed(text: String): Boolean {
        if (text == reported.last()) return false
        reported += text
        return true
    }

    /** The value is now [value]. Returns whether the field should take it, as it wasn't typed there. */
    fun isFromOutside(value: String): Boolean {
        val at = reported.lastIndexOf(value)
        if (at < 0) {
            reported.clear()
            reported += value
            return true
        }
        repeat(at) { reported.removeFirst() }
        return false
    }
}
