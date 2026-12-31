package io.github.michaelmassoni.tessera.core.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/** Whether settings rows draw themselves as the tiles of a [SettingsGroup], or flat on their page. */
@Suppress("ComposeCompositionLocalUsage")
internal val LocalInSettingsGroup = staticCompositionLocalOf { false }

/**
 * Settings that belong together, as Android's own Settings shows them: each row is a tile, with a
 * small gap between them, and the group's outer corners are rounder. The group rounds those
 * itself, so rows can come and go without knowing their place in it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalInSettingsGroup provides true) {
        Column(
            modifier.fillMaxWidth().clip(MaterialTheme.shapes.large),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            content = content,
        )
    }
}

/** [RadioSetting]s that are one choice, on a page or among other rows of a [SettingsGroup]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RadioSettings(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = if (LocalInSettingsGroup.current) Arrangement.spacedBy(ListItemDefaults.SegmentedGap) else Arrangement.Top,
        content = content,
    )
}

/** A tile of a [SettingsGroup] for what isn't a row, such as a slider. Brings no padding. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsTile(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = tileShapes().shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        content = content,
    )
}

/**
 * A middle tile's shapes: [SettingsGroup] rounds the outer corners of the first and last. On and
 * off look alike, or a switch that's on would turn its row into a pill in the middle of the group.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun tileShapes(): ListItemShapes = ListItemDefaults.segmentedShapes(index = 1, count = 3).let { it.copy(selectedShape = it.shape) }

/** One colour whether on or off, as the row's switch or radio button shows which. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun tileColors(): ListItemColors {
    val scheme = MaterialTheme.colorScheme
    return ListItemDefaults.segmentedColors(
        containerColor = scheme.surfaceContainer,
        selectedContainerColor = scheme.surfaceContainer,
        selectedContentColor = scheme.onSurface,
        selectedLeadingContentColor = scheme.onSurfaceVariant,
        selectedSupportingContentColor = scheme.onSurfaceVariant,
        selectedTrailingContentColor = scheme.onSurfaceVariant,
    )
}

/** A choice of two or three short options side by side, as Expressive's connected buttons. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> ConnectedChoice(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    /** What TalkBack says instead of the label, where that alone would be ambiguous. */
    description: (@Composable (T) -> String)? = null,
    label: @Composable RowScope.(T) -> Unit,
) {
    Row(
        modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { i, option ->
            val spoken = description?.invoke(option)
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                shapes =
                    when (i) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                // The default is a tile's own colour, on which the others wouldn't look like buttons.
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                modifier =
                    Modifier.weight(1f).semantics {
                        role = Role.RadioButton
                        spoken?.let { contentDescription = it }
                    },
            ) { label(option) }
        }
    }
}
