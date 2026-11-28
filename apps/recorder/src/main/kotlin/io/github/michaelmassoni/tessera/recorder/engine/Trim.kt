package io.github.michaelmassoni.tessera.recorder.engine

/** Trimming a recording to the part between a start and an end. Pure, so it is unit tested. */
object Trim {
    /** The shortest a trimmed recording can be. */
    const val MIN_MS = 1_000L

    /**
     * [start] and [end] kept inside the recording and at least [MIN_MS] apart (moving whichever
     * the other doesn't need); a recording shorter than that is kept whole.
     */
    fun clamp(
        start: Long,
        end: Long,
        duration: Long,
    ): Pair<Long, Long> {
        if (duration <= MIN_MS) return 0L to duration.coerceAtLeast(0)
        val s = start.coerceIn(0, duration - MIN_MS)
        val e = end.coerceIn(s + MIN_MS, duration)
        return s to e
    }

    /** Whether the trim changes anything (both ends at the recording's ends doesn't). */
    fun changes(
        start: Long,
        end: Long,
        duration: Long,
    ): Boolean = start > 0 || end < duration

    /**
     * Whether an audio frame starting at [timeUs] is kept. A frame is kept when it starts inside
     * the range, so the cut lands within one frame (about 23 ms for AAC) of where it was asked.
     */
    fun keeps(
        timeUs: Long,
        startMs: Long,
        endMs: Long,
    ): Boolean = timeUs >= startMs * 1000 && timeUs < endMs * 1000

    /** The waveform of the kept part, so the trimmed recording draws without decoding it. */
    fun waveform(
        waveform: Waveform,
        startMs: Long,
        endMs: Long,
    ): Waveform {
        val from = (startMs / Waveform.STEP_MS).toInt().coerceIn(0, waveform.size)
        val to = ((endMs + Waveform.STEP_MS - 1) / Waveform.STEP_MS).toInt().coerceIn(from, waveform.size)
        return Waveform(waveform.levels.copyOfRange(from, to))
    }
}
