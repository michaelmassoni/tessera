package io.github.michaelmassoni.tessera.sports.engine

/**
 * When the live score checks ESPN (docs/sports.md, Refreshing). A score is worth checking when
 * someone can see it: every [LIVE_INTERVAL_MS] while the screen is on and right away when the
 * phone wakes ([RefreshGate]). With the screen off: every [SERVICE_SCREEN_OFF_MS] from the
 * foreground service, or every [SCREEN_OFF_INTERVAL_MS] from WorkManager when Android won't let
 * the service start. Between games: a minute before the next one, then every minute until it has started.
 */
object LiveSchedule {
    /**
     * How often a live game is checked while the screen is on. ESPN's scoreboards are cached for
     * up to about 10 s, so checking more often wouldn't bring news sooner.
     */
    const val LIVE_INTERVAL_MS = 15_000L

    /** How often a live game is checked while the screen is off: a short run each time. */
    const val SCREEN_OFF_INTERVAL_MS = 2 * 60_000L

    /** How often the foreground service checks a live game while the screen is off. */
    const val SERVICE_SCREEN_OFF_MS = 60_000L

    /**
     * While the service watches, WorkManager still runs this often: it restarts the watch if
     * Android stopped the service (a run that finds it running only books the next one).
     */
    const val BACKSTOP_MS = 15 * 60_000L

    /** How long one run keeps watching (WorkManager stops a run after 10 minutes). */
    const val RUN_MS = 9 * 60_000L

    /** Waking the phone checks at most this often (screen on and unlock come together). */
    const val WAKE_MIN_GAP_MS = 20_000L

    /** How often a game past its start time, but not yet under way, is checked. */
    const val STARTING_INTERVAL_MS = 60_000L

    /** How long after its scheduled start a game that hasn't begun is still waited for. */
    const val LATE_START_MS = 3 * 60 * 60_000L

    /** With no followed game coming up, look again after this. */
    const val IDLE_MS = 6 * 60 * 60_000L

    /** While games are live, every followed league and team is fetched this often (a new game starting). */
    const val FULL_FETCH_MS = 10 * 60_000L

    /** After a failed fetch: soon while a score is showing, otherwise in a while. */
    const val OFFLINE_LIVE_MS = 60_000L
    const val OFFLINE_IDLE_MS = 15 * 60_000L

    /** Whether a run keeps watching: something is live, the screen is on and the run has time left. */
    fun keepWatching(
        anyLive: Boolean,
        screenOn: Boolean,
        now: Long,
        until: Long,
    ): Boolean = anyLive && screenOn && now < until

    /** After a run with games live: hand over straight away while the screen is on, else check in a while. */
    fun whileLive(screenOn: Boolean): Long = if (screenOn) 0 else SCREEN_OFF_INTERVAL_MS

    /**
     * With nothing live: how long until the next check. A followed game past its start that hasn't
     * begun (they often start late) is checked every minute; the next one is checked a minute
     * before it starts (but not sooner than a minute from now); with none, after [IDLE_MS].
     */
    fun whileIdle(
        mine: List<Game>,
        followed: Set<String>,
        now: Long,
    ): Long {
        val waiting = mine.filter { it.state == GameState.Scheduled && it.involves(followed) }
        if (waiting.any { it.start <= now && now - it.start < LATE_START_MS }) return STARTING_INTERVAL_MS
        val next = waiting.filter { it.start > now }.minOfOrNull { it.start } ?: return IDLE_MS
        return (next - now - STARTING_INTERVAL_MS).coerceIn(STARTING_INTERVAL_MS, IDLE_MS)
    }

    /** The foreground service's wait before its next check. */
    fun serviceInterval(screenOn: Boolean): Long = if (screenOn) LIVE_INTERVAL_MS else SERVICE_SCREEN_OFF_MS

    /**
     * Which live game's notification the service keeps in the foreground: the one it has while
     * that game is still live (so it doesn't jump around), else the first; null once none is live.
     */
    fun <T> foreground(
        current: T?,
        live: List<T>,
    ): T? = current?.takeIf { it in live } ?: live.firstOrNull()

    /** Whether this check fetches everything followed, or only the live games' scoreboards. */
    fun fullFetch(
        liveLeagues: Set<String>,
        lastFull: Long,
        now: Long,
    ): Boolean = liveLeagues.isEmpty() || now - lastFull >= FULL_FETCH_MS || now < lastFull

    /** How long to wait after a failed fetch. */
    fun offline(scoreShowing: Boolean): Long = if (scoreShowing) OFFLINE_LIVE_MS else OFFLINE_IDLE_MS
}

/**
 * A debounce for refreshes: [tryAcquire] says yes at most once every [minGapMs], counting any
 * refresh recorded with [mark]. Waking the phone sends the screen-on and unlock broadcasts a
 * moment apart, and a check that has just run makes another pointless.
 */
class RefreshGate(
    private val minGapMs: Long,
) {
    private var last: Long? = null

    /** True (and recorded) when the last refresh was at least [minGapMs] ago; false to skip. */
    @Synchronized
    fun tryAcquire(now: Long): Boolean {
        val previous = last
        // A clock set back counts as long enough ago.
        if (previous != null && now >= previous && now - previous < minGapMs) return false
        last = now
        return true
    }

    /** A refresh happened at [now] (from anywhere). */
    @Synchronized
    fun mark(now: Long) {
        last = maxOf(last ?: now, now)
    }
}
