package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.ActiveWorkout
import io.github.michaelmassoni.tessera.health.engine.DistanceUnit
import io.github.michaelmassoni.tessera.health.engine.RoutePoint
import io.github.michaelmassoni.tessera.health.engine.Routes
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import io.github.michaelmassoni.tessera.health.engine.showsSpeed
import io.github.michaelmassoni.tessera.health.engine.tracksRoute
import kotlinx.coroutines.delay
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** "12:05" or "1:02:05". */
fun clock(millis: Long): String {
    val seconds = millis / 1000
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Whether a walk, run, ride or hike can record its route. */
enum class RouteAccess { Recording, Denied, LocationOff }

/** What the route screen shows besides the time: the route so far and the user's distance unit. */
data class RouteView(
    val points: List<RoutePoint> = emptyList(),
    val here: RoutePoint? = null,
    val unit: DistanceUnit = DistanceUnit.Kilometres,
    val access: RouteAccess = RouteAccess.Recording,
)

/** The workout running: its time, Pause or Resume, Finish and Discard; a map, distance and pace when outdoors. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutScreen(
    workout: ActiveWorkout,
    onBack: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
    route: RouteView = RouteView(),
    finishing: Boolean = false,
    onAllowLocation: () -> Unit = {},
    onLocationSettings: () -> Unit = {},
    now: () -> Long = System::currentTimeMillis,
) {
    var time by remember { mutableLongStateOf(now()) }
    LaunchedEffect(workout) {
        while (true) {
            time = now()
            delay(1000 - time % 1000)
        }
    }
    var discarding by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(workoutName(workout.type)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val controls = @Composable {
            WorkoutControls(workout.paused, !finishing, onPause, onResume, onFinish, onDiscard = { discarding = true })
        }
        if (workout.type.tracksRoute) {
            RouteBody(workout, route, time, onAllowLocation, onLocationSettings, controls, Modifier.padding(padding))
        } else {
            TimerBody(workout, time, controls, Modifier.padding(padding))
        }
    }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(R.string.discard_workout)) },
            text = { Text(stringResource(R.string.discard_workout_text)) },
            confirmButton = {
                TextButton(onClick = {
                    discarding = false
                    onDiscard()
                }) { Text(stringResource(R.string.discard)) }
            },
            dismissButton = { TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Yoga, a swim and the rest: the time, large, in the middle. */
@Composable
private fun TimerBody(
    workout: ActiveWorkout,
    time: Long,
    controls: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Icon(
            painterResource(workoutIcon(workout.type)),
            null,
            Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            clock(workout.elapsed(time)),
            style = MaterialTheme.typography.displayLarge,
            modifier = Modifier.padding(top = 16.dp),
        )
        PausedLabel(workout.paused)
        Spacer(Modifier.weight(1f))
        controls()
    }
}

/** A walk, run, ride or hike: the map, then duration, distance and pace (or speed), then the buttons. */
@Composable
private fun RouteBody(
    workout: ActiveWorkout,
    route: RouteView,
    time: Long,
    onAllowLocation: () -> Unit,
    onLocationSettings: () -> Unit,
    controls: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val segments = remember(route.points, workout.pauses) { Routes.segments(route.points, workout.pauses) }
    val metres = remember(segments) { Routes.distance(segments) }
    val active = workout.elapsed(time)
    val map = @Composable { m: Modifier -> MapCard(segments, route, onAllowLocation, onLocationSettings, m) }
    val stats = @Composable {
        RouteStats(workout.type, active, metres, route.unit, route.access == RouteAccess.Recording)
        PausedLabel(workout.paused)
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp && maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                map(Modifier.weight(1f).fillMaxHeight())
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    stats()
                    Spacer(Modifier.height(24.dp))
                    controls()
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                map(Modifier.weight(1f).fillMaxWidth().widthIn(max = 840.dp))
                Spacer(Modifier.height(16.dp))
                stats()
                Spacer(Modifier.height(16.dp))
                controls()
            }
        }
    }
}

