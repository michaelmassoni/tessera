package io.github.michaelmassoni.tessera.phone.engine

import java.text.Normalizer

/** Home's filter chips, one at a time. */
enum class RecentFilter { All, Missed, Contacts, NonSpam, Spam }

/** Recent calls narrowed by a search and a filter chip (docs/phone.md, Tabs). */
object RecentsFilter {
    fun isMissed(type: CallType) = type == CallType.Missed || type == CallType.Rejected

    /**
     * Keeps groups whose name contains [query] (ignoring case and accents) or whose number
     * contains its digits (two or more), and that [filter] lets through: missed and declined
     * calls, saved numbers (a name), or numbers [isSpam] reports (or doesn't). A contact is never
     * spam. Parts left empty are dropped.
     */
    fun <K> filter(
        sections: List<Pair<K, List<CallGroup>>>,
        query: String,
        filter: RecentFilter,
        isSpam: (String) -> Boolean = { false },
    ): List<Pair<K, List<CallGroup>>> {
        val q = fold(query.trim())
        val digits = query.filter(Char::isDigit)
        if (q.isEmpty() && filter == RecentFilter.All) return sections
        return sections.mapNotNull { (key, groups) ->
            val kept =
                groups.filter { g ->
                    val c = g.latest
                    val spam by lazy { c.name == null && isSpam(c.number) }
                    val passes =
                        when (filter) {
                            RecentFilter.All -> true
                            RecentFilter.Missed -> isMissed(c.type)
                            RecentFilter.Contacts -> c.name != null
                            RecentFilter.NonSpam -> !spam
                            RecentFilter.Spam -> spam
                        }
                    passes &&
                        (
                            q.isEmpty() ||
                                c.name?.let { fold(it).contains(q) } == true ||
                                (digits.length >= 2 && c.number.filter(Char::isDigit).contains(digits))
                        )
                }
            if (kept.isEmpty()) null else key to kept
        }
    }

    private fun fold(s: String) =
        Normalizer
            .normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
}
