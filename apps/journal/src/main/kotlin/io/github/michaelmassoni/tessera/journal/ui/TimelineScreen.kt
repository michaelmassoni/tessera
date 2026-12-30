package io.github.michaelmassoni.tessera.journal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraSearchTopBar
import io.github.michaelmassoni.tessera.core.design.keyboardVisible
import io.github.michaelmassoni.tessera.journal.R
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.Highlights
import io.github.michaelmassoni.tessera.journal.engine.Streak
import io.github.michaelmassoni.tessera.journal.engine.Timeline
import java.time.LocalDate
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Every page, newest first, with this day in earlier years on top. */
@Composable
internal fun TimelineScreen(
    entries: Map<LocalDate, Entry>,
    query: String,
    today: LocalDate,
    streak: Streak?,
    reminderOffer: String?,
    snackbar: SnackbarHostState,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    val searching = query.isNotBlank()
    val months = remember(entries, query) { Timeline.months(Timeline.search(entries.values, query)) }
    val memories = remember(entries, today, searching) { if (searching) emptyList() else Timeline.onThisDay(entries.values, today) }
    val recap =
        remember(entries, today) {
            Highlights.recap(today)?.let { year -> year to Highlights.months(entries.values, year).sumOf { it.second.size } }
        }
    BackHandler(enabled = searching && !keyboardVisible()) { actions.search("") }
    Scaffold(
        modifier = modifier,
        topBar = {
            TesseraSearchTopBar(
                query = query,
                onQuery = actions::search,
                placeholder = stringResource(R.string.search_hint),
                action = {
                    Row {
                        IconButton(onClick = { actions.open(Page.Calendar) }) {
                            Icon(painterResource(DesignR.drawable.ic_calendar_month), stringResource(R.string.calendar))
                        }
                        IconButton(onClick = actions::openSettings) {
                            Icon(painterResource(DesignR.drawable.ic_settings), stringResource(R.string.settings))
                        }
                    }
                },
            )
        },
        floatingActionButton = { WriteButton(actions) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            when {
                entries.isEmpty() -> {
                    EmptyState(DesignR.drawable.ic_edit, stringResource(R.string.empty_title), text = stringResource(R.string.empty_text))
                }

                months.isEmpty() -> {
                    EmptyState(DesignR.drawable.ic_search, stringResource(R.string.no_matches))
                }

                else -> {
                    LazyColumn(
                        Modifier.widthIn(max = 720.dp).fillMaxSize(),
                        // Room for the button below the last page.
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!searching && streak != null) {
                            item("today") { TodayCard(entries, today, streak, actions) }
                        }
                        if (!searching && recap != null && recap.second > 0) {
                            item("recap") { RecapCard(recap.first, recap.second, actions) }
                        }
                        if (!searching && reminderOffer != null) {
                            item("reminder") { ReminderOffer(reminderOffer, actions) }
                        }
                        if (memories.isNotEmpty()) {
                            item("memories") { Heading(stringResource(R.string.on_this_day)) }
                            items(memories, key = { "memory ${it.date}" }) { entry ->
                                val years = today.year - entry.date.year
                                MemoryCard(entry, pluralStringResource(R.plurals.years_ago, years, years), actions)
                            }
                        }
                        months.forEach { (month, pages) ->
                            item("$month") { Heading(monthName(month)) }
                            items(pages, key = { "${it.date}" }) { PageRow(it, actions) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WriteButton(actions: JournalActions) {
    ExtendedFloatingActionButton(
        onClick = actions::writeToday,
        // The label is here: Material hides an extended button's text from TalkBack.
        icon = { Icon(painterResource(DesignR.drawable.ic_edit), contentDescription = stringResource(R.string.write)) },
        text = { Text(stringResource(R.string.write)) },
    )
}

@Composable
internal fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** A page in the list: its day beside a card with what's on it. */
@Composable
private fun PageRow(
    entry: Entry,
    actions: JournalActions,
) {
    // With nothing written, what there is sits beside the day, not at the top of an empty space.
    DayCard(entry.date, actions, if (entry.text.isBlank()) Alignment.CenterVertically else Alignment.Top) {
        Preview(entry, actions, lines = 4, Modifier.weight(1f))
    }
}

/** A card that opens [day]'s page: the day, and [content] beside it. */
@Composable
internal fun DayCard(
    day: LocalDate,
    actions: JournalActions,
    alignment: Alignment.Vertical,
    content: @Composable RowScope.() -> Unit,
) {
    val date = fullDate(day)
    Card(
        onClick = { actions.open(Page.Day(day)) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = alignment,
        ) {
            Column(
                // Read as the whole date, not "22 Tue".
                Modifier.widthIn(min = 40.dp).clearAndSetSemantics { contentDescription = date },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(formatDate(day, "d"), style = MaterialTheme.typography.headlineSmall)
                Text(
                    formatDate(day, "EEE"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            content()
        }
    }
}

/** A page from an earlier year, in the theme's colour so it stands apart from the list. */
@Composable
private fun MemoryCard(
    entry: Entry,
    title: String,
    actions: JournalActions,
) {
    Card(
        onClick = { actions.open(Page.Day(entry.date)) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Preview(entry, actions, lines = 3)
        }
    }
}

@Composable
private fun Preview(
    entry: Entry,
    actions: JournalActions,
    lines: Int,
    modifier: Modifier = Modifier,
) {
    val blank = entry.text.isBlank()
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = if (blank) Alignment.CenterVertically else Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (entry.highlight.isNotBlank()) {
                val highlight = entry.highlight.trim()
                val description = stringResource(R.string.highlight_is, highlight)
                Row(
                    Modifier.clearAndSetSemantics { contentDescription = description },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(DesignR.drawable.ic_star_filled), contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(highlight, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!blank) {
                Text(entry.text.trim(), style = MaterialTheme.typography.bodyLarge, maxLines = lines, overflow = TextOverflow.Ellipsis)
            }
        }
        PagePhoto(entry, actions)
    }
}

/** The page's first photo, small, if it has any. */
@Composable
internal fun PagePhoto(
    entry: Entry,
    actions: JournalActions,
) {
    val name = entry.photos.firstOrNull() ?: return
    val count = entry.photos.size
    JournalPhoto(
        name,
        actions,
        description = null,
        modifier =
            Modifier
                .size(72.dp)
                .clip(MaterialTheme.shapes.medium)
                .semanticsLabel(pluralStringResource(R.plurals.photos, count, count)),
    )
}

private fun Modifier.semanticsLabel(label: String) = semantics { contentDescription = label }
