package io.github.michaelmassoni.tessera.journal.ui

import java.time.LocalDate

/** A screen. [depth] is how deep it is: a deeper one slides in over the last. */
sealed interface Page {
    val depth: Int

    data object Timeline : Page {
        override val depth = 0
    }

    data object Calendar : Page {
        override val depth = 1
    }

    data class Day(
        val date: LocalDate,
    ) : Page {
        override val depth = 2
    }

    data class Photo(
        val date: LocalDate,
        val name: String,
    ) : Page {
        override val depth = 3
    }

    /** As text, for the activity's saved state. */
    fun encode(): String =
        when (this) {
            Timeline -> "timeline"
            Calendar -> "calendar"
            is Day -> "day/$date"
            is Photo -> "photo/$date/$name"
        }

    companion object {
        fun decode(text: String): Page {
            val parts = text.split('/')
            return when (parts[0]) {
                "calendar" -> Calendar
                "day" -> Day(LocalDate.parse(parts[1]))
                "photo" -> Photo(LocalDate.parse(parts[1]), parts[2])
                else -> Timeline
            }
        }

        /** [stack] with [page] on top of the pages less deep than it, so a day replaces a day. */
        fun open(
            stack: List<Page>,
            page: Page,
        ): List<Page> = stack.takeWhile { it.depth < page.depth } + page
    }
}
