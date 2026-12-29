package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.DistanceUnit
import io.github.michaelmassoni.tessera.health.engine.HeartSample
import io.github.michaelmassoni.tessera.health.engine.RouteState
import io.github.michaelmassoni.tessera.health.engine.Routes
import io.github.michaelmassoni.tessera.health.engine.Split
import io.github.michaelmassoni.tessera.health.engine.WorkoutDetail
import io.github.michaelmassoni.tessera.health.engine.WorkoutStats
import io.github.michaelmassoni.tessera.health.engine.showsSpeed
import io.github.michaelmassoni.tessera.health.engine.tracksRoute
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What the workout page asks for. */
interface WorkoutDetailSource {
    /** The workout with id [id], or null if it can't be read. */
    suspend fun workout(id: String): WorkoutDetail?

    /** Asks Health Connect to show another app's route: the route, or null if refused. */
    suspend fun routeConsent(id: String): List<io.github.michaelmassoni.tessera.health.engine.RoutePoint>?

    /** Asks Health Connect to let Health read heart rate: whether it may now. */
    suspend fun allowHeartRate(): Boolean
}

/**
 * A finished workout (docs/health.md, Workout page): its map, the time, distance and pace, the climb,
 * calories and heart rate, and each kilometre or mile. [detail] is shown as given (previews and
 * tests); otherwise it is read from [source]. Just after Finish it says the workout was saved, and
 * [onDone] closes it.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WorkoutDetailScreen(
    id: String,
    unit: DistanceUnit,
    source: WorkoutDetailSource,
    onBack: () -> Unit,
    onEdit: (WorkoutDetail) -> Unit,
    modifier: Modifier = Modifier,
    refresh: Int = 0,
    detail: WorkoutDetail? = null,
    onDone: (() -> Unit)? = null,
) {
    var reload by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val loaded by produceState<Loaded>(detail?.let { Loaded.Ready(it) } ?: Loaded.Loading, id, reload, refresh) {
        if (detail != null) return@produceState
        value = source.workout(id)?.let { Loaded.Ready(it) } ?: Loaded.Failed
    }
    var consented by remember(id) { mutableStateOf<List<io.github.michaelmassoni.tessera.health.engine.RoutePoint>?>(null) }
    val workout = (loaded as? Loaded.Ready)?.detail?.let { d -> consented?.let { d.copy(route = it, routeState = RouteState.Shown) } ?: d }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(workout?.let { it.title?.takeIf(String::isNotBlank) ?: workoutName(it.type) }.orEmpty()) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    if (workout?.ours == true) {
                        IconButton(onClick = { onEdit(workout) }) {
                            Icon(painterResource(DesignR.drawable.ic_edit), stringResource(R.string.edit))
                        }
                    }
                },
            )
        },
        bottomBar = { if (onDone != null) DoneBar(onDone) },
    ) { padding ->
        when (val l = loaded) {
            Loaded.Loading -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            }

            Loaded.Failed -> {
                Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.workout_unreadable), style = MaterialTheme.typography.bodyLarge)
                }
            }

            is Loaded.Ready -> {
                val w = workout ?: l.detail
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier
                            .widthIn(max = 720.dp)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (onDone != null) {
                            Text(
                                stringResource(R.string.workout_saved),
                                style = MaterialTheme.typography.headlineMedium,
                                modifier = Modifier.semantics { heading() },
                            )
                        }
                        WhenAndWhere(w)
                        val segments = w.segments
                        when {
                            w.routeState == RouteState.Shown && segments.isNotEmpty() -> {
                                RouteMap(
                                    segments,
                                    here = null,
                                    fit = true,
                                    modifier = Modifier.fillMaxWidth().height(280.dp).clip(MaterialTheme.shapes.large),
                                )
                            }

                            w.routeState == RouteState.NeedsConsent -> {
                                Ask(
                                    text = stringResource(R.string.workout_route_other_app),
                                    button = stringResource(R.string.workout_show_route),
                                    onClick = { scope.launch { consented = source.routeConsent(w.id) } },
                                )
                            }
                        }
                        Stats(w, unit)
                        if (w.heart.isNotEmpty()) {
                            Heading(stringResource(R.string.workout_heart_rate))
                            HeartChart(w.heart, w.start, w.end)
                        } else if (!w.heartAllowed) {
                            Ask(
                                text = stringResource(R.string.workout_heart_rate_ask),
                                button = stringResource(R.string.workout_show_heart_rate),
                                onClick = { scope.launch { if (source.allowHeartRate()) reload++ } },
                            )
                        }
                        val splits = remember(segments, unit) { WorkoutStats.splits(segments, unit) }
                        if (splits.size > 1 || splits.singleOrNull()?.fraction == 1.0) {
                            Heading(
                                stringResource(
                                    if (unit ==
                                        DistanceUnit.Miles
                                    ) {
                                        R.string.workout_splits_mi
                                    } else {
                                        R.string.workout_splits_km
                                    },
                                ),
                            )
                            Splits(splits, unit)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DoneBar(onDone: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Button(onClick = onDone, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.done))
        }
    }
}

private sealed interface Loaded {
    data object Loading : Loaded

    data object Failed : Loaded

    data class Ready(
        val detail: WorkoutDetail,
    ) : Loaded
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

/** The day and times, and the app it came from when not Health. */
@Composable
private fun WhenAndWhere(w: WorkoutDetail) {
    val context = LocalContext.current
    val offset = ZoneOffset.ofTotalSeconds(w.offset)
    val day = Instant.ofEpochMilli(w.start).atOffset(offset).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    val times =
        stringResource(
            R.string.workout_times,
            Instant.ofEpochMilli(w.start).atOffset(offset).format(time),
            Instant.ofEpochMilli(w.end).atOffset(offset).format(time),
        )
    val from =
        when {
            w.ours && w.recorded -> stringResource(R.string.recorded_here)
            w.ours -> stringResource(R.string.entered_here)
            else -> stringResource(R.string.workout_from, remember(w.source) { appLabel(context, w.source) })
        }
    Column {
        Text(day, style = MaterialTheme.typography.titleMedium)
        Text("$times · $from", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The figures, three to a row: those the workout has. */
@Composable
private fun Stats(
    w: WorkoutDetail,
    unit: DistanceUnit,
) {
    val miles = unit == DistanceUnit.Miles
    val metres = w.metres?.takeIf { it > 0 }
    val heart = WorkoutStats.heartRate(w.heart, w.start, w.end)
    val climb = WorkoutStats.climb(w.segments)
    val stats =
        buildList {
            add(stringResource(R.string.route_duration) to clock(w.activeMillis))
            if (metres != null) {
                add(
                    stringResource(if (miles) R.string.route_distance_label_mi else R.string.route_distance_label_km) to
                        routeDistance(metres, unit),
                )
                if (w.type.showsSpeed) {
                    add(
                        stringResource(if (miles) R.string.route_speed_mi else R.string.route_speed_km) to
                            Routes.speed(metres, w.activeMillis, unit)?.let { number(it, 1) },
                    )
                } else if (w.type.tracksRoute) {
                    add(
                        stringResource(if (miles) R.string.route_pace_mi else R.string.route_pace_km) to
                            Routes.pace(metres, w.activeMillis, unit)?.let { clock(it * 1000) },
                    )
                }
            }
            if (climb != null) {
                val feet = miles
                add(
                    stringResource(if (feet) R.string.workout_climb_ft else R.string.workout_climb_m) to
                        number(if (feet) climb / 0.3048 else climb, 0),
                )
            }
            w.calories?.takeIf { it > 0 }?.let { add(stringResource(R.string.workout_calories) to number(it, 0)) }
            heart?.let { (average, highest) ->
                add(stringResource(R.string.workout_heart_average) to average.toString())
                add(stringResource(R.string.workout_heart_max) to highest.toString())
            }
        }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        stats.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) -> Stat(label, value, Modifier.weight(1f)) }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** A short explanation and a button, for what Health Connect has to allow first. */
@Composable
private fun Ask(
    text: String,
    button: String,
    onClick: () -> Unit,
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onClick, modifier = Modifier.align(Alignment.End)) { Text(button) }
        }
    }
}

