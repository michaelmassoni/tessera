package io.github.michaelmassoni.tessera.journal.engine

import java.time.LocalDate

/** The page of one day. A date never has more than one. */
data class Entry(
    val date: LocalDate,
    val text: String = "",
    /** File names of the day's photos, in the order added. */
    val photos: List<String> = emptyList(),
    val created: Long = 0,
    val modified: Long = 0,
) {
    /** Nothing on it, so it isn't kept. */
    val isEmpty: Boolean get() = text.isBlank() && photos.isEmpty()
}

/**
 * Moods, which pages could have until 0.3.0. A day with nothing but a mood keeps it as its text, so the
 * day isn't lost and still counts for the streak. Beside text or photos it's left out.
 */
object OldMood {
    private val NAMES = listOf("Awful", "Bad", "Okay", "Good", "Great")

    /** [entry] with the mood a page file kept as a number from 1 to 5. */
    fun keep(
        entry: Entry,
        value: Int?,
    ): Entry = keep(entry, value?.let { NAMES.getOrNull(it - 1) })

    /** [entry] with the mood an exported page named. */
    fun keep(
        entry: Entry,
        name: String?,
    ): Entry {
        val known = NAMES.firstOrNull { it.equals(name, ignoreCase = true) }
        return if (known != null && entry.isEmpty) entry.copy(text = "Mood: $known") else entry
    }
}
