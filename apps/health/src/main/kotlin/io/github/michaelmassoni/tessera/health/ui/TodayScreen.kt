package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Compared
import io.github.michaelmassoni.tessera.health.engine.CustomType
import io.github.michaelmassoni.tessera.health.engine.HabitProgress
import io.github.michaelmassoni.tessera.health.engine.Kind
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Series
import io.github.michaelmassoni.tessera.health.engine.Summaries
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** A tile on Today: a metric or a custom measurement. */
data class Tile(
    val key: String,
    val metric: Metric?,
    val type: CustomType?,
    val series: Series,
)

/**
 * Today's tiles: steps whenever Health may read them; other metrics with data in the last 30 days;
 * every custom measurement.
 */
fun tiles(state: HealthState): List<Tile> {
    val recent = state.today.minusDays(30)
    val metrics =
        Metric.entries.filter { m ->
            m in state.readable && (
                m == Metric.Steps ||
                    state
                        .series(m)
                        .days.keys
                        .any { it >= recent }
            )
        }
    return metrics.map { Tile(it.key, it, null, state.series(it)) } +
        state.data.customTypes.map { Tile(it.key, null, it, state.data.customSeries(it.id)) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TodayScreen(
    state: HealthState,
    snackbar: SnackbarHostState,
    onOpen: (String) -> Unit,
    onHabits: () -> Unit,
    onAdd: (AddTarget) -> Unit,
    onCheckIn: (String, Int) -> Unit,
    onConnect: () -> Unit,
    onCountSteps: (Boolean) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var fabOpen by rememberSaveable { mutableStateOf(false) }
    val tiles = tiles(state)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.today))
                        Text(
                            state.today.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(painterResource(DesignR.drawable.ic_settings), stringResource(R.string.settings))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButtonMenu(
                expanded = fabOpen,
                button = {
                    ToggleFloatingActionButton(
                        checked = fabOpen,
                        onCheckedChange = { fabOpen = it },
                        modifier = Modifier.semantics { traversalIndex = -1f },
                    ) {
                        Icon(
                            painter = painterResource(if (checkedProgress > 0.5f) DesignR.drawable.ic_close else DesignR.drawable.ic_add),
                            contentDescription = stringResource(if (fabOpen) R.string.close_menu else R.string.add),
                            modifier = Modifier.animateIcon({ checkedProgress }),
                        )
                    }
                },
            ) {
                val quick =
                    if (state.connect == ConnectState.Ready) {
                        listOf(Metric.Weight, Metric.BloodPressure, Metric.Sleep)
                    } else {
                        emptyList()
                    }
                quick.forEach { metric ->
                    FloatingActionButtonMenuItem(
                        onClick = {
                            fabOpen = false
                            onAdd(AddTarget.Series(metric.key))
                        },
                        text = { Text(metricName(metric)) },
                        icon = { Icon(painterResource(metricIcon(metric)), null) },
                    )
                }
                FloatingActionButtonMenuItem(
                    onClick = {
                        fabOpen = false
                        onAdd(AddTarget.More)
                    },
                    text = { Text(stringResource(R.string.add_other)) },
                    icon = { Icon(painterResource(DesignR.drawable.ic_tune), null) },
                )
                FloatingActionButtonMenuItem(
                    onClick = {
                        fabOpen = false
                        onAdd(AddTarget.Habit)
                    },
                    text = { Text(stringResource(R.string.new_habit)) },
                    icon = { Icon(painterResource(DesignR.drawable.ic_check_circle), null) },
                )
            }
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 170.dp),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 96.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (state.connect in setOf(ConnectState.NeedsPermission, ConnectState.NeedsInstall, ConnectState.Unavailable)) {
                item(span = { GridItemSpan(maxLineSpan) }) { ConnectCard(state.connect, onConnect) }
            }
            if (state.offerSteps && state.connect == ConnectState.Ready) {
                item(span = { GridItemSpan(maxLineSpan) }) { StepsOffer(onCountSteps) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                HabitsToday(state, onHabits = onHabits, onNew = { onAdd(AddTarget.Habit) }, onCheckIn = onCheckIn)
            }
            items(tiles, key = { it.key }) { tile ->
                TileCard(tile, state, onClick = { onOpen(tile.key) })
            }
        }
    }
}

@Composable
private fun ConnectCard(
    connect: ConnectState,
    onConnect: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(if (connect == ConnectState.NeedsPermission) R.string.connect_title else R.string.no_connect_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(
                    when (connect) {
                        ConnectState.NeedsPermission -> R.string.connect_text
                        ConnectState.NeedsInstall -> R.string.install_connect_text
                        else -> R.string.no_connect_text
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (connect != ConnectState.Unavailable) {
                Button(onClick = onConnect, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(if (connect == ConnectState.NeedsPermission) R.string.connect else R.string.install_connect))
                }
            }
        }
    }
}

@Composable
private fun StepsOffer(onCountSteps: (Boolean) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.count_steps_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.count_steps_text), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onCountSteps(false) }) { Text(stringResource(R.string.not_now)) }
                Button(onClick = { onCountSteps(true) }) { Text(stringResource(R.string.count_steps)) }
            }
        }
    }
}

