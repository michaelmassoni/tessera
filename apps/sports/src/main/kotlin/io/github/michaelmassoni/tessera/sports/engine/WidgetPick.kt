package io.github.michaelmassoni.tessera.sports.engine

/** Which game the widget shows. */
object WidgetPick {
    /**
     * A followed team's live game; else its next game in the coming week; else its latest result
     * from the last three days. Null when there's none.
     */
    fun game(
        games: List<Game>,
        teams: Set<String>,
        now: Long,
    ): Game? {
        val mine = games.filter { it.involves(teams) }
        return mine.firstOrNull { it.state == GameState.Live }
            ?: mine.filter { it.state == GameState.Scheduled && it.start >= now - HOUR && it.start <= now + WEEK }.minByOrNull { it.start }
            ?: mine.filter { it.state == GameState.Final && it.start >= now - 3 * DAY }.maxByOrNull { it.start }
    }

    /**
     * A followed team's live game from scores Live scores fetched at [fetchedAt], while they're
     * fresh (under [FRESH_MS] old): the widget then shows the notification's score without
     * fetching again. Null sends the widget to fetch for itself.
     */
    fun live(
        games: List<Game>,
        teams: Set<String>,
        fetchedAt: Long,
        now: Long,
    ): Game? {
        if (now < fetchedAt || now - fetchedAt >= FRESH_MS) return null
        return games.firstOrNull { it.state == GameState.Live && it.involves(teams) }
    }

    const val FRESH_MS = 60_000L

    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR
    private const val WEEK = 7 * DAY
}
