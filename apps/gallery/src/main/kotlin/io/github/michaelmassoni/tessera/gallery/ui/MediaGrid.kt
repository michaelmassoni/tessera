package io.github.michaelmassoni.tessera.gallery.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.michaelmassoni.tessera.gallery.R
import io.github.michaelmassoni.tessera.gallery.data.Thumbnail
import io.github.michaelmassoni.tessera.gallery.engine.DaySection
import io.github.michaelmassoni.tessera.gallery.engine.DragSelect
import io.github.michaelmassoni.tessera.gallery.engine.MediaItem
import io.github.michaelmassoni.tessera.gallery.engine.formatDuration
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** A grid of media, either grouped by day ([sections]) or flat ([items]). */
@Composable
fun MediaGrid(
    sections: List<DaySection>?,
    items: List<MediaItem>,
    selection: Set<Long>,
    onOpen: (MediaItem) -> Unit,
    onToggle: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    onToggleDay: ((DaySection) -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(),
    caption: ((MediaItem) -> String?)? = null,
    // Long-press and drag to select a run of items; null leaves only long-press on one.
    onSelect: ((Set<Long>) -> Unit)? = null,
) {
    val selecting = selection.isNotEmpty()
    val grid = rememberLazyGridState()
    val order = remember(sections, items) { sections?.flatMap { s -> s.items.map { it.id } } ?: items.map { it.id } }
    val drag = remember(grid) { DragSelection(grid) }
    drag.order = order
    drag.selection = selection
    drag.onSelect = onSelect ?: {}
    LaunchedEffect(drag.speed != 0f) {
        while (drag.speed != 0f) {
            grid.scrollBy(drag.speed)
            drag.update()
            withFrameNanos { }
        }
    }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    // Remembered: a new gesture block (each recomposition, such as the selection bar appearing)
    // would restart pointerInput and cancel the drag under the finger.
    val dragModifier =
        remember(drag, onSelect != null, density, haptics) {
            if (onSelect != null) {
                Modifier.dragToSelect(drag, with(density) { 64.dp.toPx() }, with(density) { 16.dp.toPx() }) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            } else {
                Modifier
            }
        }
    // New photos arrive above the first one, and a lazy grid keeps the old first item in place, so
    // they would land just off screen. When the grid is at the top, keep it there to show them.
    val first =
        sections
            ?.firstOrNull()
            ?.items
            ?.firstOrNull()
            ?.id ?: items.firstOrNull()?.id
    val shownFirst = remember { arrayOf(first) }
    SideEffect {
        if (shownFirst[0] != first) {
            if (grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0) grid.requestScrollToItem(0)
            shownFirst[0] = first
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = modifier.fillMaxSize().then(dragModifier),
        state = grid,
        userScrollEnabled = !drag.active,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (sections != null) {
            sections.forEach { section ->
                day(section, selection, onToggleDay)
                cells(section.items, selection, selecting, onOpen, onToggle, caption, onSelect != null)
            }
        } else {
            cells(items, selection, selecting, onOpen, onToggle, caption, onSelect != null)
        }
    }
}

private fun LazyGridScope.day(
    section: DaySection,
    selection: Set<Long>,
    onToggleDay: ((DaySection) -> Unit)?,
) {
    item(key = "d${section.day}", span = { GridItemSpan(maxLineSpan) }, contentType = "day") {
        val all = section.items.all { it.id in selection }
        val base =
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp)
                .semantics { heading() }
        Row(
            if (onToggleDay != null) base.toggleable(value = all, role = Role.Checkbox, onValueChange = { onToggleDay(section) }) else base,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(section.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (selection.isNotEmpty() && onToggleDay != null) {
                Icon(
                    painterResource(if (all) DesignR.drawable.ic_check_circle else DesignR.drawable.ic_radio_button_unchecked),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private fun LazyGridScope.cells(
    items: List<MediaItem>,
    selection: Set<Long>,
    selecting: Boolean,
    onOpen: (MediaItem) -> Unit,
    onToggle: (MediaItem) -> Unit,
    caption: ((MediaItem) -> String?)?,
    dragSelects: Boolean,
) {
    items(items, key = { it.id }, contentType = { "media" }) { item ->
        MediaCell(
            item = item,
            selected = item.id in selection,
            selecting = selecting,
            onClick = { if (selecting) onToggle(item) else onOpen(item) },
            onLongClick = { onToggle(item) },
            caption = caption?.invoke(item),
            dragSelects = dragSelects,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaCell(
    item: MediaItem,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    caption: String?,
    dragSelects: Boolean,
) {
    val selectLabel = stringResource(R.string.cd_select)
    // With the time: photos from the same day are otherwise the same to TalkBack.
    val date =
        android.text.format.DateUtils
            .formatDateTime(
                LocalContext.current,
                item.date,
                android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME,
            )
    val description =
        if (item.isVideo) {
            stringResource(
                R.string.cd_video,
                formatDuration(item.durationMillis),
                date,
            )
        } else {
            stringResource(R.string.cd_photo, date)
        }
    Box(
        Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(
                if (dragSelects) {
                    Modifier.clickable(
                        onClick = onClick,
                    )
                } else {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                },
            ).semantics(mergeDescendants = true) {
                contentDescription = description
                this.selected = selected
                // The grid handles the long-press (to drag-select); TalkBack still gets it as an action.
                if (dragSelects) onLongClick(label = selectLabel) { onLongClick().let { true } }
            },
    ) {
        val inset = if (selected) Modifier.padding(12.dp).clip(RoundedCornerShape(12.dp)) else Modifier
        AsyncImage(
            model = Thumbnail(item.uri, item.modified),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(inset),
        )
        if (item.isVideo) {
            Badge(Modifier.align(Alignment.BottomEnd)) {
                Text(formatDuration(item.durationMillis), style = MaterialTheme.typography.labelSmall)
            }
        }
        if (item.favorite) {
            Icon(
                painterResource(DesignR.drawable.ic_favorite_filled),
                contentDescription = stringResource(R.string.cd_favorite),
                tint = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).size(18.dp),
            )
        }
        if (caption != null) {
            Badge(Modifier.align(Alignment.TopStart)) { Text(caption, style = MaterialTheme.typography.labelSmall) }
        }
        if (selecting) {
            Icon(
                painterResource(if (selected) DesignR.drawable.ic_check_circle else DesignR.drawable.ic_radio_button_unchecked),
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.inverseOnSurface,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(
                            if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.scrim.copy(alpha = 0.3f),
                            RoundedCornerShape(50),
                        ),
            )
        }
    }
}

/** A small pill over a thumbnail, readable on any photo. */
@Composable
private fun Badge(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.75f),
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = RoundedCornerShape(50),
        modifier = modifier.padding(6.dp),
    ) {
        Box(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) { content() }
    }
}

/**
 * Press and hold an item, then drag: everything between it and the finger is selected (or
 * deselected, starting on a selected item; [DragSelect]). Near the top or bottom edge the grid
 * scrolls, so a selection can run past the screen.
 */
private class DragSelection(
    private val grid: LazyGridState,
) {
    var order: List<Long> = emptyList()
    var selection: Set<Long> = emptySet()
    var onSelect: (Set<Long>) -> Unit = {}
    private var anchor: Long? by mutableStateOf(null)

    /** A drag is selecting: the grid's own scrolling is off meanwhile, or it would take the drag. */
    val active: Boolean get() = anchor != null
    private var before: Set<Long> = emptySet()
    private var pointer = Offset.Zero

    /** Pixels a frame to scroll while the finger is near an edge; 0 otherwise. */
    var speed by mutableFloatStateOf(0f)
        private set

    private fun keyAt(at: Offset): Long? =
        grid.layoutInfo.visibleItemsInfo
            .firstOrNull { info ->
                at.x >= info.offset.x && at.x < info.offset.x + info.size.width &&
                    at.y >= info.offset.y && at.y < info.offset.y + info.size.height
            }?.key as? Long

    fun update() {
        val a = anchor ?: return
        keyAt(pointer)?.let { onSelect(DragSelect.selection(order, a, it, before)) }
    }

    /** A long press at [at]; true if it landed on an item. */
    fun start(at: Offset): Boolean {
        val key = keyAt(at) ?: return false
        anchor = key
        before = selection
        pointer = at
        update()
        return true
    }

    fun drag(
        at: Offset,
        height: Int,
        edge: Float,
        maxSpeed: Float,
    ) {
        if (anchor == null) return
        pointer = at
        speed =
            when {
                at.y < edge -> -maxSpeed * (1 - at.y / edge).coerceIn(0f, 1f)
                at.y > height - edge -> maxSpeed * (1 - (height - at.y) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
        update()
    }

    fun end() {
        anchor = null
        speed = 0f
    }
}

private fun Modifier.dragToSelect(
    drag: DragSelection,
    edge: Float,
    maxSpeed: Float,
    onStart: () -> Unit,
): Modifier =
    pointerInput(drag) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // Moving before the long press is a scroll: the grid takes it and this gives up.
            val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            if (!drag.start(press.position)) return@awaitEachGesture
            onStart()
            try {
                // The Initial pass sees each move before the grid does; consuming it keeps the
                // grid from scrolling (and the item from being clicked) while selecting.
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == press.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                    drag.drag(change.position, size.height, edge, maxSpeed)
                }
            } finally {
                drag.end()
            }
        }
    }
