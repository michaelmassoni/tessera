package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.ActiveWorkout
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import kotlinx.coroutines.delay
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Start: the workout types (docs/health.md, Workouts). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StartSheet(
    onStart: (WorkoutType) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        StartList(onStart)
    }
}

@Composable
internal fun StartList(onStart: (WorkoutType) -> Unit) {
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(
            stringResource(R.string.start_workout),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
        )
        val colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        WorkoutType.entries.forEach { type ->
            ListItem(
                onClick = { onStart(type) },
                leadingContent = { Icon(painterResource(workoutIcon(type)), null) },
                colors = colors,
            ) { Text(workoutName(type)) }
        }
    }
}

/** "12:05" or "1:02:05". */
fun clock(millis: Long): String {
    val seconds = millis / 1000
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** The workout running: its time, Pause or Resume, Finish and Discard. */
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
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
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
            Text(
                if (workout.paused) stringResource(R.string.paused) else "",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().widthIn(max = 480.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = if (workout.paused) onResume else onPause,
                    modifier = Modifier.weight(1f).heightIn(min = 64.dp),
                ) {
                    Icon(
                        painterResource(if (workout.paused) DesignR.drawable.ic_play_arrow else DesignR.drawable.ic_pause),
                        null,
                        Modifier.size(ButtonDefaults.IconSize),
                    )
                    Text(
                        stringResource(if (workout.paused) R.string.resume else R.string.pause),
                        Modifier.padding(start = ButtonDefaults.IconSpacing),
                    )
                }
                Button(onClick = onFinish, modifier = Modifier.weight(1f).heightIn(min = 64.dp)) {
                    Icon(painterResource(DesignR.drawable.ic_stop), null, Modifier.size(ButtonDefaults.IconSize))
                    Text(stringResource(R.string.finish), Modifier.padding(start = ButtonDefaults.IconSpacing))
                }
            }
            TextButton(onClick = { discarding = true }, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.discard))
            }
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
