package io.github.michaelmassoni.tessera.journal.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.journal.data.JournalState
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.Mood
import kotlinx.coroutines.flow.emptyFlow
import java.time.LocalDate

private val today = LocalDate.of(2026, 12, 22)

private val sampleEntries =
    listOf(
        Entry(
            today,
            "Finished work early and walked home along the river. The first really warm evening of the summer, and half " +
                "the city seemed to be out in it. Ana had already started dinner.",
            Mood.Great,
            listOf("river.jpg", "dinner.jpg"),
        ),
        Entry(today.minusDays(1), "Slept badly. Got through the list anyway.", Mood.Bad),
        Entry(today.minusDays(2), mood = Mood.Okay),
        Entry(today.minusDays(3), "Long call with Mum about the garden. The tomatoes are winning.", Mood.Good),
        Entry(today.minusDays(6), "Quiet day. Read most of the lighthouse book on the balcony."),
        Entry(today.minusDays(10), mood = Mood.Good),
        Entry(today.minusDays(24), "Moved the desk to the window. Should have done it a year ago.", Mood.Great),
        Entry(today.minusYears(1), "Drove to the coast with everyone in one car. Sand in everything.", Mood.Great, listOf("coast.jpg")),
        Entry(today.minusYears(3), "First day in the new flat. Ate noodles on the floor."),
    ).associateBy { it.date }

private val sampleQuestions = listOf("What made you smile today?")

private object PreviewActions : JournalActions {
    override fun open(page: Page) = Unit

    override fun writeToday() = Unit

    override fun back() = Unit

    override fun search(query: String) = Unit

    /** The 16th has been edited, so its page shows Undo and Redo beside a long date. */
    override fun draft(date: LocalDate) =
        TextFieldState(sampleEntries[date]?.text.orEmpty()).apply {
            if (date.dayOfMonth == 16) edit { append(" Slept well.") }
        }

    override fun setMood(
        date: LocalDate,
        mood: Mood?,
    ) = Unit

    override fun addPhotos(date: LocalDate) = Unit

    override fun removePhoto(
        date: LocalDate,
        name: String,
    ) = Unit

    override fun delete(date: LocalDate) = Unit

    override fun restore(entry: Entry) = Unit

    override fun share(text: String) = Unit

    override fun openSettings() = Unit

    override fun answerReminder(yes: Boolean) = Unit

    /** A plain landscape: sky, sun and ground. */
    override suspend fun photo(
        name: String,
        width: Int,
    ): ImageBitmap {
        val image = ImageBitmap(240, 180)
        val canvas = Canvas(image)
        val paint = Paint()

        fun with(color: Long) = paint.apply { this.color = Color(color) }
        canvas.drawRect(0f, 0f, 240f, 180f, with(0xFF5B84A8))
        canvas.drawCircle(Offset(170f, 60f), 26f, with(0xFFFFD98A))
        canvas.drawRect(
            androidx.compose.ui.geometry
                .Rect(Offset(0f, 115f), Size(240f, 65f)),
            with(0xFF5E8C6A),
        )
        return image
    }
}

@Composable
private fun Shown(
    vararg stack: Page,
    state: JournalState = JournalState.Ready(sampleEntries),
    query: String = "",
    reminderOffer: String? = null,
) {
    TesseraTheme(dynamicColor = false) {
        JournalApp(state, stack.toList(), query, today, sampleQuestions, true, reminderOffer, emptyFlow(), PreviewActions)
    }
}

@TesseraPreviews
@Composable
private fun TimelinePreview() = Shown(Page.Timeline)

@TesseraPreviews
@Composable
private fun TodayOpenPreview() = Shown(Page.Timeline, state = JournalState.Ready(sampleEntries - today), reminderOffer = "20:00")

/** A week in a row, today with only a mood. */
@TesseraPreviews
@Composable
private fun MilestonePreview() =
    Shown(
        Page.Timeline,
        state = JournalState.Ready(List(7) { Entry(today.minusDays(it.toLong()), mood = Mood.Good) }.associateBy { it.date }),
    )

/** After some days away: a new start, not a telling-off. */
@TesseraPreviews
@Composable
private fun StreakEndedPreview() = Shown(Page.Timeline, state = JournalState.Ready(sampleEntries.filterKeys { it < today.minusDays(2) }))

@TesseraPreviews
@Composable
private fun SearchPreview() = Shown(Page.Timeline, query = "garden")

@TesseraPreviews
@Composable
private fun EmptyPreview() = Shown(Page.Timeline, state = JournalState.Ready(emptyMap()))

@TesseraPreviews
@Composable
private fun UnreadablePreview() = Shown(Page.Timeline, state = JournalState.Unreadable)

@TesseraPreviews
@Composable
private fun CalendarPreview() = Shown(Page.Timeline, Page.Calendar)

@TesseraPreviews
@Composable
private fun DayPreview() = Shown(Page.Timeline, Page.Day(today))

@TesseraPreviews
@Composable
private fun NewDayPreview() = Shown(Page.Timeline, Page.Day(today.minusDays(4)))

@TesseraPreviews
@Composable
private fun EditedDayPreview() = Shown(Page.Timeline, Page.Day(today.minusDays(6)))

@TesseraPreviews
@Composable
private fun PhotoPreview() = Shown(Page.Timeline, Page.Day(today), Page.Photo(today, "river.jpg"))
