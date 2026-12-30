package io.github.michaelmassoni.tessera.weather.background

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.github.michaelmassoni.tessera.weather.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class ClockTimeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    // Some locales put a narrow no-break space before AM and PM.
    private fun text(minute: Int): String {
        val time = ZonedDateTime.of(2026, 12, 30, 13, minute, 0, 0, ZoneId.of("Australia/Adelaide"))
        return context.getString(R.string.rain_soon_text, 69, WeatherJobs.clockTime(context, time)).replace('\u202f', ' ')
    }

    @Test fun `rain alerts give the time as the clock is set`() {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "12")
        assertEquals("69% chance of rain at about 1 PM.", text(0))
        assertEquals("69% chance of rain at about 1:30 PM.", text(30))
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        assertEquals("69% chance of rain at about 13:00.", text(0))
    }
}
