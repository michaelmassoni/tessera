package io.github.michaelmassoni.tessera.gallery.engine

import kotlin.math.max
import kotlin.math.min

/**
 * Press, hold and drag across the grid to select many at once (as Google Photos does). Pure, so it
 * is unit tested.
 */
object DragSelect {
    /**
     * The selection while dragging from [anchor] (where the press started) to [current], over the
     * items in display [order]. Starting on an unselected item selects everything between the
     * two; starting on a selected one deselects it. Dragging back undoes what the drag added or
     * removed beyond the finger; [before] (the selection when the press started) is otherwise kept.
     */
    fun selection(
        order: List<Long>,
        anchor: Long,
        current: Long,
        before: Set<Long>,
    ): Set<Long> {
        val a = order.indexOf(anchor)
        val c = order.indexOf(current)
        if (a < 0 || c < 0) return before
        val range = order.subList(min(a, c), max(a, c) + 1)
        return if (anchor in before) before - range.toSet() else before + range
    }
}
