package io.github.michaelmassoni.tessera.journal.engine

import java.time.LocalDate

/** How a day was, from worst to best. Files keep [value], so the names can change. */
enum class Mood(
    val value: Int,
) {
    Awful(1),
    Bad(2),
    Okay(3),
    Good(4),
    Great(5),
    ;

    companion object {
        fun of(value: Int?): Mood? = entries.firstOrNull { it.value == value }
    }
}

/** The page of one day. A date never has more than one. */
data class Entry(
    val date: LocalDate,
    val text: String = "",
    val mood: Mood? = null,
    /** File names of the day's photos, in the order added. */
    val photos: List<String> = emptyList(),
    val created: Long = 0,
    val modified: Long = 0,
) {
    /** Nothing on it, so it isn't kept. */
    val isEmpty: Boolean get() = text.isBlank() && mood == null && photos.isEmpty()
}
