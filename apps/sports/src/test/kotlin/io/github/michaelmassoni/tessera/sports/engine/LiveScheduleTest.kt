package io.github.michaelmassoni.tessera.sports.engine

import io.github.michaelmassoni.tessera.sports.engine.LiveSchedule.IDLE_MS
import io.github.michaelmassoni.tessera.sports.engine.LiveSchedule.LATE_START_MS
import io.github.michaelmassoni.tessera.sports.engine.LiveSchedule.SCREEN_OFF_INTERVAL_MS
import io.github.michaelmassoni.tessera.sports.engine.LiveSchedule.STARTING_INTERVAL_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveScheduleTest {
    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute
    private val followed = setOf("nba:14")

    private fun game(
        start: Long,
        state: GameState = GameState.Scheduled,
        home: String = "14",
    ) = Game(
        "g$start$home",
        League.NBA,
        start,
        state,
        "",
        0,
        null,
        Side(Team("nba", home, "Home", "Home", "HOM"), null, null, false),
        Side(Team("nba", "2", "Away", "Away", "AWY"), null, null, false),
        null,
        null,
    )

    @Test
    fun `a run watches only while a game is live, the screen is on and it has time`() {
        assertTrue(LiveSchedule.keepWatching(anyLive = true, screenOn = true, now = now, until = now + 1))
        assertFalse(LiveSchedule.keepWatching(anyLive = true, screenOn = false, now = now, until = now + 1))
        assertFalse(LiveSchedule.keepWatching(anyLive = false, screenOn = true, now = now, until = now + 1))
        assertFalse(LiveSchedule.keepWatching(anyLive = true, screenOn = true, now = now, until = now))
    }

    @Test
    fun `with a game live the next run comes straight away while the screen is on, in 2 minutes while it's off`() {
        assertEquals(0L, LiveSchedule.whileLive(screenOn = true))
        assertEquals(SCREEN_OFF_INTERVAL_MS, LiveSchedule.whileLive(screenOn = false))
        assertEquals(2 * minute, SCREEN_OFF_INTERVAL_MS)
    }

    @Test
    fun `between games it wakes a minute before the next followed one`() {
        assertEquals(5 * hour - minute, LiveSchedule.whileIdle(listOf(game(now + 5 * hour)), followed, now))
        // Another team's game doesn't count.
        assertEquals(IDLE_MS, LiveSchedule.whileIdle(listOf(game(now + hour, home = "99")), followed, now))
        // Nothing coming, or the next too far off: look again in 6 hours.
        assertEquals(IDLE_MS, LiveSchedule.whileIdle(emptyList(), followed, now))
        assertEquals(IDLE_MS, LiveSchedule.whileIdle(listOf(game(now + 30 * hour)), followed, now))
    }

    @Test
    fun `a game about to start, or late, is checked every minute instead of sleeping for hours`() {
        // In under a minute: never a delay of zero or less (that would loop).
        assertEquals(STARTING_INTERVAL_MS, LiveSchedule.whileIdle(listOf(game(now + 30_000)), followed, now))
        // Past its start time but still scheduled: tip-off is late.
        assertEquals(STARTING_INTERVAL_MS, LiveSchedule.whileIdle(listOf(game(now - 10 * minute)), followed, now))
        // Long past (postponed without saying so): stop waiting for it.
        assertEquals(IDLE_MS, LiveSchedule.whileIdle(listOf(game(now - LATE_START_MS)), followed, now))
        // A finished game doesn't keep it checking.
        assertEquals(IDLE_MS, LiveSchedule.whileIdle(listOf(game(now - hour, GameState.Final)), followed, now))
    }

    @Test
    fun `everything is fetched between games and every 10 minutes during them`() {
        assertTrue(LiveSchedule.fullFetch(emptySet(), lastFull = now, now = now))
        assertFalse(LiveSchedule.fullFetch(setOf("nba"), lastFull = now - 9 * minute, now = now))
        assertTrue(LiveSchedule.fullFetch(setOf("nba"), lastFull = now - 10 * minute, now = now))
        // A clock set back.
        assertTrue(LiveSchedule.fullFetch(setOf("nba"), lastFull = now + hour, now = now))
    }

    @Test
    fun `offline it tries again soon while a score is showing`() {
        assertEquals(minute, LiveSchedule.offline(scoreShowing = true))
        assertEquals(15 * minute, LiveSchedule.offline(scoreShowing = false))
    }

    @Test
    fun `waking checks at most once every 20 seconds`() {
        val gate = RefreshGate(LiveSchedule.WAKE_MIN_GAP_MS)
        assertTrue(gate.tryAcquire(now))
        // Screen on, then unlock a moment later: one check.
        assertFalse(gate.tryAcquire(now + 2_000))
        assertFalse(gate.tryAcquire(now + 19_999))
        assertTrue(gate.tryAcquire(now + 20_000))
    }

    @Test
    fun `a check that just ran makes a wake skip`() {
        val gate = RefreshGate(20_000)
        gate.mark(now)
        assertFalse(gate.tryAcquire(now + 5_000))
        assertTrue(gate.tryAcquire(now + 25_000))
        // An older check doesn't move it back.
        gate.mark(now)
        assertFalse(gate.tryAcquire(now + 30_000))
    }

    @Test
    fun `a clock set back doesn't block waking`() {
        val gate = RefreshGate(20_000)
        assertTrue(gate.tryAcquire(now))
        assertTrue(gate.tryAcquire(now - hour))
    }

    @Test
    fun `the service checks every 15 seconds with the screen on and every minute with it off`() {
        assertEquals(15_000L, LiveSchedule.serviceInterval(screenOn = true))
        assertEquals(60_000L, LiveSchedule.serviceInterval(screenOn = false))
    }

    @Test
    fun `the service keeps the same game's notification in the foreground while it's live`() {
        assertEquals("b", LiveSchedule.foreground("b", listOf("a", "b")))
        assertEquals("a", LiveSchedule.foreground("c", listOf("a", "b")))
        assertEquals("a", LiveSchedule.foreground(null, listOf("a", "b")))
        assertEquals(null, LiveSchedule.foreground("a", emptyList<String>()))
    }
}
