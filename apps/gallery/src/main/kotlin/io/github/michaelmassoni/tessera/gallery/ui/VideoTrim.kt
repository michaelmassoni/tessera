package io.github.michaelmassoni.tessera.gallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import io.github.michaelmassoni.tessera.gallery.R
import io.github.michaelmassoni.tessera.gallery.engine.MediaItem
import io.github.michaelmassoni.tessera.gallery.engine.VideoTrim
import io.github.michaelmassoni.tessera.gallery.engine.formatDuration
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.media3.common.MediaItem as Media3Item
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Trimming a video: the video at the top, the range slider under it to choose the part to keep
 * (moving an end shows that frame), play the part, then save it as a new video beside the original.
 */
@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
internal fun VideoTrimScreen(
    item: MediaItem,
    actions: ViewerActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player =
        remember(item.uri) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(Media3Item.fromUri(item.uri.toUri()))
                prepare()
            }
        }
    DisposableEffect(player) { onDispose { player.release() } }
    val duration = item.durationMillis.coerceAtLeast(1)
    var start by rememberSaveable { mutableLongStateOf(0L) }
    var end by rememberSaveable { mutableLongStateOf(duration) }
    var playing by remember { mutableStateOf(false) }
    // Saving: its progress 0..1 (null while not saving), and the job, so Back can stop it.
    var saving by remember { mutableStateOf<Float?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    BackHandler {
        job?.cancel()
        onClose()
    }
    // Playing the part stops at its end.
    LaunchedEffect(player) {
        while (true) {
            playing = player.isPlaying
            if (player.isPlaying && player.currentPosition >= end) player.pause()
            delay(POLL_MS)
        }
    }
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trim)) },
                navigationIcon = {
                    IconButton(onClick = {
                        job?.cancel()
                        onClose()
                    }) {
                        Icon(painterResource(DesignR.drawable.ic_close), contentDescription = stringResource(R.string.close_trim))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // In a box of its own: the frame sizes itself to the video, which would push the controls off screen.
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                ContentFrame(player, modifier = Modifier.fillMaxSize())
            }
            val span = duration.toFloat()
            val slider = remember(span) { RangeSliderState(0f, span, 0, 0f..span) }
            slider.startValue = start.toFloat()
            slider.endValue = end.toFloat()
            val rangeLabel = stringResource(R.string.trim_range)
            RangeSlider(
                state = slider,
                onValueChange = { r ->
                    val (s, e) = VideoTrim.clamp(r.start.toLong(), r.endInclusive.toLong(), duration)
                    // Show the frame at whichever end moved.
                    if (s != start) {
                        player.seekTo(s)
                    } else if (e != end) {
                        player.seekTo(e)
                    }
                    start = s
                    end = e
                },
                enabled = saving == null,
                // The handles sit near the screen's edges, where Android's back swipe would take the drag.
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, start = 8.dp, end = 8.dp)
                        .systemGestureExclusion()
                        .semantics { contentDescription = rangeLabel },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatDuration(start), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(
                    stringResource(R.string.trim_selected, formatDuration(end - start)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    formatDuration(end),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.End,
                )
            }
            val progress = saving
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(vertical = 16.dp),
            ) {
                FilledTonalIconButton(
                    onClick = {
                        if (player.isPlaying) {
                            player.pause()
                        } else {
                            if (player.currentPosition !in start until end) player.seekTo(start)
                            player.play()
                        }
                    },
                    enabled = saving == null,
                ) {
                    Icon(
                        painterResource(if (playing) DesignR.drawable.ic_pause else DesignR.drawable.ic_play_arrow),
                        contentDescription = stringResource(if (playing) R.string.action_pause else R.string.action_play),
                    )
                }
                Button(
                    onClick = {
                        player.pause()
                        saving = 0f
                        job =
                            scope.launch {
                                val ok = actions.trimVideo(item, start, end) { saving = it }
                                saving = null
                                if (ok) onClose()
                            }
                    },
                    enabled = saving == null && VideoTrim.changes(start, end, duration),
                ) { Text(stringResource(R.string.trim_save_copy)) }
            }
        }
    }
}

private const val POLL_MS = 50L
