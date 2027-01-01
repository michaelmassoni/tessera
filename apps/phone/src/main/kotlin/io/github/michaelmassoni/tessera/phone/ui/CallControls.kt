package io.github.michaelmassoni.tessera.phone.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.phone.R
import io.github.michaelmassoni.tessera.phone.call.CallInfo
import io.github.michaelmassoni.tessera.phone.engine.AudioInfo
import io.github.michaelmassoni.tessera.phone.engine.AudioRoute
import io.github.michaelmassoni.tessera.phone.engine.Route
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** The panel an ongoing call is controlled from: [content], then a wide button to hang up. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CallPanel(
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLargeIncreased,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            content()
            FilledIconButton(
                onClick = onHangUp,
                shapes = IconButtonDefaults.shapes(),
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth().height(BUTTON_HEIGHT),
            ) {
                Icon(
                    painterResource(DesignR.drawable.ic_call_end),
                    contentDescription = stringResource(R.string.hang_up),
                    modifier = Modifier.size(32.dp),
                )
            }
        }
    }
}

/** Mute, keypad, audio and hold. The one being pressed widens and its neighbours give way. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ActiveControls(
    call: CallInfo,
    audio: AudioInfo,
    actions: InCallActions,
    keypad: Boolean,
    onKeypad: () -> Unit,
) {
    val presses = remember { List(4) { MutableInteractionSource() } }
    ButtonGroup(
        // All four share the width, so there's never any overflow.
        overflowIndicator = {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth(),
    ) {
        presses.forEachIndexed { i, press ->
            customItem(
                buttonGroupContent = {
                    Box(Modifier.weight(1f).animateWidth(press)) {
                        when (i) {
                            0 -> {
                                CallToggle(DesignR.drawable.ic_mic_off, stringResource(R.string.mute), audio.muted, press) {
                                    actions.mute(!audio.muted)
                                }
                            }

                            1 -> {
                                CallToggle(DesignR.drawable.ic_dialpad, stringResource(R.string.keypad), keypad, press, onKeypad)
                            }

                            2 -> {
                                AudioButton(audio, actions, press)
                            }

                            else -> {
                                CallToggle(DesignR.drawable.ic_pause, stringResource(R.string.hold), call.holding, press) {
                                    actions.hold(call.id, !call.holding)
                                }
                            }
                        }
                    }
                },
                menuContent = {},
            )
        }
    }
}

/**
 * A second call while you're on one: decline it, or answer and end or hold the first. Buttons rather
 * than a swipe, as there's a choice to make.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WaitingControls(
    call: CallInfo,
    actions: InCallActions,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val presses = remember { List(3) { MutableInteractionSource() } }
    Surface(color = scheme.surfaceContainer, shape = MaterialTheme.shapes.extraLargeIncreased, modifier = modifier.fillMaxWidth()) {
        ButtonGroup(
            overflowIndicator = {},
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            presses.forEachIndexed { i, press ->
                customItem(
                    buttonGroupContent = {
                        Box(Modifier.weight(1f).animateWidth(press)) {
                            when (i) {
                                0 -> {
                                    CallAction(
                                        DesignR.drawable.ic_call_end,
                                        stringResource(R.string.decline),
                                        scheme.error,
                                        scheme.onError,
                                        press,
                                    ) {
                                        actions.decline(call.id)
                                    }
                                }

                                1 -> {
                                    CallAction(
                                        DesignR.drawable.ic_call,
                                        stringResource(R.string.end_and_answer),
                                        scheme.tertiary,
                                        scheme.onTertiary,
                                        press,
                                    ) { actions.endAndAnswer(call.id) }
                                }

                                else -> {
                                    CallAction(
                                        DesignR.drawable.ic_pause,
                                        stringResource(R.string.hold_and_answer),
                                        scheme.primary,
                                        scheme.onPrimary,
                                        press,
                                    ) { actions.answer(call.id) }
                                }
                            }
                        }
                    },
                    menuContent = {},
                )
            }
        }
    }
}

/** A pill in [container] that squares off while it's pressed, with its name below. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CallAction(
    icon: Int,
    label: String,
    container: Color,
    content: Color,
    press: MutableInteractionSource,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = content),
            interactionSource = press,
            modifier = Modifier.fillMaxWidth().height(BUTTON_HEIGHT),
        ) {
            Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(28.dp))
        }
        ButtonCaption(label)
    }
}

/** A button's name under it, for the eye only: the icon already says it to TalkBack. */
@Composable
private fun ButtonCaption(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 8.dp).clearAndSetSemantics { },
    )
}

