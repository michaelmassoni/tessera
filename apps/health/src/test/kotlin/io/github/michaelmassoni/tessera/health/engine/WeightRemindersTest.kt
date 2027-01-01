package io.github.michaelmassoni.tessera.health.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class WeightRemindersTest {
    private fun next(now: String) = WeightReminders.next(WeightReminders.DEFAULT_TIME, LocalDateTime.parse(now))

    @Test
    fun ringsOncePerDay() {
        assertEquals(LocalDateTime.parse("2027-01-01T08:00"), next("2027-01-01T07:59"))
        // At the time itself it has just rung: the next is tomorrow's.
        assertEquals(LocalDateTime.parse("2027-01-02T08:00"), next("2027-01-01T08:00"))
        assertEquals(LocalDateTime.parse("2027-01-01T08:00"), next("2026-12-31T21:30"))
    }

    @Test
    fun isOffAtEightUntilTurnedOn() {
        assertFalse(Prefs().weightReminder)
        assertEquals(480, Prefs().weightReminderAt)
    }

    @Test
    fun readsWeightsInTheUsersUnit() {
        assertEquals(72.4, WeightReminders.kilograms(72.4, Units())!!, 1e-9)
        assertEquals(72.57, WeightReminders.kilograms(160.0, Units(weight = WeightUnit.Pounds))!!, 0.01)
    }

    @Test
    fun refusesWhatIsNotAWeight() {
        assertNull(WeightReminders.kilograms(null, Units()))
        assertNull(WeightReminders.kilograms(0.0, Units()))
        assertNull(WeightReminders.kilograms(7240.0, Units()))
    }
}
