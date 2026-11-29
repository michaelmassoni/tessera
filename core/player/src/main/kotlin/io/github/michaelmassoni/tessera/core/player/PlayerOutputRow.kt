package io.github.michaelmassoni.tessera.core.player

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Under the full player's controls, as in other players: where it's playing on the left (the
 * [castButton], and [castingLabel] while casting, "Casting to Living Room") and the queue on the
 * right ([queueLabel]: "Queue", "Up next"). The icons line up with the seek bar's ends.
 */
@Composable
fun PlayerOutputRow(
    castButton: @Composable () -> Unit,
    castingLabel: String?,
    queueLabel: String,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().alignedToEdges(), verticalAlignment = Alignment.CenterVertically) {
        castButton()
        if (castingLabel == null) {
            Spacer(Modifier.weight(1f))
        } else {
            Text(
                castingLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // The cast button already says it; TalkBack would hear it twice.
                modifier = Modifier.weight(1f).clearAndSetSemantics {},
            )
        }
        IconButton(onClick = onQueue) {
            Icon(painterResource(DesignR.drawable.ic_queue_music), contentDescription = queueLabel)
        }
    }
}

/**
 * Widened by the buttons' padding, so the first and last icons in a row of icon buttons line up
 * with the edges of what's above and below (the title, the seek bar), their touch targets reaching past.
 */
fun Modifier.alignedToEdges(): Modifier =
    layout { measurable, constraints ->
        val extra = 24.dp.roundToPx()
        val wider = constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra)
        val placeable = measurable.measure(wider)
        layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
    }