@Composable
private fun MapCard(
    segments: List<List<RoutePoint>>,
    route: RouteView,
    onAllowLocation: () -> Unit,
    onLocationSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        when {
            route.access == RouteAccess.Denied -> {
                MapMessage(stringResource(R.string.route_allow), stringResource(R.string.route_allow_button), onAllowLocation)
            }

            route.access == RouteAccess.LocationOff && route.points.isEmpty() -> {
                MapMessage(
                    stringResource(R.string.route_location_off),
                    stringResource(R.string.route_location_settings),
                    onLocationSettings,
                )
            }

            route.here == null && route.points.isEmpty() -> {
                MapMessage(stringResource(R.string.route_finding), null, null)
            }

            else -> {
                RouteMap(segments, route.here, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun MapMessage(
    text: String,
    button: String?,
    onClick: (() -> Unit)?,
) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painterResource(DesignR.drawable.ic_location_on),
            null,
            Modifier.size(32.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        if (button != null && onClick != null) {
            FilledTonalButton(onClick = onClick, modifier = Modifier.padding(top = 16.dp)) { Text(button) }
        }
    }
}

/** Duration, distance and pace (speed on a ride), Google Health's three columns. */
@Composable
private fun RouteStats(
    type: WorkoutType,
    activeMillis: Long,
    metres: Double,
    unit: DistanceUnit,
    tracking: Boolean,
) {
    val miles = unit == DistanceUnit.Miles
    Row(Modifier.fillMaxWidth().widthIn(max = 600.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Stat(stringResource(R.string.route_duration), clock(activeMillis), Modifier.weight(1f))
        if (tracking) {
            Stat(
                stringResource(if (miles) R.string.route_distance_label_mi else R.string.route_distance_label_km),
                routeDistance(metres, unit),
                Modifier.weight(1f),
                color = MaterialTheme.colorScheme.primary,
            )
            if (type.showsSpeed) {
                Stat(
                    stringResource(if (miles) R.string.route_speed_mi else R.string.route_speed_km),
                    Routes.speed(metres, activeMillis, unit)?.let { number(it, 1) },
                    Modifier.weight(1f),
                )
            } else {
                Stat(
                    stringResource(if (miles) R.string.route_pace_mi else R.string.route_pace_km),
                    Routes.pace(metres, activeMillis, unit)?.let { clock(it * 1000) },
                    Modifier.weight(1f),
                )
            }
        }
    }
}

/** A label over a large value; TalkBack reads them together. Null is "–", read as "Not yet". */
@Composable
internal fun Stat(
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val none = stringResource(R.string.route_no_value_description)
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        val style = MaterialTheme.typography.displaySmall
        BasicText(
            value ?: stringResource(R.string.route_no_value),
            style = style.copy(color = color, textAlign = TextAlign.Center),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = style.fontSize, stepSize = 1.sp),
            modifier = if (value == null) Modifier.semantics { contentDescription = none } else Modifier,
        )
    }
}

@Composable
private fun PausedLabel(paused: Boolean) {
    Text(
        if (paused) stringResource(R.string.paused) else "",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun WorkoutControls(
    paused: Boolean,
    enabled: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.fillMaxWidth().widthIn(max = 480.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalButton(
                onClick = if (paused) onResume else onPause,
                enabled = enabled,
                modifier = Modifier.weight(1f).heightIn(min = 64.dp),
            ) {
                Icon(
                    painterResource(if (paused) DesignR.drawable.ic_play_arrow else DesignR.drawable.ic_pause),
                    null,
                    Modifier.size(ButtonDefaults.IconSize),
                )
                Text(
                    stringResource(if (paused) R.string.resume else R.string.pause),
                    Modifier.padding(start = ButtonDefaults.IconSpacing),
                )
            }
            Button(onClick = onFinish, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 64.dp)) {
                Icon(painterResource(DesignR.drawable.ic_stop), null, Modifier.size(ButtonDefaults.IconSize))
                Text(stringResource(R.string.finish), Modifier.padding(start = ButtonDefaults.IconSpacing))
            }
        }
        TextButton(onClick = onDiscard, enabled = enabled, modifier = Modifier.padding(top = 8.dp)) {
            Text(stringResource(R.string.discard))
        }
    }
}
