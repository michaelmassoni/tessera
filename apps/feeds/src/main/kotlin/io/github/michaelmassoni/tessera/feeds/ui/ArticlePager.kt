package io.github.michaelmassoni.tessera.feeds.ui

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier

/**
 * The reader: swipe left for the next article in the list, right for the previous one. Settling on
 * an article opens it ([onPage] marks it read), as tapping it in the list would.
 */
@Composable
fun ArticlePager(
    pages: List<String>,
    open: String,
    onPage: (String) -> Unit,
    modifier: Modifier = Modifier,
    page: @Composable (String) -> Unit,
) {
    val pager = rememberPagerState(initialPage = pages.indexOf(open).coerceAtLeast(0)) { pages.size }
    val currentPages by rememberUpdatedState(pages)
    val currentOpen by rememberUpdatedState(open)
    val currentOnPage by rememberUpdatedState(onPage)
    // The list changed under the reader (a sync): stay on the open article.
    LaunchedEffect(pages, open) {
        val i = pages.indexOf(open)
        if (i >= 0 && i != pager.currentPage) pager.scrollToPage(i)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { i ->
            currentPages.getOrNull(i)?.let { if (it != currentOpen) currentOnPage(it) }
        }
    }
    HorizontalPager(pager, modifier, key = { pages[it] }, beyondViewportPageCount = 0) { i -> page(pages[i]) }
}
