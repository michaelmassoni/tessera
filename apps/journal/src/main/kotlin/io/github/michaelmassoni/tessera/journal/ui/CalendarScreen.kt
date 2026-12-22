package io.github.michaelmassoni.tessera.journal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.journal.R
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.MonthGrid
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** A month at a time, with the written days filled in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarScreen(
    entries: Map<LocalDate, Entry>,
    today: LocalDate,
    snackbar: SnackbarHostState,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    val current = YearMonth.from(today)
    val pager = rememberPagerState(initialPage = MonthGrid.index(current)) { MonthGrid.count(current) }
    val scope = rememberCoroutineScope()
    var choosing by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.calendar)) },
                navigationIcon = {
                    IconButton(onClick = actions::back) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { choosing = true }) {
                        Icon(painterResource(DesignR.drawable.ic_event), stringResource(R.string.go_to_date))
                    }
                },
            )
        },
        floatingActionButton = { WriteButton(actions) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.widthIn(max = 560.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                    enabled = pager.currentPage > 0,
                ) {
                    Icon(painterResource(DesignR.drawable.ic_chevron_left), stringResource(R.string.previous_month))
                }
                Text(
                    monthName(MonthGrid.month(pager.currentPage)),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    enabled = pager.currentPage < pager.pageCount - 1,
                ) {
                    Icon(painterResource(DesignR.drawable.ic_chevron_right), stringResource(R.string.next_month))
                }
            }
            HorizontalPager(pager, Modifier.widthIn(max = 560.dp), verticalAlignment = Alignment.Top) { page ->
                Month(MonthGrid.month(page), entries, today, onOpen = { actions.open(Page.Day(it)) })
            }
        }
    }
    if (choosing) {
        DateDialog(
            today,
            onPick = { date ->
                choosing = false
                scope.launch { pager.scrollToPage(MonthGrid.index(YearMonth.from(date))) }
                actions.open(Page.Day(date))
            },
            onDismiss = { choosing = false },
        )
    }
}

@Composable
private fun Month(
    month: YearMonth,
    entries: Map<LocalDate, Entry>,
    today: LocalDate,
    onOpen: (LocalDate) -> Unit,
) {
    val locale = locale()
    val first = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Each day says its weekday itself.
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).clearAndSetSemantics {}) {
            MonthGrid.weekdays(first).forEach { day ->
                Text(
                    day.getDisplayName(TextStyle.NARROW_STANDALONE, locale),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        MonthGrid.weeks(month, first).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { date ->
                    Box(Modifier.weight(1f)) {
                        if (date != null) DayCell(date, entries[date], today, onOpen)
                    }
                }
            }
        }
        val written = entries.keys.count { YearMonth.from(it) == month }
        if (written > 0) {
            Text(
                pluralStringResource(R.plurals.days_written, written, written),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    entry: Entry?,
    today: LocalDate,
    onOpen: (LocalDate) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val future = date.isAfter(today)
    val (container, content) =
        when {
            entry == null -> scheme.surface to if (future) scheme.onSurfaceVariant else scheme.onSurface
            entry.mood != null -> entry.mood.colors(MaterialTheme.colorScheme)
            else -> scheme.secondaryContainer to scheme.onSecondaryContainer
        }
    val description =
        listOfNotNull(
            fullDate(date),
            if (date == today) stringResource(R.string.today) else null,
            if (entry != null) stringResource(R.string.written) else null,
            entry?.mood?.let { stringResource(R.string.mood_is, stringResource(it.label)) },
        ).joinToString(", ")
    Surface(
        color = container,
        contentColor = content,
        shape = MaterialTheme.shapes.medium,
        border = if (date == today) BorderStroke(2.dp, scheme.primary) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .clickable(enabled = !future) { onOpen(date) }
                .semantics(mergeDescendants = true) { contentDescription = description }
                .heightIn(min = 52.dp)
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                formatDate(date, "d"),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.clearAndSetSemantics {},
            )
            entry?.mood?.let { Icon(painterResource(it.face), contentDescription = null, modifier = Modifier.size(20.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(
    today: LocalDate,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val picker =
        rememberDatePickerState(
            initialDisplayedMonthMillis = today.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            yearRange = MonthGrid.FIRST.year..today.year,
            selectableDates =
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = !dateAt(utcTimeMillis).isAfter(today)

                    override fun isSelectableYear(year: Int) = year <= today.year
                },
        )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { picker.selectedDateMillis?.let { onPick(dateAt(it)) } }, enabled = picker.selectedDateMillis != null) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(picker) }
}

private fun dateAt(utcMillis: Long): LocalDate = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
