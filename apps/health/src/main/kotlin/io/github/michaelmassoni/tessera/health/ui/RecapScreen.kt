package io.github.michaelmassoni.tessera.health.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Change
import io.github.michaelmassoni.tessera.health.engine.HabitWeek
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Recap
import io.github.michaelmassoni.tessera.health.engine.Recaps
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.roundToInt
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** "14 – 20 Dec 2026": a week, as its page and notification name it. */
@Composable
internal fun weekRange(monday: LocalDate): String {
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    return stringResource(R.string.workout_times, monday.format(format), monday.plusDays(6).format(format))
}

/**
 * The weekly summary (docs/health.md, Weekly summary): a week's steps, sleep, exercise, distance,
 * resting heart rate and weight against the week before, and how each habit went. Opens on the last
 * whole week; arrows step back, and forward as far as it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecapScreen(
    state: HealthState,
    monday: LocalDate,
    onWeek: (LocalDate) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val recap = Recaps.week(monday, state.data, state::series)
    val latest = Recaps.lastWeek(state.today)
    val cards = figures(recap, state)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.recap_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 320.dp),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom =
                        padding.calculateBottomPadding() + 24.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        weekRange(monday),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    FilledTonalIconButton(onClick = { onWeek(monday.minusWeeks(1)) }) {
                        Icon(painterResource(DesignR.drawable.ic_chevron_left), stringResource(R.string.previous_week))
                    }
                    FilledTonalIconButton(onClick = { onWeek(monday.plusWeeks(1)) }, enabled = monday < latest) {
                        Icon(painterResource(DesignR.drawable.ic_chevron_right), stringResource(R.string.next_week))
                    }
                }
            }
            if (recap.isEmpty) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.recap_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(cards) { it() }
            if (recap.habits.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { HabitsWeek(recap.habits) }
            }
        }
    }
}

/** A card for each figure the week has. */
@Composable
private fun figures(
    recap: Recap,
    state: HealthState,
): List<@Composable () -> Unit> {
    val units = state.units

    @Composable
    fun shown(
        metric: Metric,
        v: Double,
    ) = formatValue(metric, units, v)
    val cards = mutableListOf<@Composable () -> Unit>()
    recap.steps.value?.let { v ->
        cards += {
            Figure(
                Metric.Steps,
                stringResource(R.string.recap_a_day, shown(Metric.Steps, v)),
                listOfNotNull(
                    percentChange(recap.steps),
                    pluralStringResource(R.plurals.recap_goal_days, recap.stepGoalDays, recap.stepGoalDays),
                ),
            )
        }
    }
    recap.sleep.value?.let { v ->
        cards += {
            Figure(
                Metric.Sleep,
                stringResource(R.string.recap_a_night, formatHours(v)),
                listOfNotNull(amountChange(recap.sleep, 1.0 / 12) { formatHours(it) }),
            )
        }
    }
    recap.exercise.value?.let { v ->
        cards += {
            Figure(
                Metric.Exercise,
                formatHours(v),
                listOfNotNull(
                    pluralStringResource(R.plurals.recap_sessions, recap.sessions, recap.sessions).takeIf { recap.sessions > 0 },
                    percentChange(recap.exercise),
                ),
            )
        }
    }
    recap.distance.value?.let { v ->
        cards += { Figure(Metric.Distance, shown(Metric.Distance, v), listOfNotNull(percentChange(recap.distance))) }
    }
    recap.restingHeartRate.value?.let { v ->
        cards += {
            Figure(
                Metric.RestingHeartRate,
                shown(Metric.RestingHeartRate, v),
                listOfNotNull(amountChange(recap.restingHeartRate, 1.0) { shown(Metric.RestingHeartRate, it) }),
            )
        }
    }
    recap.weight.value?.let { v ->
        cards += {
            Figure(
                Metric.Weight,
                shown(Metric.Weight, v),
                listOfNotNull(amountChange(recap.weight, 0.1) { shown(Metric.Weight, it) }),
            )
        }
    }
    return cards
}

/** "12% more than the week before", or about the same within 3%. */
@Composable
private fun percentChange(change: Change): String? {
    val ratio = change.ratio ?: return null
    val percent = (abs(ratio) * 100).roundToInt()
    return when {
        percent < 3 -> stringResource(R.string.recap_same)
        ratio > 0 -> stringResource(R.string.recap_more, "$percent%")
        else -> stringResource(R.string.recap_less, "$percent%")
    }
}

/** "20 min more than the week before" in the figure's own unit, or about the same within [same]. */
@Composable
private fun amountChange(
    change: Change,
    same: Double,
    format: @Composable (Double) -> String,
): String? {
    val difference = change.difference ?: return null
    return when {
        abs(difference) < same -> stringResource(R.string.recap_same)
        difference > 0 -> stringResource(R.string.recap_more, format(abs(difference)))
        else -> stringResource(R.string.recap_less, format(abs(difference)))
    }
}

@Composable
private fun Figure(
    metric: Metric,
    value: String,
    lines: List<String>,
) {
    FigureCard(metricIcon(metric), metricName(metric)) {
        Text(value, style = MaterialTheme.typography.headlineMedium)
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun FigureCard(
    @DrawableRes icon: Int,
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(icon), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            }
            content()
        }
    }
}

/** Each habit's days done of the days it asked for. */
@Composable
private fun HabitsWeek(habits: List<HabitWeek>) {
    FigureCard(DesignR.drawable.ic_check_circle, stringResource(R.string.habits)) {
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            habits.forEach { h ->
                Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row {
                        Text(h.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.recap_habit_days, h.done, h.asked), style = MaterialTheme.typography.bodyLarge)
                    }
                    LinearProgressIndicator(progress = { h.done.toFloat() / h.asked }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
