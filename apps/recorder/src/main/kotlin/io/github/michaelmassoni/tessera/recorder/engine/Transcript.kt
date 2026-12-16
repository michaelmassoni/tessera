package io.github.michaelmassoni.tessera.recorder.engine

/** A stretch of speech: its start and end in the recording, and what was said. */
data class Segment(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * A recording's transcript (docs/recorder.md, "Transcription"). Stored as one segment a line:
 * start ms, end ms and the text, tab-separated, the same lines whisper_jni.cpp returns.
 */
data class Transcript(
    val segments: List<Segment>,
) {
    fun encode(): String = segments.joinToString("") { "${it.startMs}\t${it.endMs}\t${oneLine(it.text)}\n" }

    /** Plain text, a new paragraph after each pause longer than [PARAGRAPH_PAUSE_MS]. */
    fun text(): String {
        val out = StringBuilder()
        var lastEnd: Long? = null
        for (s in segments) {
            val text = s.text.trim()
            if (text.isEmpty()) continue
            when {
                lastEnd == null -> Unit
                s.startMs - lastEnd > PARAGRAPH_PAUSE_MS -> out.append("\n\n")
                else -> out.append(' ')
            }
            out.append(text)
            lastEnd = s.endMs
        }
        return out.toString()
    }

    /**
     * Without what Whisper writes for sounds rather than speech ("[BLANK_AUDIO]", "(music)",
     * "*laughs*") and empty segments.
     */
    fun cleaned(): Transcript = Transcript(segments.filter { s -> s.text.isNotBlank() && !NOT_SPEECH.matches(s.text.trim()) })

    /**
     * The words, where each starts in [joined], and the search keys of all of them joined by
     * spaces: built once, as the list searches on every key typed.
     */
    private val index: Triple<List<String>, IntArray, String> by lazy {
        val words = text().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val joined = StringBuilder()
        val starts = IntArray(words.size)
        words.forEachIndexed { i, w ->
            if (i > 0) joined.append(' ')
            starts[i] = joined.length
            joined.append(searchKey(w))
        }
        Triple(words, starts, joined.toString())
    }

    /** Whether nothing was said. */
    val isEmpty: Boolean get() = segments.none { it.text.isNotBlank() }

    /** The segment playing at [positionMs]: the last one that has started. */
    fun indexAt(positionMs: Long): Int = segments.indexOfLast { it.startMs <= positionMs }

    /**
     * The words around the first match of [query] (case and accents ignored), for the list's
     * search: about [WORDS_AROUND] words either side, with "…" where it was cut. Null if no match.
     */
    fun snippet(query: String): String? {
        val q = searchKey(query.trim())
        if (q.isEmpty()) return null
        val (words, starts, joined) = index
        val at = joined.indexOf(q)
        if (at < 0) return null
        val first = starts.indexOfLast { it <= at }
        val from = (first - WORDS_AROUND).coerceAtLeast(0)
        val to = (first + WORDS_AROUND + 1).coerceAtMost(words.size)
        val body = words.subList(from, to).joinToString(" ")
        return (if (from > 0) "…" else "") + body + (if (to < words.size) "…" else "")
    }

    /**
     * The transcript of the part kept by a trim to [startMs]..[endMs], with times from the new
     * start. A segment straddling a cut is kept, clipped to it.
     */
    fun trim(
        startMs: Long,
        endMs: Long,
    ): Transcript =
        Transcript(
            segments
                .filter { it.endMs > startMs && it.startMs < endMs }
                .map {
                    it.copy(
                        startMs = it.startMs.coerceAtLeast(startMs) - startMs,
                        endMs = it.endMs.coerceAtMost(endMs) - startMs,
                    )
                },
        )

    companion object {
        const val PARAGRAPH_PAUSE_MS = 1_500L
        private const val WORDS_AROUND = 6
        private val NOT_SPEECH = Regex("""\[[^\]]*]|\([^)]*\)|\*[^*]*\*""")

        /** Reads [encode]'s lines; a line that doesn't parse is skipped. */
        fun decode(text: String): Transcript =
            Transcript(
                text
                    .lineSequence()
                    .mapNotNull { line ->
                        val parts = line.split('\t', limit = 3)
                        if (parts.size < 3) return@mapNotNull null
                        val start = parts[0].toLongOrNull() ?: return@mapNotNull null
                        val end = parts[1].toLongOrNull() ?: return@mapNotNull null
                        Segment(start, end.coerceAtLeast(start), parts[2])
                    }.toList(),
            )

        /** Lower case without accents, so "cafe" finds "Café". */
        fun searchKey(text: String): String =
            java.text.Normalizer
                .normalize(text, java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
                .lowercase(java.util.Locale.ROOT)

        private fun oneLine(text: String) = text.replace(Regex("[\\t\\r\\n]"), " ")
    }
}