/**
 * Speaker on and off, or, with a headset or Bluetooth connected, a button showing where audio
 * goes that opens the list of routes.
 */
@Composable
private fun AudioButton(
    audio: AudioInfo,
    actions: InCallActions,
    press: MutableInteractionSource,
) {
    if (!audio.needsPicker) {
        CallToggle(DesignR.drawable.ic_volume_up, stringResource(R.string.speaker), audio.speaker, press) {
            audio.toggleTarget()?.let { actions.route(it.id) }
        }
        return
    }
    var open by remember { mutableStateOf(false) }
    Box {
        CallToggle(
            routeIcon(audio.current),
            routeLabel(audio.available.firstOrNull { it.id == audio.currentId } ?: AudioRoute("", audio.current)),
            audio.current != Route.Earpiece,
            press,
        ) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.large) {
            audio.available.forEach { r ->
                DropdownMenuItem(
                    text = { Text(routeLabel(r)) },
                    leadingIcon = { Icon(painterResource(routeIcon(r.route)), contentDescription = null) },
                    trailingIcon = {
                        if (r.id == audio.currentId) {
                            Icon(painterResource(DesignR.drawable.ic_check), contentDescription = stringResource(R.string.route_selected))
                        }
                    },
                    onClick = {
                        open = false
                        actions.route(r.id)
                    },
                )
            }
        }
    }
}

private fun routeIcon(route: Route) =
    when (route) {
        Route.Earpiece -> DesignR.drawable.ic_phone_in_talk
        Route.Speaker -> DesignR.drawable.ic_volume_up
        Route.Bluetooth -> DesignR.drawable.ic_bluetooth
        Route.Wired, Route.Streaming -> DesignR.drawable.ic_headphones
    }

@Composable
private fun routeLabel(r: AudioRoute): String =
    r.name ?: stringResource(
        when (r.route) {
            Route.Earpiece -> R.string.route_phone
            Route.Speaker -> R.string.speaker
            Route.Bluetooth -> R.string.route_bluetooth
            Route.Wired -> R.string.route_headset
            Route.Streaming -> R.string.route_other
        },
    )

/** A pill that turns into a rounded square in the primary colour while it's on, with its name below. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CallToggle(
    icon: Int,
    label: String,
    checked: Boolean,
    press: MutableInteractionSource,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconToggleButton(
            checked = checked,
            onCheckedChange = { onClick() },
            shapes = IconButtonDefaults.toggleableShapes(checkedShape = MaterialTheme.shapes.largeIncreased),
            colors =
                IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            interactionSource = press,
            modifier = Modifier.fillMaxWidth().height(BUTTON_HEIGHT),
        ) {
            Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(28.dp))
        }
        ButtonCaption(label)
    }
}

/** Opens and closes the keypad in place, pushing what's around it aside. */
@Composable
internal fun KeypadReveal(
    visible: Boolean,
    content: @Composable () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible,
        enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
        exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
    ) { content() }
}

@Composable
internal fun InCallKeypad(
    onDigit: (Char) -> Unit,
    keyHeight: Dp,
    modifier: Modifier = Modifier,
) {
    KeypadGrid(
        onKey = { onDigit(it.first()) },
        onLongKey = { onDigit(it.first()) },
        keyHeight = keyHeight,
        wide = true,
        modifier = modifier.padding(bottom = 16.dp),
    )
}

private val BUTTON_HEIGHT = 72.dp
