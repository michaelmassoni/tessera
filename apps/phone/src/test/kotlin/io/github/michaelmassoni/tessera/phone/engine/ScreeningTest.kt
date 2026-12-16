package io.github.michaelmassoni.tessera.phone.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreeningTest {
    private val strict =
        ScreeningRules(unknown = ScreenAction.Silence, hidden = ScreenAction.Decline, spam = ScreenAction.Decline)
    private val stranger = Caller(hidden = false)

    @Test
    fun `everything rings by default`() {
        val rules = ScreeningRules()
        assertFalse(rules.active)
        listOf(stranger, Caller(hidden = true), stranger.copy(reportedSpam = true)).forEach {
            assertEquals(Verdict(ScreenAction.Ring), Screening.decide(rules, it))
        }
    }

    @Test
    fun `contacts always ring`() {
        assertTrue(strict.active)
        assertEquals(Verdict(ScreenAction.Ring), Screening.decide(strict, stranger.copy(inContacts = true, reportedSpam = true)))
    }

    @Test
    fun `each kind of caller gets its own rule and reason`() {
        assertEquals(Verdict(ScreenAction.Silence, ScreenReason.Unknown), Screening.decide(strict, stranger))
        assertEquals(Verdict(ScreenAction.Decline, ScreenReason.Hidden), Screening.decide(strict, Caller(hidden = true)))
        assertEquals(Verdict(ScreenAction.Decline, ScreenReason.Spam), Screening.decide(strict, stranger.copy(reportedSpam = true)))
    }

    @Test
    fun `reported spam that rings is not screened as unknown`() {
        val rules = strict.copy(spam = ScreenAction.Ring)
        assertEquals(Verdict(ScreenAction.Ring), Screening.decide(rules, stranger.copy(reportedSpam = true)))
    }

    @Test
    fun `a repeat caller gets through unless it is spam or turned off`() {
        val again = stranger.copy(calledRecently = true)
        assertEquals(Verdict(ScreenAction.Ring), Screening.decide(strict, again))
        assertEquals(ScreenAction.Decline, Screening.decide(strict, again.copy(reportedSpam = true)).action)
        assertEquals(ScreenAction.Silence, Screening.decide(strict.copy(repeatCallers = false), again).action)
    }
}
