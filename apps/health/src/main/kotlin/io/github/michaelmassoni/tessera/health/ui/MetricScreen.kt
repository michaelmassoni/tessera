package io.github.michaelmassoni.tessera.health.ui

import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Kind
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Reading
import io.github.michaelmassoni.tessera.health.engine.Span
import io.github.michaelmassoni.tessera.health.engine.Summaries
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** A metric or custom measurement over a week, a month or a year, with its records (docs/health.md, Metric). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MetricScreen(
    key: String,
    state: HealthState,
    onBack: () -> Unit,
    onAdd: (String) -> Unit,
    onEdit: (String, Reading) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metric = metricOf(key)
    val type = state.data.customOf(key)
    val series = metric?.let { state.series(it) } ?: type?.let { state.data.customSeries(it.id) } ?: return
    var span by rememberSaveable { mutableStateOf(Span.Week) }
    val name = metric?.let { metricName(it) } ?: type?.name.orEmpty()
    val buckets = Summaries.buckets(series.days, span, state.today)
    val stats = Summaries.stats(buckets)
    val kind = metric?.kind ?: Kind.Reading
    val writable = metric?.writable != false && metric != Metric.Steps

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
            )
        },
        floatingActionButton = {
            if (writable) {
                FloatingActionButton(onClick = { onAdd(key) }) {
                    Icon(painterResource(DesignR.drawable.ic_add), stringResource(R.string.add_record, name))
                }
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Span.entries.forEachIndexed { i, s ->
                        SegmentedButton(
                            selected = span == s,
                            onClick = { span = s },
                            shape = SegmentedButtonDefaults.itemShape(i, Span.entries.size),
                        ) {
                            Text(
                                stringResource(
                                    when (s) {
                                        Span.Week -> R.string.span_week
                                        Span.Month -> R.string.span_month
                                        Span.Year -> R.string.span_year
                                    },
                                ),
                            )
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Stat(
                        stringResource(
                            if (kind ==
                                Kind.Reading
                            ) {
                                R.string.average
                            } else {
                                R.string.average_a_day
                            },
                        ),
                        stats?.first?.let { show(it) },
                        Modifier.weight(1f),
                    )
                    Stat(stringResource(R.string.lowest), stats?.second?.let { show(it) }, Modifier.weight(1f))
                    Stat(stringResource(R.string.highest), stats?.third?.let { show(it) }, Modifier.weight(1f))
                }
            }
            item {
                Chart(
                    buckets = buckets,
                    style = if (kind == Kind.Reading) ChartStyle.Line else ChartStyle.Bars,
                    description = description,
                    goal =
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
                        },
                    monthly = span == Span.Year,
                    modifier = Modifier.padding(16.dp),
                )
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
                        .filterKeys { it <= state.today }
                        .toSortedMap(compareByDescending { it })
                        .entries
                        .take(60)
                if (days.isEmpty()) item { Empty() }
                items(days.toList(), key = { it.key.toString() }) { (date, day) ->
                    ListItem(
                        supportingContent = { Text(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))) },
                    ) { Text(show(day.value)) }
                }
            } else {
                if (series.records.isEmpty()) item { Empty() }
                items(series.records.take(200), key = { it.id }) { r ->
                    RecordItem(
                        reading = r,
                        text =
                            when {
                                metric == Metric.Sleep -> formatHours(r.value)
                                metric != null -> formatValue(metric, state.units, r.value, r.second)
                                type != null -> formatCustom(type, r.value)
                                else -> ""
                            },
                        onClick = if (r.ours) ({ onEdit(key, r) }) else null,
                    )
                }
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
) {
    val context = LocalContext.current
    val source =
        when {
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
            supportingContent = { Text("$time · $source") },
        ) { Text(text) }
    } else {
        ListItem(
            supportingContent = { Text("$time · $source") },
        ) { Text(text) }
    }
}
