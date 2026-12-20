package io.github.michaelmassoni.tessera.health.ui

import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Kind
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Period
import io.github.michaelmassoni.tessera.health.engine.Reading
import io.github.michaelmassoni.tessera.health.engine.Span
import io.github.michaelmassoni.tessera.health.engine.Summaries
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import kotlin.math.roundToLong
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** A metric or custom measurement over a day, week, month, 3 months or year (docs/health.md, Metric). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MetricScreen(
    key: String,
    state: HealthState,
    onBack: () -> Unit,
    onAdd: (String) -> Unit,
    onEdit: (String, Reading) -> Unit,
    hourly: suspend (Metric, java.time.LocalDate) -> Map<Int, Double>,
    modifier: Modifier = Modifier,
    initialSpan: Span? = null,
) {
    val metric = metricOf(key)
    val type = state.data.customOf(key)
    val series = metric?.let { state.series(it) } ?: type?.let { state.data.customSeries(it.id) } ?: return
    val kind = metric?.kind ?: Kind.Reading
    val spans = if (kind == Kind.Duration) Span.entries - Span.Day else Span.entries
    var span by rememberSaveable { mutableStateOf(initialSpan ?: if (kind == Kind.Total) Span.Day else Span.Week) }
    var back by rememberSaveable { mutableIntStateOf(0) }
    val locale = LocalConfiguration.current.locales[0]
    val period = Period.of(span, state.today, back, WeekFields.of(locale).firstDayOfWeek)
    val name = metric?.let { metricName(it) } ?: type?.name.orEmpty()
    val writable = metric?.writable != false && metric != Metric.Steps
    val tone = toneOf(key).colors()
    val resources = LocalResources.current

    val hours by produceState<Map<Int, Double>?>(null, metric, period.start, span) {
        value = if (span == Span.Day && metric != null && kind == Kind.Total) hourly(metric, period.start) else null
    }
    val buckets =
        when {
            span != Span.Day -> Summaries.buckets(series.days, period)
            kind == Kind.Total -> Summaries.hourly(period.start, hours.orEmpty())
            else -> Summaries.hours(series.records, period.start)
        }
    val stats = Summaries.stats(series.days, period)

    @Composable
    fun show(v: Double): String =
        when {
            metric != null -> formatValue(metric, state.units, v)
            type != null -> formatCustom(type, v)
            else -> ""
        }
    val description =
        stats?.let { (avg, lo, hi) -> stringResource(R.string.chart_description, show(avg), show(lo), show(hi)) }
            ?: stringResource(R.string.no_data)
    val goal =
        when (metric) {
            Metric.Steps -> {
                state.data.prefs.stepGoal
                    .toDouble()
            }

            Metric.Sleep -> {
                state.data.prefs.sleepGoal / 60.0
            }

            else -> {
                null
            }
        }
    // The day's value (total, or latest reading), or the period's average.
    val dayRecords = series.records.filter { Summaries.dayOf(it, kind) == period.start }
    val latestToday = dayRecords.maxByOrNull { it.start }
    val headlineValue: Double? =
        if (span == Span.Day) {
            if (kind == Kind.Total) series.days[period.start]?.value ?: hours?.values?.sum() ?: 0.0 else latestToday?.value
        } else {
            stats?.first
        }
    val headlineText =
        when {
            headlineValue == null -> stringResource(R.string.no_data)
            metric == Metric.Steps -> number(headlineValue, 0)
            metric != null -> formatValue(metric, state.units, headlineValue, if (span == Span.Day) latestToday?.second else null)
            type != null -> formatCustom(type, headlineValue)
            else -> ""
        }
    val headlineUnit =
        when {
            headlineValue == null -> ""
            metric != null && metric.kind == Kind.Reading -> unitLabel(metric, state.units)
            type?.scale == false -> type.unit
            else -> ""
        }
    val subline =
        when {
            headlineValue == null -> null
            span == Span.Day && metric == Metric.Steps -> stringResource(R.string.of_goal, formatValue(metric, state.units, goal!!))
            span == Span.Day -> null
            kind == Kind.Reading -> stringResource(R.string.on_average)
            else -> stringResource(R.string.per_day)
        }
    val goalNote =
        if (goal != null && headlineValue != null && span == Span.Day) {
            val left = goal - headlineValue
            if (left <= 0) stringResource(R.string.goal_reached) else stringResource(R.string.to_go, show(left))
        } else {
            null
        }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(name) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    if (writable) {
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(painterResource(DesignR.drawable.ic_more_vert), stringResource(R.string.more_options))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.add_entry)) },
                                    leadingIcon = { Icon(painterResource(DesignR.drawable.ic_add), null) },
                                    onClick = {
                                        menu = false
                                        onAdd(key)
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    spans.forEachIndexed { i, s ->
                        val full = spanName(s, short = false)
                        ToggleButton(
                            checked = span == s,
                            onCheckedChange = {
                                span = s
                                back = 0
                            },
                            shapes =
                                when (i) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    spans.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                            modifier =
                                Modifier.weight(1f).semantics {
                                    role = Role.RadioButton
                                    contentDescription = full
                                },
                        ) { Text(spanName(s, short = true)) }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        periodName(period),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    FilledTonalIconButton(onClick = { back++ }) {
                        Icon(painterResource(DesignR.drawable.ic_chevron_left), stringResource(R.string.previous_period))
                    }
                    FilledTonalIconButton(onClick = { back-- }, enabled = back > 0) {
                        Icon(painterResource(DesignR.drawable.ic_chevron_right), stringResource(R.string.next_period))
                    }
                    if (back > 0) {
                        FilledTonalIconButton(onClick = { back = 0 }) {
                            Icon(painterResource(DesignR.drawable.ic_history), stringResource(R.string.back_to_today))
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            buildAnnotatedString {
                                if (headlineUnit.isNotEmpty() && headlineText.endsWith(headlineUnit) &&
                                    headlineText.length > headlineUnit.length
                                ) {
                                    append(headlineText.dropLast(headlineUnit.length))
                                    withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleLarge.fontSize)) { append(headlineUnit) }
                                } else {
                                    append(headlineText)
                                }
                                subline?.let {
                                    withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleMedium.fontSize)) { append(" $it") }
                                }
                            },
                            style =
                                if (headlineValue ==
                                    null
                                ) {
                                    MaterialTheme.typography.headlineSmall
                                } else {
                                    MaterialTheme.typography.displayMedium
                                },
                        )
                        goalNote?.let {
                            Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (goal != null && headlineValue != null) {
                        CircularProgressIndicator(
                            progress = { (headlineValue / goal).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.padding(start = 16.dp).size(72.dp),
                            color = tone.accent,
                            trackColor = tone.container,
                            strokeWidth = 10.dp,
                            strokeCap = StrokeCap.Round,
                        )
                    }
                }
            }
            item {
                // Durations in minutes under two hours, else hours; steps of 1, 2 or 5 of either.
                val minutes = kind == Kind.Duration && (buckets.mapNotNull { it.value }.maxOrNull() ?: 0.0) < 2
                val factor = if (minutes) 60.0 else 1.0
                // Charted in the units shown (minutes, miles, pounds), so the axis steps are round in them.
                val toShown: (Double) -> Double =
                    when {
                        minutes -> { v -> v * 60 }
                        metric != null && kind != Kind.Duration -> { v -> state.units.show(metric, v) }
                        else -> { v -> v }
                    }
                Chart(
                    buckets =
                        buckets.map { b ->
                            b.copy(
                                value = b.value?.let(toShown),
                                min = b.min?.let(toShown),
                                max = b.max?.let(toShown),
                                second = b.second?.let(toShown),
                            )
                        },
                    rounds = if (kind == Kind.Duration) listOf(1.0, 2.0, 5.0) else listOf(1.0, 2.0, 2.5, 5.0),
                    style = if (kind == Kind.Reading) ChartStyle.Line else ChartStyle.Bars,
                    description = description,
                    color = tone.accent,
                    tick = { v ->
                        when {
                            kind == Kind.Duration && minutes -> resources.getString(R.string.duration_minutes, v.roundToLong())
                            kind == Kind.Duration -> resources.getString(R.string.duration_hours, v.roundToLong())
                            else -> number(v, tickDecimals(v))
                        }
                    },
                    labels = chartLabels(period),
                    goal = goal?.takeIf { span != Span.Day || kind != Kind.Total }?.times(factor),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (span != Span.Day) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Stat(
                            stringResource(if (kind == Kind.Reading) R.string.average else R.string.average_a_day),
                            stats?.first?.let { show(it) },
                            Modifier.weight(1f),
                        )
                        Stat(stringResource(R.string.lowest), stats?.second?.let { show(it) }, Modifier.weight(1f))
                        Stat(stringResource(R.string.highest), stats?.third?.let { show(it) }, Modifier.weight(1f))
                    }
                }
            }
            item {
                Text(
                    stringResource(if (kind == Kind.Total) R.string.days else R.string.records),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
                )
            }
            if (kind == Kind.Total) {
                val days =
                    series.days
                        .filterKeys { it >= period.start && it <= period.end && it <= state.today }
                        .toSortedMap(compareByDescending { it })
                        .entries
                        .toList()
                if (days.isEmpty()) item { Empty() }
                items(days, key = { it.key.toString() }) { (date, day) ->
                    ListItem(
                        supportingContent = { Text(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))) },
                    ) { Text(show(day.value)) }
                }
            } else {
                val records = series.records.filter { Summaries.dayOf(it, kind).let { d -> d >= period.start && d <= period.end } }
                if (records.isEmpty()) item { Empty() }
                items(records.take(200), key = { it.id }) { r ->
                    RecordItem(
                        reading = r,
                        text =
                            when {
                                metric == Metric.Exercise -> {
                                    workoutName(r.workout ?: io.github.michaelmassoni.tessera.health.engine.WorkoutType.Other) +
                                        " · " +
                                        formatHours(r.value)
                                }

                                metric?.kind == Kind.Duration -> {
                                    formatHours(r.value)
                                }

                                metric != null -> {
                                    formatValue(metric, state.units, r.value, r.second)
                                }

                                type != null -> {
                                    formatCustom(type, r.value)
                                }

                                else -> {
                                    ""
                                }
                            },
                        onClick = if (r.ours) ({ onEdit(key, r) }) else null,
                        icon =
                            if (metric ==
                                Metric.Exercise
                            ) {
                                workoutIcon(r.workout ?: io.github.michaelmassoni.tessera.health.engine.WorkoutType.Other)
                            } else {
                                null
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun spanName(
    span: Span,
    short: Boolean,
): String =
    stringResource(
        when (span) {
            Span.Day -> if (short) R.string.span_day_short else R.string.span_day
            Span.Week -> if (short) R.string.span_week_short else R.string.span_week
            Span.Month -> if (short) R.string.span_month_short else R.string.span_month
            Span.Quarter -> if (short) R.string.span_quarter_short else R.string.span_quarter
            Span.Year -> if (short) R.string.span_year_short else R.string.span_year
        },
    )

/** "Today", "This week", "14 Dec – 20 Dec", "December 2026", "2026". */
@Composable
private fun periodName(period: Period): String {
    val dayMonth = DateTimeFormatter.ofPattern("d MMM")
    return when (period.span) {
        Span.Day -> {
            when (period.back) {
                0 -> stringResource(R.string.today)
                1 -> stringResource(R.string.yesterday)
                else -> period.start.format(DateTimeFormatter.ofPattern("EEE d MMM"))
            }
        }

        Span.Week -> {
            when (period.back) {
                0 -> stringResource(R.string.this_week)
                1 -> stringResource(R.string.last_week)
                else -> stringResource(R.string.period_range, period.start.format(dayMonth), period.end.format(dayMonth))
            }
        }

        Span.Month -> {
            period.start.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
        }

        Span.Quarter -> {
            stringResource(
                R.string.period_range,
                period.start.format(dayMonth),
                period.end.format(DateTimeFormatter.ofPattern("d MMM yyyy")),
            )
        }

        Span.Year -> {
            period.start.year.toString()
        }
    }
}

/** Labels under the chart, by bucket: hours of a day, weekdays, dates of a month, months. */
@Composable
private fun chartLabels(period: Period): Map<Int, String> {
    val locale = LocalConfiguration.current.locales[0]
    return when (period.span) {
        Span.Day -> {
            val f = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            listOf(0, 6, 12, 18).associateWith { LocalTime.of(it, 0).format(f) }
        }

        Span.Week -> {
            period.dates().withIndex().associate { (i, d) -> i to d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) }
        }

        Span.Month -> {
            period
                .dates()
                .withIndex()
                .filter { (_, d) -> (d.dayOfMonth - 1) % 7 == 0 }
                .associate { (i, d) -> i to d.dayOfMonth.toString() }
        }

        Span.Quarter -> {
            (0 until 13)
                .map { period.start.plusWeeks(it.toLong()) }
                .withIndex()
                .filter { (i, d) -> i == 0 || d.month != d.minusWeeks(1).month }
                .associate { (i, d) -> i to d.month.getDisplayName(TextStyle.SHORT, locale) }
        }

        Span.Year -> {
            (0 until 12).associateWith {
                java.time.Month
                    .of(it + 1)
                    .getDisplayName(TextStyle.NARROW, locale)
            }
        }
    }
}

@Composable
private fun Stat(
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "–", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Empty() {
    Text(
        stringResource(R.string.no_data),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun RecordItem(
    reading: Reading,
    text: String,
    onClick: (() -> Unit)?,
    @DrawableRes icon: Int? = null,
) {
    val context = LocalContext.current
    // An exercise session's type (a walk, a lift), decorative: the text names it too.
    val leading: (@Composable () -> Unit)? = icon?.let { { Icon(painterResource(it), null, tint = MaterialTheme.colorScheme.primary) } }
    val source =
        when {
            (reading.ours || reading.source.isEmpty()) && reading.recorded -> {
                stringResource(R.string.recorded_here)
            }

            reading.ours || reading.source.isEmpty() -> {
                stringResource(R.string.entered_here)
            }

            else -> {
                remember(reading.source) {
                    runCatching {
                        val pm = context.packageManager
                        val info =
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                pm.getApplicationInfo(reading.source, PackageManager.ApplicationInfoFlags.of(0))
                            } else {
                                @Suppress("DEPRECATION")
                                pm.getApplicationInfo(reading.source, 0)
                            }
                        pm.getApplicationLabel(info).toString()
                    }.getOrDefault(reading.source)
                }
            }
        }
    val offset = ZoneOffset.ofTotalSeconds(reading.offset)
    val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    val time = Instant.ofEpochMilli(if (reading.start != reading.end) reading.end else reading.start).atOffset(offset).format(format)
    if (onClick != null) {
        ListItem(
            onClick = onClick,
            leadingContent = leading,
            supportingContent = { Text("$time · $source") },
        ) { Text(text) }
    } else {
        ListItem(
            leadingContent = leading,
            supportingContent = { Text("$time · $source") },
        ) { Text(text) }
    }
}

/** Places for an axis label: none for whole or large numbers, one above 1, two below ("0.25 mi"). */
internal fun tickDecimals(v: Double): Int =
    when {
        v % 1 == 0.0 || kotlin.math.abs(v) >= 100 -> 0
        kotlin.math.abs(v) >= 1 -> 1
        else -> 2
    }
