package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Dashboard
import io.github.michaelmassoni.tessera.health.engine.Prefs
import io.github.michaelmassoni.tessera.health.engine.TileSize
import io.github.michaelmassoni.tessera.health.engine.TileSpec
import io.github.michaelmassoni.tessera.health.engine.addTile
import io.github.michaelmassoni.tessera.health.engine.removeTile
import io.github.michaelmassoni.tessera.health.engine.withDashboard
import kotlin.math.abs
import kotlin.math.roundToInt
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Editing Today in place (docs/health.md, Editing Today): which tile is being dragged, where the
 * finger is, and where each tile is on screen, all in root coordinates.
 */
@Stable
internal class TileEditor {
    /** The tiles as shown and how to change them; set on each composition. */
    var tiles: List<TileSpec> = emptyList()
    var onChange: ((Prefs) -> Prefs) -> Unit = {}

    var dragging by mutableStateOf<String?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set

    /** Where the finger took hold of the dragged tile, from its corner. */
    var grab = Offset.Zero
        private set
    val bounds = mutableStateMapOf<String, Rect>()

    /** The tile under the finger, where the dragged one would go. */
    val target: String?
        get() {
            val d = dragging ?: return null
            return tiles.firstOrNull { it.key != d && bounds[it.key]?.contains(pointer) == true }?.key
        }

    fun start(
        key: String,
        at: Offset,
    ) {
        val corner = bounds[key]?.topLeft ?: return
        grab = at
        pointer = corner + at
        dragging = key
    }

    fun drag(by: Offset) {
        pointer += by
    }

    fun drop() {
        val d = dragging
        val t = target
        if (d != null && t != null) {
            val list = tiles
            onChange { it.withDashboard(Dashboard.moveTo(list, d, t)) }
        }
        dragging = null
    }

    fun cancel() {
        dragging = null
    }

    fun move(
        key: String,
        by: Int,
    ) {
        val list = tiles
        onChange { it.withDashboard(Dashboard.move(list, key, by)) }
    }

    fun resize(
        key: String,
        by: Int,
        cycle: Boolean = false,
    ) {
        val list = tiles
        val spec = list.firstOrNull { it.key == key } ?: return
        val size = Dashboard.step(key, spec.size, by, cycle)
        if (size != spec.size) onChange { it.withDashboard(Dashboard.resize(list, key, size)) }
    }

    fun remove(key: String) {
        val list = tiles
        onChange { it.removeTile(list, key) }
    }

    fun add(key: String) {
        val list = tiles
        onChange { it.addTile(list, key) }
    }
}

/**
 * A tile while editing: press and hold to drag it, the handle in its corner to resize, the badge
 * to remove. TalkBack gets the same as actions on the tile.
 */