@Composable
private fun HabitsToday(
    state: HealthState,
    onHabits: () -> Unit,
    onNew: () -> Unit,
    onCheckIn: (String, Int) -> Unit,
) {
    val habits = state.data.habits.filterNot { it.archived }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.habits),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = if (habits.isEmpty()) onNew else onHabits) {
                Text(stringResource(if (habits.isEmpty()) R.string.new_habit else R.string.all_habits))
            }
        }
        if (habits.isEmpty()) {
            Text(
                stringResource(R.string.no_habits),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val metricDays = { h: io.github.michaelmassoni.tessera.health.engine.Habit ->
                h.auto?.let { state.series(it.metric).days }.orEmpty()
            }
            val today =
                habits.filter {
                    val p = HabitProgress(it, state.data.checkIns, metricDays(it))
                    p.scheduled(state.today) || p.done(state.today)
                }
            if (today.isEmpty()) {
                Text(
                    stringResource(R.string.no_habits_today),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                today.forEach { habit ->
                    val progress = HabitProgress(habit, state.data.checkIns, metricDays(habit))
                    val done = progress.done(state.today)
                    val count = progress.count(state.today)
                    val doneText = stringResource(R.string.done_today)
                    val notDoneText = stringResource(R.string.not_done_today)
                    val label =
                        if (habit.target > 1) {
                            stringResource(R.string.habit_count, habit.name, count, habit.target)
                        } else {
                            habit.name
                        }
                    FilterChip(
                        selected = done,
                        onClick = { onCheckIn(habit.id, if (done && habit.target == 1 && count > 0) -1 else 1) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon =
                            if (done) {
                                (
                                    {
                                        Icon(
                                            painterResource(DesignR.drawable.ic_check),
                                            null,
                                            Modifier.size(18.dp),
                                        )
                                    }
                                )
                            } else {
                                null
                            },
                        modifier =
                            Modifier.semantics {
                                stateDescription = if (done) doneText else notDoneText
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun TileCard(
    tile: Tile,
    state: HealthState,
    onClick: () -> Unit,
) {
    val name = tile.metric?.let { metricName(it) } ?: tile.type?.name.orEmpty()
    val latest = tile.series.latest(state.today)
    val isToday = latest?.first == state.today
    // Totals are today's; readings the latest, with its date when not today.
    val value =
        when {
            tile.metric?.kind == Kind.Total -> tile.series.days[state.today]?.value ?: 0.0
            else -> latest?.second?.value
        }
    val valueText =
        when {
            value == null -> stringResource(R.string.no_data)
            tile.metric != null -> formatValue(tile.metric, state.units, value, if (tile.metric.paired) latest?.second?.second else null)
            tile.type != null -> formatCustom(tile.type, value)
            else -> ""
        }
    // The unit smaller than the number, so "119/79 mmHg" and "6,240 steps" fit a tile.
    val unit =
        when {
            value == null -> ""
            tile.metric == Metric.Steps -> valueText.substringAfterLast(' ', "")
            tile.metric != null && tile.metric != Metric.Sleep -> unitLabel(tile.metric, state.units)
            tile.type?.scale == false -> tile.type.unit
            else -> ""
        }
    val unitSize = MaterialTheme.typography.titleSmall.fontSize
    val styled =
        buildAnnotatedString {
            if (unit.isNotEmpty() && valueText.endsWith(unit) && valueText.length > unit.length) {
                append(valueText.dropLast(unit.length))
                withStyle(SpanStyle(fontSize = unitSize)) { append(unit) }
            } else {
                append(valueText)
            }
        }
    val usual = Summaries.usual(tile.series.days, state.today)
    val compared =
        if (value != null && usual != null &&
            (isToday || tile.metric?.kind == Kind.Total)
        ) {
            Summaries.compare(value, usual)
        } else {
            null
        }
    val comparison =
        when (compared) {
            Compared.Above -> stringResource(R.string.above_usual)
            Compared.Below -> stringResource(R.string.below_usual)
            Compared.Usual -> stringResource(R.string.as_usual)
            null -> latest?.takeIf { !isToday && tile.metric?.kind != Kind.Total }?.first?.format(shortDate)
        }
    val goal = state.data.prefs.stepGoal
    val goalText = stringResource(R.string.of_goal, number(goal.toDouble(), 0))
    val description =
        if (tile.metric == Metric.Steps) {
            listOfNotNull(name, number(value ?: 0.0, 0), goalText, comparison)
        } else {
            listOfNotNull(name, valueText, comparison)
        }.joinToString(", ")
    // surfaceContainerHigh stands off the background in dark theme, where Low all but vanishes.
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier =
            Modifier
                .fillMaxWidth()
                .height(188.dp)
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                },
    ) {
        // Fixed height, so a tile with no trend yet lines up with its neighbour; its reading sits in the middle.
        val trend = (13L downTo 0).map { tile.series.days[state.today.minusDays(it)]?.value }
        val hasTrend = comparison != null || trend.count { it != null } >= 2
        Column(Modifier.weight(1f).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(tile.metric?.let { metricIcon(it) } ?: DesignR.drawable.ic_tune),
                    null,
                    Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (tile.metric == Metric.Steps) {
                // The ring fills toward the goal; the count needs no "steps", the title says it.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        progress = { ((value ?: 0.0) / goal).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.size(44.dp),
                        strokeWidth = 5.dp,
                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Spacer(Modifier.size(12.dp))
                    Column {
                        Text(
                            number(value ?: 0.0, 0),
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            goalText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                Text(styled, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!hasTrend) Spacer(Modifier.weight(1f))
        }
        // How it's trending, in a tonal band of its own under the reading; none until there is a trend.
        if (hasTrend) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    comparison.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Sparkline(
                    values = trend,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(24.dp),
                )
            }
        }
    }
}
