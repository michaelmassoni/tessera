package io.github.michaelmassoni.tessera.health.ui.strength

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseEntry
import io.github.michaelmassoni.tessera.health.engine.strength.Library
import io.github.michaelmassoni.tessera.health.engine.strength.Supersets

/** A superset's colour and the colour on it: theme colours in turn, so neighbouring supersets differ. */
@Composable
@ReadOnlyComposable
internal fun supersetColors(number: Int): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    return when ((number - 1).mod(3)) {
        0 -> c.tertiary to c.onTertiary
        1 -> c.secondary to c.onSecondary
        else -> c.primary to c.onPrimary
    }
}

/** "Superset 1", in the superset's colour, under an exercise's name. */
@Composable
internal fun SupersetLabel(
    number: Int,
    modifier: Modifier = Modifier,
) {
    val (container, content) = supersetColors(number)
    Surface(shape = MaterialTheme.shapes.small, color = container, contentColor = content, modifier = modifier) {
        Text(
            stringResource(R.string.superset_number, number),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/** Choosing the exercise to put [index] in a superset with (Hevy's sheet): the others, with their supersets marked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SupersetSheet(
    exercises: List<ExerciseEntry>,
    index: Int,
    library: Library,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val numbers = Supersets.numbers(exercises)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(
                stringResource(R.string.superset_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 4.dp).fillMaxWidth(),
            )
            Text(
                stringResource(R.string.superset_with, library.of(exercises[index].exerciseId).name),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 8.dp).fillMaxWidth(),
            )
        }
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            itemsIndexed(exercises) { i, e ->
                if (i == index) return@itemsIndexed
                val number = e.superset?.let { numbers[it] }
                ListItem(
                    onClick = { onPick(i) },
                    leadingContent = {
                        val color = number?.let { supersetColors(it).first } ?: Color.Transparent
                        Box(Modifier.width(4.dp).height(40.dp).background(color, CircleShape))
                    },
                    supportingContent = number?.let { n -> { Text(stringResource(R.string.superset_number, n)) } },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) { Text(library.of(e.exerciseId).name) }
            }
        }
    }
}