/** Heart rate over the workout, lowest to highest; TalkBack reads the range. */
@Composable
private fun HeartChart(
    samples: List<HeartSample>,
    start: Long,
    end: Long,
) {
    val during = samples.filter { it.time in start..end }.ifEmpty { return }
    val low = during.minOf { it.bpm }
    val high = during.maxOf { it.bpm }
    val description = pluralStringResource(R.plurals.workout_heart_range, high.toInt(), low, high)
    val line = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val labelStyle = MaterialTheme.typography.labelSmall
    Row(Modifier.fillMaxWidth().height(160.dp).semantics(mergeDescendants = true) { contentDescription = description }) {
        Canvas(Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics { }) {
            val span = (high - low).coerceAtLeast(10).toFloat()
            val bottom = low - span * 0.1f

            fun y(bpm: Long) = size.height - (bpm - bottom) / (span * 1.2f) * size.height

            fun x(time: Long) = (time - start).toFloat() / (end - start).coerceAtLeast(1) * size.width
            listOf(low, high).forEach { drawLine(grid, Offset(0f, y(it)), Offset(size.width, y(it)), 1.dp.toPx()) }
            val path = Path()
            during.forEachIndexed { i, s -> if (i == 0) path.moveTo(x(s.time), y(s.bpm)) else path.lineTo(x(s.time), y(s.bpm)) }
            drawPath(path, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Column(Modifier.padding(start = 8.dp).fillMaxHeight().clearAndSetSemantics { }, verticalArrangement = Arrangement.SpaceAround) {
            Text(high.toString(), style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(low.toString(), style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Each kilometre or mile: its pace, with a bar as long as it was quick against the quickest. */
@Composable
private fun Splits(
    splits: List<Split>,
    unit: DistanceUnit,
) {
    val quickest = splits.minOf { it.pace }.coerceAtLeast(1)
    val per = stringResource(if (unit == DistanceUnit.Miles) R.string.workout_per_mi else R.string.workout_per_km)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        splits.forEach { s ->
            val label = if (s.fraction < 1.0) number(s.number - 1 + s.fraction, 2) else s.number.toString()
            val pace = clock(s.pace * 1000)
            val description = stringResource(R.string.workout_split_description, label, pace, per)
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(48.dp).clearAndSetSemantics { })
                Box(Modifier.weight(1f).clearAndSetSemantics { }) {
                    Box(
                        Modifier
                            .fillMaxWidth((quickest.toFloat() / s.pace).coerceIn(0.1f, 1f))
                            .height(12.dp)
                            .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small),
                    )
                }
                Text(
                    pace,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.width(64.dp).clearAndSetSemantics { },
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
        }
    }
}
