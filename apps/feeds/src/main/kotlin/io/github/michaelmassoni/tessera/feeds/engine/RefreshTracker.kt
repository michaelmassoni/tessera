package io.github.michaelmassoni.tessera.feeds.engine

/** What a refresh brought, for the article list's feedback. */
data class Refreshed(
    /** Articles on the phone after the refresh that weren't there before it. */
    val newIds: Set<String>,
    /** The person asked for it (pull to refresh, Refresh in the menu), so the list says how it went. */
    val asked: Boolean,
    /** Tells one refresh from the next, so each is shown once. */
    val at: Long,
)

/** Works out which articles a refresh brought by comparing the article ids before and after it. */
class RefreshTracker {
    private var before: Set<String>? = null
    private var asked = false

    /** A refresh is starting with [ids] on the phone. One that already started keeps its ids. */
    fun start(
        ids: Set<String>,
        asked: Boolean,
    ) {
        if (before == null) before = ids
        this.asked = this.asked || asked
    }

    /** The refresh ended with [ids] on the phone. Null when none was started. */
    fun finish(
        ids: Set<String>,
        at: Long,
    ): Refreshed? {
        val old = before ?: return null
        val result = Refreshed(ids - old, asked, at)
        before = null
        asked = false
        return result
    }

    companion object {
        /** A list whose first visible row was at most this index counts as at the top. */
        const val NEAR_TOP = 1

        /** How many of [newIds] are above the first visible row, given the list's [order]. */
        fun newAbove(
            order: List<String>,
            firstVisible: Int,
            newIds: Set<String>,
        ): Int = order.take(firstVisible).count { it in newIds }

        /**
         * Whether the list was at or near the top before the new articles came in. The list keeps its
         * place by article, so the rows above the first visible one, less the new ones, are where it was.
         */
        fun wasNearTop(
            order: List<String>,
            firstVisible: Int,
            newIds: Set<String>,
        ): Boolean = firstVisible - newAbove(order, firstVisible, newIds) <= NEAR_TOP
    }
}
