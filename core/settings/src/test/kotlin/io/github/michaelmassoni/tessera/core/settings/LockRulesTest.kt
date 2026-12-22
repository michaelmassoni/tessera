package io.github.michaelmassoni.tessera.core.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockRulesTest {
    private val left = 1_000_000L

    private fun locks(
        ms: Long,
        after: LockAfter,
        away: Boolean = false,
    ) = LockRules.locks(left, left + ms, after, away)

    @Test
    fun `locks once it has been away for the time chosen`() {
        assertTrue(locks(0, LockAfter.Immediately))
        assertFalse(locks(59_999, LockAfter.OneMinute))
        assertTrue(locks(60_000, LockAfter.OneMinute))
        assertFalse(locks(299_999, LockAfter.FiveMinutes))
        assertTrue(locks(300_000, LockAfter.FiveMinutes))
    }

    @Test
    fun `turning the phone round doesn't lock`() = assertFalse(LockRules.locks(null, left, LockAfter.Immediately, away = false))

    @Test
    fun `a picker doesn't lock, unless it's left open`() {
        assertFalse(locks(299_999, LockAfter.Immediately, away = true))
        assertTrue(locks(300_000, LockAfter.Immediately, away = true))
    }

    @Test
    fun `a restart of the phone locks`() = assertTrue(LockRules.locks(left, 5_000, LockAfter.FiveMinutes, away = true))
}