@Composable
internal fun EditableTile(
    spec: TileSpec,
    state: HealthState,
    editor: TileEditor,
    modifier: Modifier = Modifier,
) {
    val key = spec.key
    val name = tileContent(key, state).name
    val dragged = editor.dragging == key
    val targeted = editor.target == key
    val step = with(LocalDensity.current) { 40.dp.toPx() }
    val actions =
        buildList {
            add(CustomAccessibilityAction(stringResource(R.string.move_up, name)) { editor.move(key, -1).let { true } })
            add(CustomAccessibilityAction(stringResource(R.string.move_down, name)) { editor.move(key, 1).let { true } })
            Dashboard.sizes(key).filter { it != spec.size }.forEach { size ->
                val label = stringResource(R.string.show_as, name, sizeName(size))
                add(
                    CustomAccessibilityAction(label) {
                        editor.onChange { it.withDashboard(Dashboard.resize(editor.tiles, key, size)) }
                        true
                    },
                )
            }
            add(CustomAccessibilityAction(stringResource(R.string.remove_tile, name)) { editor.remove(key).let { true } })
        }
    Box(
        modifier
            .onGloballyPositioned { editor.bounds[key] = it.boundsInRoot() }
            .graphicsLayer { alpha = if (dragged) 0.3f else 1f }
            .then(
                if (targeted) {
                    Modifier.border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraLarge)
                } else {
                    Modifier
                },
            ).pointerInput(key) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { editor.start(key, it) },
                    onDrag = { change, amount ->
                        change.consume()
                        editor.drag(amount)
                    },
                    onDragEnd = editor::drop,
                    onDragCancel = editor::cancel,
                )
            },
    ) {
        // A ring fills the height beside its small tiles; the others keep their own.
        val fill = if (spec.size == TileSize.Ring) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
        TileView(spec, state, onClick = null, modifier = fill, actions = actions)
        // Remove, at the top corner.
        val removeLabel = stringResource(R.string.remove_tile, name)
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset((-12).dp, (-12).dp)
                .size(48.dp)
                .clickable(role = Role.Button) { editor.remove(key) }
                .clearAndSetSemantics {
                    contentDescription = removeLabel
                    role = Role.Button
                },
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface, modifier = Modifier.size(24.dp)) {
                Icon(painterResource(R.drawable.ic_remove), null, Modifier.padding(4.dp))
            }
        }
        // Resize, at the bottom corner: drag out to grow, in to shrink, or tap for the next size.
        val resizeLabel = stringResource(R.string.change_size, name)
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .size(48.dp)
                .pointerInput(key) {
                    var moved = 0f
                    detectDragGestures(
                        onDragStart = { moved = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            moved += amount.x + amount.y
                            if (abs(moved) > step) {
                                editor.resize(key, if (moved > 0) 1 else -1)
                                moved = 0f
                            }
                        },
                    )
                }.clickable(role = Role.Button) { editor.resize(key, 1, cycle = true) }
                .clearAndSetSemantics {
                    contentDescription = resizeLabel
                    role = Role.Button
                },
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.size(28.dp)) {
                Icon(painterResource(DesignR.drawable.ic_open_in_full), null, Modifier.padding(6.dp))
            }
        }
    }
}

/** The dragged tile, following the finger above the others. [origin] is the overlay's corner in the root. */
@Composable
internal fun DragGhost(
    editor: TileEditor,
    state: HealthState,
    origin: Offset,
) {
    val key = editor.dragging ?: return
    val spec = editor.tiles.firstOrNull { it.key == key } ?: return
    val rect = editor.bounds[key] ?: return
    val density = LocalDensity.current
    Box(
        Modifier
            .offset {
                IntOffset(
                    (editor.pointer.x - editor.grab.x - origin.x).roundToInt(),
                    (editor.pointer.y - editor.grab.y - origin.y).roundToInt(),
                )
            }.size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
            .graphicsLayer {
                scaleX = 1.04f
                scaleY = 1.04f
                shadowElevation = 12.dp.toPx()
                shape =
                    androidx.compose.foundation.shape
                        .RoundedCornerShape(28.dp)
                clip = true
            },
    ) {
        TileView(spec, state, onClick = null, modifier = Modifier.fillMaxSize())
    }
}

/** Under the tiles while editing: a chip for each tile not shown. */
@Composable
internal fun AddTiles(
    state: HealthState,
    editor: TileEditor,
) {
    val shown = editor.tiles.map { it.key }.toSet()
    val others =
        (existingTiles(state) - shown).sortedBy {
            metricOf(it)?.ordinal
                ?: if (it == Dashboard.HABITS) Int.MAX_VALUE else Int.MAX_VALUE - 1
        }
    if (others.isEmpty()) return
    Column(Modifier.padding(top = 16.dp)) {
        Text(
            stringResource(R.string.add_tiles),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            others.forEach { key ->
                val content = tileContent(key, state)
                val label = stringResource(R.string.add_tile, content.name)
                AssistChip(
                    onClick = { editor.add(key) },
                    label = { Text(content.name) },
                    leadingIcon = { Icon(painterResource(DesignR.drawable.ic_add), null) },
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
        }
    }
}
