package io.github.michaelmassoni.tessera.journal.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.journal.R
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.Highlights
import java.time.LocalDate
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** A year's highlights from January on, opened on [first]; the arrows go to other years. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HighlightsScreen(
    entries: Map<LocalDate, Entry>,
    first: Int,
    today: LocalDate,
    snackbar: SnackbarHostState,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    var year by rememberSaveable { mutableIntStateOf(first) }
    val years = remember(entries, today, first) { Highlights.years(entries.values, today, first) }
    val months = remember(entries, year) { Highlights.months(entries.values, year) }
    val count = months.sumOf { it.second.size }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.highlights)) },
                navigationIcon = {
                    IconButton(onClick = actions::back) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 560.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { year-- }, enabled = year > years.first) {
                    Icon(painterResource(DesignR.drawable.ic_chevron_left), stringResource(R.string.previous_year))
                }
                Text(
                    "$year",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { year++ }, enabled = year < years.last) {
                    Icon(painterResource(DesignR.drawable.ic_chevron_right), stringResource(R.string.next_year))
                }
            }
            if (count == 0) {
                EmptyState(
                    DesignR.drawable.ic_star,
                    stringResource(R.string.highlights_none, "$year"),
                    text = stringResource(R.string.highlights_none_text),
                )
            } else {
                LazyColumn(
                    Modifier.widthIn(max = 720.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item("count") {
                        Text(
                            pluralStringResource(R.plurals.highlights_count, count, count),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    months.forEach { (month, pages) ->
                        item("$month") { Heading(monthName(month)) }
                        items(pages, key = { "${it.date}" }) { entry ->
                            DayCard(entry.date, actions, Alignment.CenterVertically) {
                                Text(entry.highlight.trim(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                PagePhoto(entry, actions)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** On top of the timeline around New Year: the way to the highlights of [year]. */
@Composable
internal fun RecapCard(
    year: Int,
    count: Int,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = { actions.open(Page.Highlights(year)) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(DesignR.drawable.ic_star_filled), contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.recap_title, "$year"), style = MaterialTheme.typography.titleLarge)
                Text(pluralStringResource(R.plurals.recap_text, count, count), style = MaterialTheme.typography.bodyMedium)
            }
            Icon(painterResource(DesignR.drawable.ic_chevron_right), contentDescription = null)
        }
    }
}
