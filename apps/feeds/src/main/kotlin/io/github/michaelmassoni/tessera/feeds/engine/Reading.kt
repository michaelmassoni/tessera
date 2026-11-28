package io.github.michaelmassoni.tessera.feeds.engine

/** The articles the reader swipes through. Pure, so it is unit tested. */
object Reading {
    /**
     * The list's order as it was when [open] was opened, less articles since removed (a sync or
     * clean-up). An article that isn't in the list (opened from a notification or the widget, in
     * another feed) is read on its own.
     */
    fun pages(
        open: String,
        order: List<String>,
        existing: Set<String>,
    ): List<String> {
        val pages = order.filter { it in existing }
        return if (open in pages) pages else listOf(open)
    }
}
