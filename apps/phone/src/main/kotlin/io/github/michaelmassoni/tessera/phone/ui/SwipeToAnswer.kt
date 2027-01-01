package io.github.michaelmassoni.tessera.phone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.michaelmassoni.tessera.phone.R
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Answering an incoming call by swiping (docs/phone.md, Swipe to answer): one call button to drag up
 * to answer or down to decline, so a stray touch in a pocket can't pick up. Let go before the
 * threshold and it springs back; a tap only says what to do. TalkBack gets Answer and Decline as
 * actions.
 *
 * It sits in a panel with [content] below. The button nudges upwards until it's touched, then squares
 * off and the panel takes on the colour of what letting go would do.
 */
@Composable
internal fun SwipeToAnswer(
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { THRESHOLD.toPx() }
    var hinted by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val answerLabel = stringResource(R.string.answer)
    val declineLabel = stringResource(R.string.decline)
    val scheme = MaterialTheme.colorScheme
    // How far towards answering (negative, up) or declining (positive, down), from -1 to 1.
    val progress = (offset.value / threshold).coerceIn(-1f, 1f)
    val container =
        when {
            progress < 0 -> lerp(scheme.primaryContainer, scheme.primary, -progress)
            else -> lerp(scheme.primaryContainer, scheme.error, progress)
        }
    val iconColor =
        when {
            progress < -0.5f -> scheme.onPrimary
            progress > 0.5f -> scheme.onError
            else -> scheme.onPrimaryContainer
        }
    val panel = lerp(scheme.surfaceContainer, if (progress < 0) scheme.primaryContainer else scheme.errorContainer, abs(progress))
    val nudge by rememberInfiniteTransition(label = "nudge").animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec =
            infiniteRepeatable(
                keyframes {
                    durationMillis = NUDGE_MS
                    0f at 0 using FastOutSlowInEasing
                    1f at NUDGE_MS / 4 using FastOutSlowInEasing
                    0f at NUDGE_MS / 2
                },
            ),
        label = "nudge",
    )
    // The labels make way for the button, which passes over them.
    val fading = Modifier.graphicsLayer { alpha = 1f - abs(progress) }
    // Not a Surface: it would clip the button, which is dragged out over the panel's edge.
    Column(
        modifier
            .fillMaxWidth()
            .background(panel, MaterialTheme.shapes.extraLargeIncreased)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Above the content, which the button passes over on its way down.
        Column(
            Modifier.zIndex(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painterResource(DesignR.drawable.ic_expand_less),
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = fading,
            )
            Text(
                stringResource(if (hinted) R.string.swipe_hint else R.string.swipe_up_to_answer),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
                modifier = fading,
            )
            Box(
                Modifier
                    .zIndex(1f)
                    .offset {
                        val rest = if (offset.value == 0f && !hinted) -nudge * NUDGE.toPx() else 0f
                        IntOffset(0, (offset.value + rest).roundToInt())
                    }.size(88.dp)
                    // A circle at rest, squarer the further it goes, like a toggle that's on.
                    .clip(RoundedCornerShape(percent = (50 - 20 * abs(progress)).roundToInt()))
                    .background(container)
                    .semantics {
                        contentDescription = answerLabel
                        customActions =
                            listOf(
                                CustomAccessibilityAction(answerLabel) {
                                    onAnswer()
                                    true
                                },
                                CustomAccessibilityAction(declineLabel) {
                                    onDecline()
                                    true
                                },
                            )
                    }.clickable { hinted = true }
                    .pointerInput(Unit) {
                        // Not detectVerticalDragGestures: it leaves out the movement of the release itself, so a
                        // quick swipe past the threshold could count as short of it and spring back.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            // Kept here as well as in offset, which a coroutine updates a little later.
                            var dragged = offset.value

                            fun dragBy(amount: Float) {
                                if (done) return
                                dragged = (dragged + amount).coerceIn(-threshold * 1.2f, threshold * 1.2f)
                                val to = dragged
                                scope.launch { offset.snapTo(to) }
                            }
                            val drag =
                                awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                                    change.consume()
                                    dragBy(over)
                                } ?: return@awaitEachGesture
                            val released =
                                verticalDrag(drag.id) {
                                    dragBy(it.positionChange().y)
                                    it.consume()
                                }
                            if (released) {
                                currentEvent.changes
                                    .firstOrNull { it.changedToUpIgnoreConsumed() }
                                    ?.let { dragBy(it.positionChangeIgnoreConsumed().y) }
                            }
                            when {
                                done -> {}

                                released && dragged <= -threshold -> {
                                    done = true
                                    onAnswer()
                                }

                                released && dragged >= threshold -> {
                                    done = true
                                    onDecline()
                                }

                                else -> {
                                    if (released && abs(dragged) < threshold / 4) hinted = true
                                    scope.launch { offset.animateTo(0f, spring()) }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(DesignR.drawable.ic_call),
                    contentDescription = null,
                    tint = iconColor,
                    // Rolls over to hanging up on the way down.
                    modifier = Modifier.size(36.dp).graphicsLayer { rotationZ = HANG_UP_TURN * progress.coerceAtLeast(0f) },
                )
            }
            Text(
                stringResource(R.string.swipe_down_to_decline),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
                modifier = fading,
            )
            Icon(
                painterResource(DesignR.drawable.ic_expand_more),
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = fading,
            )
        }
        content()
    }
}

private val THRESHOLD = 120.dp
private val NUDGE = 10.dp
private const val NUDGE_MS = 2_000
private const val HANG_UP_TURN = 135f
