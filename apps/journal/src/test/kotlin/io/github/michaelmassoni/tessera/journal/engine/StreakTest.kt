package io.github.michaelmassoni.tessera.journal.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class StreakTest {
    private val today = LocalDate.of(2026, 12, 24)

    /** One character a day, today last: x is written, a dot isn't. */
    private fun dates(days: String) = days.mapIndexedNotNull { i, c -> today.minusDays(days.length - 1L - i).takeIf { c == 'x' } }

    private fun streak(days: String) = Streak.of(dates(days), today)

    @Test
    fun `an empty journal has no streak`() = assertEquals(Streak(), streak("..."))

    @Test
    fun `the first page starts one`() = assertEquals(Streak(1, 1, writtenToday = true), streak("x"))

    @Test
    fun `today isn't missed until it's over`() {
        assertEquals(Streak(3, 3), streak("xxx."))
        assertEquals(4, streak("xxxx").current)
    }

    @Test
    fun `one missed day is forgiven, and isn't counted`() {
        assertEquals(6, streak("xxx.xxx").current)
        assertEquals(3, streak("xxx..").current)
    }

    @Test
    fun `two missed days in a row end it`() {
        assertEquals(Streak(0, 3), streak("xxx..."))
        assertEquals(Streak(1, 3, writtenToday = true), streak("xxx..x"))
    }

    @Test
    fun `another miss within the week keeps only the days since the first`() {
        assertEquals(Streak(4, 8, writtenToday = true), streak("xxxxx.xxx.x"))
    }

    @Test
    fun `a miss a week after the last is forgiven too`() {
        assertEquals(9, streak("xx.xxxxxx.x").current)
        assertEquals(6, streak("xx.xxxxx.x").current)
    }

    @Test
    fun `at risk only when today can't be spared`() {
        assertFalse(streak("xxx.").atRisk)
        assertTrue(streak("xxx.x.").atRisk)
        assertTrue(streak("xxx..").atRisk)
        assertFalse(streak("xxx.xx").atRisk)
        assertFalse(streak("xxx...").atRisk)
        // The misses came before this streak, so it can still spare a day.
        assertFalse(streak("x..xxx.").atRisk)
        assertEquals(3, streak("x..xxx..").current)
    }

    @Test
    fun `days to come don't count`() = assertEquals(1, Streak.of(listOf(today, today.plusDays(1)), today).current)

    @Test
    fun `filling in a day never costs anything`() {
        val random = Random(1)
        repeat(300) {
            val days = String(CharArray(30) { if (random.nextInt(4) == 0) '.' else 'x' })
            val before = streak(days)
            days.indices.filter { days[it] == '.' }.forEach { i ->
                val after = streak(days.replaceRange(i, i + 1, "x"))
                assertTrue(days, after.current >= before.current && after.longest >= before.longest)
            }
        }
    }

    @Test
    fun `milestones are for the day that reaches them`() {
        assertEquals(7, streak("xxxxxxx").milestone)
        assertNull(streak("xxxxxxx.").milestone)
        assertNull(streak("xxxxxxxx").milestone)
        assertTrue(listOf(3, 14, 30, 50, 100, 200, 365, 730).all(Streak::isMilestone))
        assertFalse(Streak.isMilestone(0))
    }

    @Test
    fun `the week ends today`() {
        assertEquals(7, Streak.week(today).size)
        assertEquals(today, Streak.week(today).last())
    }
}
