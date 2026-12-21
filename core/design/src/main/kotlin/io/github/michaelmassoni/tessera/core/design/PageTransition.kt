package io.github.michaelmassoni.tessera.core.design

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The shared-transition scope of the [TesseraPageTransition] a composable is in, so an element
 * (album art, the search bar) can stay put or fly between pages. Locals, as the shared-element
 * docs recommend: otherwise both scopes would pass through every list and page.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Suppress("ComposeCompositionLocalUsage")
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** The page animation of the [TesseraPageTransition] a composable is in. */
@Suppress("ComposeCompositionLocalUsage")
val LocalPageAnimationScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** How a page change moves, from how deep each page is. */
enum class PageMove {
    /** Deeper (a list into an item): the new page slides in from the end. */
    Forward,

    /** Back up: the page slides away to the end and the one under it comes back. */
    Back,

    /** Between pages at the same level (tabs): a fade-through. */
    Across,
    ;

    companion object {
        fun of(
            fromDepth: Int,
            toDepth: Int,
        ): PageMove =
            when {
                toDepth > fromDepth -> Forward
                toDepth < fromDepth -> Back
                else -> Across
            }
    }
}

/** The transition for [move], timed by the theme's motion scheme. */
fun pageTransform(
    move: PageMove,
    motion: MotionScheme,
): ContentTransform =
    when (move) {
        // Material's shared axis X: both pages move a quarter-width the same way and cross-fade.
        PageMove.Forward, PageMove.Back -> {
            val sign = if (move == PageMove.Forward) 1 else -1
            (slideInHorizontally(motion.defaultSpatialSpec()) { sign * it / 4 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                (slideOutHorizontally(motion.defaultSpatialSpec()) { -sign * it / 4 } + fadeOut(motion.fastEffectsSpec()))
        }

        // Material's fade through: the old page fades out quickly, the new one fades in growing from 92%.
        PageMove.Across -> {
            (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultEffectsSpec(), initialScale = 0.92f)) togetherWith
                fadeOut(motion.fastEffectsSpec())
        }
    }

/**
 * Shows one page of an app at a time and animates between them the same way in every app:
 * deeper and back slide ([PageMove]), pages at the same depth (tabs) fade through.
 *
 * [depth] says how deep a page is: the top level (a tab) is 0, an item opened from it 1, and so on.
 * [across] marks changes that fade through whatever the depths (a tab picked from a deep page).
 * Given [onBack], the back gesture previews leaving the page (it shrinks with the swipe) and calls
 * [onBack] when released; a `BackHandler` inside a page (clearing a search, a selection) still
 * goes first. Inside, [LocalSharedTransitionScope] and [LocalPageAnimationScope] let an element
 * stay or move between pages: a [TesseraSearchTopBar] on both pages stays where it is.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun <S> TesseraPageTransition(
    targetState: S,
    depth: (S) -> Int,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    across: (from: S, to: S) -> Boolean = { _, _ -> false },
    contentKey: (S) -> Any? = { it },
    label: String = "page",
    content: @Composable AnimatedContentScope.(S) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val gesture = rememberBackPreview(onBack)
    SharedTransitionLayout(modifier) {
        AnimatedContent(
            targetState = targetState,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val move = if (across(initialState, targetState)) PageMove.Across else move(depth)
                pageTransform(move, motion)
            },
            contentKey = contentKey,
            label = label,
        ) { page ->
            // The page leaving after a back gesture keeps the size it shrank to as it slides away.
            val leaving = transition.targetState == EnterExitState.PostExit
            CompositionLocalProvider(
                LocalSharedTransitionScope provides this@SharedTransitionLayout,
                LocalPageAnimationScope provides this,
            ) {
                Box(Modifier.fillMaxSize().backPreview(gesture, leaving)) {
                    content(page)
                }
            }
        }
    }
}

private fun <S> AnimatedContentTransitionScope<S>.move(depth: (S) -> Int): PageMove = PageMove.of(depth(initialState), depth(targetState))

/** The state of a predictive back gesture on the shown page. */
private class BackPreview {
    // How far the gesture has gone, 0 to 1.
    val progress = Animatable(0f)

    // Where the page that was let go of had got to: it leaves at that size.
    var released by mutableFloatStateOf(0f)

    var edge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)
}

@Composable
private fun rememberBackPreview(onBack: (() -> Unit)?): BackPreview {
    val preview = remember { BackPreview() }
    val scope = rememberCoroutineScope()
    val motion = MaterialTheme.motionScheme
    val currentOnBack by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled = onBack != null) { events ->
        var done = false
        try {
            events.collect {
                preview.edge = it.swipeEdge
                preview.progress.snapTo(it.progress)
            }
            done = true
            preview.released = preview.progress.value
            preview.progress.snapTo(0f)
            currentOnBack?.invoke()
        } finally {
            // Cancelled: the page grows back.
            if (!done) scope.launch { preview.progress.animateTo(0f, motion.fastSpatialSpec()) }
        }
    }
    return preview
}

private fun Modifier.backPreview(
    preview: BackPreview,
    leaving: Boolean,
): Modifier =
    graphicsLayer {
        val p = if (leaving) preview.released else preview.progress.value
        if (p > 0f) {
            // Material's in-app predictive back: the page shrinks to 90%, moves away from the edge
            // the swipe started at and rounds its corners.
            val scale = 1f - 0.1f * p
            scaleX = scale
            scaleY = scale
            val away = if (preview.edge == BackEventCompat.EDGE_RIGHT) -1 else 1
            translationX = away * p * 24.dp.toPx()
            shape = RoundedCornerShape(32.dp * p)
            clip = true
        }
    }
