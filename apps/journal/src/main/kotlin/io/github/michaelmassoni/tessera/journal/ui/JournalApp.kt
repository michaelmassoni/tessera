package io.github.michaelmassoni.tessera.journal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import io.github.michaelmassoni.tessera.journal.Message
import io.github.michaelmassoni.tessera.journal.R
import io.github.michaelmassoni.tessera.journal.data.JournalState
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.Mood
import io.github.michaelmassoni.tessera.journal.engine.Streak
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What the screens ask for. */
interface JournalActions {
    fun open(page: Page)

    fun writeToday()

    fun back()

    fun search(query: String)

    /** The text being written on [date]'s page; it saves itself. */
    fun draft(date: LocalDate): TextFieldState

    fun setMood(
        date: LocalDate,
        mood: Mood?,
    )

    /** Opens the photo picker. */
    fun addPhotos(date: LocalDate)

    fun removePhoto(
        date: LocalDate,
        name: String,
    )

    fun delete(date: LocalDate)

    /** Undoes a delete. */
    fun restore(entry: Entry)

    fun share(text: String)

    fun openSettings()

    /** Answers the offer of a daily reminder. */
    fun answerReminder(yes: Boolean)

    /** A photo no wider than [width], or null if it's gone. */
    suspend fun photo(
        name: String,
        width: Int,
    ): ImageBitmap?
}

private val ExpandedWidth = 840.dp

/**
 * The app: one page at a time on compact and medium widths; on expanded widths the timeline or the
 * calendar, with the day beside it. [questions] is empty when they're turned off, and so is the streak without
 * [streaks]. [reminderOffer] is the time of the daily reminder while it's being offered.
 */
@Composable
fun JournalApp(
    state: JournalState,
    stack: List<Page>,
    query: String,
    today: LocalDate,
    questions: List<String>,
    streaks: Boolean,
    reminderOffer: String?,
    messages: Flow<Message>,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    Messages(messages, snackbar, actions)
    val entries =
        when (state) {
            // Reading takes a moment: a plain background rather than a flash of "empty".
            JournalState.Loading -> {
                Surface(modifier.fillMaxSize()) {}
                return
            }

            JournalState.Unreadable -> {
                UnreadableScreen(actions::openSettings, modifier)
                return
            }

            is JournalState.Ready -> {
                state.entries
            }
        }
    val streak = remember(entries.keys, today, streaks) { if (streaks) Streak.of(entries.keys, today) else null }
    // Lists keep their place while a day is open over them.
    val saveable = rememberSaveableStateHolder()
    val list: @Composable (Page, Modifier) -> Unit = { page, m ->
        saveable.SaveableStateProvider(page.encode()) {
            if (page == Page.Calendar) {
                CalendarScreen(entries, today, snackbar, actions, m)
            } else {
                TimelineScreen(entries, query, today, streak, reminderOffer, snackbar, actions, m)
            }
        }
    }
    val day: @Composable (Page, Boolean) -> Unit = { page, beside ->
        when (page) {
            is Page.Day -> {
                key(page.date) {
                    DayScreen(entries[page.date] ?: Entry(page.date), today, questions, snackbar, actions, beside = beside)
                }
            }

            is Page.Photo -> {
                PhotoScreen(entries[page.date]?.photos.orEmpty(), page.name, actions)
            }

            else -> {
                EmptyState(DesignR.drawable.ic_calendar_month, stringResource(R.string.select_day))
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val top = stack.last()
        val onBack = if (stack.size > 1) actions::back else null
        // A photo has the whole window, wide or not.
        if (maxWidth >= ExpandedWidth && top !is Page.Photo) {
            BackHandler(enabled = onBack != null) { actions.back() }
            Row(Modifier.fillMaxSize()) {
                TesseraPageTransition(
                    targetState = stack.last { it.depth < 2 },
                    depth = { it.depth },
                    modifier = Modifier.width((this@BoxWithConstraints.maxWidth * 0.4f).coerceIn(380.dp, 480.dp)).fillMaxHeight(),
                ) { list(it, Modifier.fillMaxSize()) }
                VerticalDivider()
                Surface(Modifier.weight(1f).fillMaxHeight()) { Box { day(top, true) } }
            }
        } else {
            TesseraPageTransition(targetState = top, depth = { it.depth }, onBack = onBack) { page ->
                if (page.depth < 2) list(page, Modifier.fillMaxSize()) else day(page, false)
            }
        }
    }
}

@Composable
private fun Messages(
    messages: Flow<Message>,
    snackbar: SnackbarHostState,
    actions: JournalActions,
) {
    val resources = LocalResources.current
    LaunchedEffect(messages) {
        messages.collect { message ->
            when (message) {
                is Message.Deleted -> {
                    val result =
                        snackbar.showSnackbar(
                            resources.getString(R.string.page_deleted),
                            actionLabel = resources.getString(R.string.undo),
                            duration = SnackbarDuration.Short,
                        )
                    if (result == SnackbarResult.ActionPerformed) actions.restore(message.entry)
                }

                Message.SaveFailed -> {
                    snackbar.showSnackbar(resources.getString(R.string.save_failed))
                }

                Message.PhotosFailed -> {
                    snackbar.showSnackbar(resources.getString(R.string.photos_failed))
                }
            }
        }
    }
}
