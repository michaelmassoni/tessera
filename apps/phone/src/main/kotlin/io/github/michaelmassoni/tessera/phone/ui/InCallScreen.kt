package io.github.michaelmassoni.tessera.phone.ui

import android.telecom.Call
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.Avatar
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.phone.R
import io.github.michaelmassoni.tessera.phone.call.CallFocus
import io.github.michaelmassoni.tessera.phone.call.CallInfo
import io.github.michaelmassoni.tessera.phone.engine.AudioInfo
import io.github.michaelmassoni.tessera.phone.engine.AudioRoute
import io.github.michaelmassoni.tessera.phone.engine.Dialpad
import io.github.michaelmassoni.tessera.phone.engine.Route
import io.github.michaelmassoni.tessera.phone.engine.formatTimer
import kotlinx.coroutines.delay
import io.github.michaelmassoni.tessera.core.design.R as DesignR

interface InCallActions {
    /** Answers; a call you're already on goes on hold. */
    fun answer(id: String)

    /** Ends the call you're on, then answers [id]. */
    fun endAndAnswer(id: String)

    fun decline(id: String)

    /** Declines and texts [message] to the caller (the default SMS app sends it). */
    fun declineWithMessage(
        id: String,
        message: String,
    ) {}

    fun hangUp(id: String)

    /** Places the call on the SIM at [index] of [CallInfo.simChoices]. */
    fun chooseSim(
        id: String,
        index: Int,
    ) {}

    fun hold(
        id: String,
        on: Boolean,
    )

    fun mute(on: Boolean)

    /** Switches call audio to the route with this id. */
    fun route(id: String)

    fun dtmf(
        id: String,
        digit: Char,
    )
}

/**
 * The call screen: who, state and timer, then answer/decline or the in-call controls. Side by side
 * where it's wider than it's tall (landscape, tablets), otherwise one above the other.
 */
@Composable
fun InCallScreen(
    calls: List<CallInfo>,
    audio: AudioInfo,
    actions: InCallActions,
    modifier: Modifier = Modifier,
    initialKeypad: Boolean = false,
) {
    // A ringing call takes over the screen; otherwise the call you're on (see CallFocus).
    val focus = CallFocus.pick(calls)
    val call = focus?.main
    val other = focus?.other?.takeIf { call?.ended == false }
    var keypadWanted by rememberSaveable { mutableStateOf(initialKeypad) }
    val keypad = keypadWanted && call != null && call.live && call.simChoices.isEmpty()
    BackHandler(enabled = keypad) { keypadWanted = false }
    // A Surface, not just a background: it also sets the content colour, so text that doesn't pick
    // its own colour is onSurface (light on dark in dark theme) rather than the default black.
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(
            Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (call == null) return@BoxWithConstraints
            val wide = maxWidth > maxHeight && maxWidth >= 560.dp
            val short = maxHeight < 600.dp
            val keyHeight = if (maxHeight < 720.dp) 52.dp else 64.dp
            val picture =
                when {
                    !short -> 160.dp
                    wide -> 96.dp
                    else -> null
                }
            val onDigit = { digit: Char -> actions.dtmf(call.id, digit) }
            val caller: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (other != null) OtherCall(other, call.ringing, onSwap = { actions.hold(other.id, false) })
                    Caller(call, picture.takeUnless { keypad }, details = !(keypad && short))
                }
            }
            val controls: @Composable () -> Unit = {
                when {
                    call.ended -> {}

                    call.ringing -> {
                        IncomingControls(call, waiting = other != null, actions)
                    }

                    else -> {
                        CallPanel(onHangUp = { actions.hangUp(call.id) }) {
                            if (call.simChoices.isNotEmpty()) {
                                SimChoice(call, actions)
                            } else {
                                if (!wide) KeypadReveal(keypad) { InCallKeypad(onDigit, keyHeight) }
                                ActiveControls(call, audio, actions, keypad, onKeypad = { keypadWanted = !keypad })
                            }
                        }
                    }
                }
            }
            // Both scroll, so large text or a small window can't push a button out of reach.
            if (wide) {
                Row(
                    Modifier.widthIn(max = 960.dp).fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.Center) {
                        caller()
                        KeypadReveal(keypad) { InCallKeypad(onDigit, keyHeight, Modifier.padding(top = 16.dp)) }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.Center) {
                        controls()
                    }
                }
            } else {
                Column(
                    Modifier.widthIn(max = 480.dp).fillMaxSize().verticalScroll(rememberScrollState()),
                    Arrangement.SpaceBetween,
                ) {
                    Box(Modifier.padding(top = if (short || keypad || other != null) 0.dp else 56.dp, bottom = 16.dp)) { caller() }
                    controls()
                }
            }
        }
    }
}

/** Who the call is with: their picture ([picture] wide, or none), name, number and the call's state. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Caller(
    call: CallInfo,
    picture: Dp?,
    details: Boolean,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (picture != null) CallerPicture(call, picture, Modifier.padding(top = 16.dp, bottom = 24.dp))
        Text(
            call.name ?: call.number.ifBlank { stringResource(R.string.unknown_number) },
            style = MaterialTheme.typography.headlineLargeEmphasized,
            textAlign = TextAlign.Center,
        )
        if (details) {
            listOfNotNull(call.number.takeIf { call.name != null }, call.location).forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (call.spam) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = CircleShape,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(DesignR.drawable.ic_report), contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(R.string.suspected_spam),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
        CallStatus(call)
    }
}

/**
 * The caller's photo or initials in an Expressive shape. Until the call connects, the same shape
 * turns slowly behind it; nothing is animated during the call itself.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CallerPicture(
    call: CallInfo,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialShapes.Cookie9Sided.toShape()
    val connecting = !call.active && !call.holding && !call.ended && call.simChoices.isEmpty()
    Box(modifier, contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            connecting,
            enter = fadeIn(MaterialTheme.motionScheme.slowEffectsSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.slowEffectsSpec()),
            modifier = Modifier.matchParentSize(),
        ) {
            val turn by rememberInfiniteTransition(label = "connecting").animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(TURN_MS, easing = LinearEasing)),
                label = "turn",
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        rotationZ = turn + 20f
                        scaleX = 1.16f
                        scaleY = 1.16f
                    }.background(MaterialTheme.colorScheme.surfaceContainerHighest, shape),
            )
        }
        Avatar(call.name, call.number, call.photoUri, size = size, shape = shape)
    }
}

private const val TURN_MS = 16_000

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CallStatus(call: CallInfo) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(call.connectedAt) {
        while (call.connectedAt > 0) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val timed = call.active && call.connectedAt > 0
    val text =
        when {
            call.ringing -> stringResource(R.string.state_incoming)
            call.holding -> stringResource(R.string.state_holding)
            call.ended -> stringResource(R.string.state_ended)
            timed -> formatTimer((now - call.connectedAt) / 1000)
            else -> stringResource(R.string.state_calling)
        }
    Text(
        text,
        // Digits of one width, so the centred timer doesn't shift every second.
        style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.primary,
        modifier =
            Modifier.padding(top = 8.dp).semantics {
                // TalkBack announces a change of state, but not every second of the timer.
                if (!timed) liveRegion = LiveRegionMode.Polite
            },
    )
}

/**
 * The other call: the one you're on while a new one rings, or the one on hold (tap Swap to go
 * back to it; the call you're on goes on hold).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OtherCall(
    other: CallInfo,
    ringing: Boolean,
    onSwap: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(if (other.holding) DesignR.drawable.ic_pause else DesignR.drawable.ic_phone_in_talk),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Column(Modifier.weight(1f).padding(start = 12.dp, top = 4.dp, bottom = 4.dp)) {
                Text(
                    other.name ?: other.number.ifBlank { stringResource(R.string.unknown_number) },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                Text(
                    stringResource(if (other.holding) R.string.state_holding else R.string.on_call),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!ringing && other.holding) {
                Button(onClick = onSwap, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.swap)) }
            }
        }
    }
}

/**
 * Answer and decline; with another call on the line, answering offers to hold it or end it
 * (a second call while you're on one).
 */
@Composable
private fun IncomingControls(
    call: CallInfo,
    waiting: Boolean,
    actions: InCallActions,
) {
    var replying by remember { mutableStateOf(false) }
    if (replying) {
        QuickReplyDialog(onSend = { text -> actions.declineWithMessage(call.id, text) }, onDismiss = { replying = false })
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // One call ringing: swipe, so a pocket can't answer it. A second call while on one keeps the
        // buttons, where Hold & answer and End & answer need choosing between.
        if (!waiting) {
            SwipeToAnswer(onAnswer = { actions.answer(call.id) }, onDecline = { actions.decline(call.id) })
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                RoundAction(
                    DesignR.drawable.ic_call_end,
                    stringResource(R.string.decline),
                    MaterialTheme.colorScheme.error,
                    MaterialTheme.colorScheme.onError,
                ) {
                    actions.decline(call.id)
                }
                if (waiting) {
                    RoundAction(
                        DesignR.drawable.ic_call,
                        stringResource(R.string.end_and_answer),
                        MaterialTheme.colorScheme.tertiary,
                        MaterialTheme.colorScheme.onTertiary,
                    ) {
                        actions.endAndAnswer(call.id)
                    }
                }
                RoundAction(
                    if (waiting) DesignR.drawable.ic_pause else DesignR.drawable.ic_call,
                    stringResource(if (waiting) R.string.hold_and_answer else R.string.answer),
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.onPrimary,
                ) {
                    actions.answer(call.id)
                }
            }
        }
        // Decline with a text: only for a number that can get one.
        if (call.number.any(Char::isDigit) && !waiting) {
            TextButton(onClick = { replying = true }, modifier = Modifier.padding(top = 16.dp)) {
                Icon(painterResource(DesignR.drawable.ic_chat), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.reply_with_message))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RoundAction(
    icon: Int,
    label: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = content),
            modifier = Modifier.size(72.dp),
        ) {
            Icon(painterResource(icon), contentDescription = label)
        }
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp).clearAndSetSemantics { })
    }
}

/** The 3×4 dialpad, with letters under the digits. */
@Composable
fun KeypadGrid(
    onKey: (String) -> Unit,
    onLongKey: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** When set, a long press on 1 calls voicemail (the dialler's keypad, while it's empty). */
    onVoicemail: (() -> Unit)? = null,
    keyHeight: Dp = 64.dp,
    /** The dialler's keys share the width (wide pills); the in-call keys are a fixed size. */
    wide: Boolean = false,
    keyColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Dialpad.keys.chunked(3).forEach { row ->
            Row(
                if (wide) Modifier.fillMaxWidth() else Modifier,
                horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 16.dp),
            ) {
                row.forEach { key ->
                    DialKey(
                        key,
                        onKey,
                        onLongKey,
                        onVoicemail.takeIf { key == Dialpad.VOICEMAIL_KEY },
                        if (wide) Modifier.weight(1f).height(keyHeight) else Modifier.size(width = 88.dp, height = keyHeight),
                        keyColor,
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DialKey(
    key: String,
    onKey: (String) -> Unit,
    onLongKey: (String) -> Unit,
    onVoicemail: (() -> Unit)?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    androidx.compose.material3.Surface(
        shape = CircleShape,
        color = color,
        modifier =
            modifier
                .combinedClickable(
                    onClick = { onKey(key) },
                    onLongClickLabel = if (onVoicemail != null) stringResource(R.string.call_voicemail) else null,
                    onLongClick = { if (onVoicemail != null) onVoicemail() else onLongKey(Dialpad.longPress(key)) },
                ),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(key, style = MaterialTheme.typography.headlineSmall)
            val letters = Dialpad.letters(key)
            if (onVoicemail != null) {
                Icon(
                    painterResource(R.drawable.ic_voicemail),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            } else if (letters.isNotEmpty()) {
                Text(
                    letters,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private object NoInCallActions : InCallActions {
    override fun answer(id: String) = Unit

    override fun endAndAnswer(id: String) = Unit

    override fun decline(id: String) = Unit

    override fun hangUp(id: String) = Unit

    override fun hold(
        id: String,
        on: Boolean,
    ) = Unit

    override fun mute(on: Boolean) = Unit

    override fun route(id: String) = Unit

    override fun dtmf(
        id: String,
        digit: Char,
    ) = Unit
}

private fun previewCall(state: Int) = CallInfo("1", "+61 412 345 678", "Ada Lovelace", null, state, 0, incoming = true)

// Both themes are checked (TesseraPreviews includes dark): text here must never fall back to black.
@TesseraPreviews
@Composable
private fun RingingPreview() {
    TesseraTheme(dynamicColor = false) {
        InCallScreen(listOf(previewCall(Call.STATE_RINGING)), AudioInfo(), NoInCallActions)
    }
}

// Dual SIM set to ask every time: pick the SIM.
@TesseraPreviews
@Composable
private fun SimChoicePreview() {
    TesseraTheme(dynamicColor = false) {
        InCallScreen(
            listOf(previewCall(Call.STATE_SELECT_PHONE_ACCOUNT).copy(incoming = false, simChoices = listOf("Telstra", "Vodafone"))),
            AudioInfo(),
            NoInCallActions,
        )
    }
}

/** On hold rather than active, so the screenshot has no running timer. */
@TesseraPreviews
@Composable
private fun ActiveCallPreview() {
    TesseraTheme(dynamicColor = false) {
        InCallScreen(
            listOf(previewCall(Call.STATE_HOLDING)),
            AudioInfo(
                muted = true,
                current = Route.Bluetooth,
                currentId = "bt",
                available =
                    listOf(
                        AudioRoute("ear", Route.Earpiece),
                        AudioRoute("spk", Route.Speaker),
                        AudioRoute("bt", Route.Bluetooth, "Pixel Buds"),
                    ),
            ),
            NoInCallActions,
        )
    }
}

/** The keypad open during a call; the other controls stay in reach. */
@TesseraPreviews
@Composable
private fun KeypadPreview() {
    TesseraTheme(dynamicColor = false) {
        InCallScreen(listOf(previewCall(Call.STATE_HOLDING)), AudioInfo(), NoInCallActions, initialKeypad = true)
    }
}

private fun previewOther(state: Int) = CallInfo("2", "+61 398 765 432", "Grace Hopper", null, state, 0, incoming = false)

/** A second call ringing while you're on one: hold or end the first. */
@TesseraPreviews
@Composable
private fun CallWaitingPreview() {
    TesseraTheme(dynamicColor = false) {
        InCallScreen(listOf(previewOther(Call.STATE_ACTIVE), previewCall(Call.STATE_RINGING)), AudioInfo(), NoInCallActions)
    }
}

/** Two calls, one on hold (Swap). The one you're on is dialling, so there's no running timer. */
@TesseraPreviews
@Composable
private fun OnHoldPreview() {
    TesseraTheme(dynamicColor = false) {
        InCallScreen(listOf(previewOther(Call.STATE_HOLDING), previewCall(Call.STATE_DIALING)), AudioInfo(), NoInCallActions)
    }
}

/** Quick replies when declining a call, and a reply of your own. */
@Composable
private fun QuickReplyDialog(
    onSend: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val replies =
        listOf(
            stringResource(R.string.reply_cant_talk),
            stringResource(R.string.reply_call_back),
            stringResource(R.string.reply_call_later),
            stringResource(R.string.reply_on_my_way),
        )
    var writing by remember { mutableStateOf(false) }
    val own = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reply_with_message)) },
        text = {
            Column {
                if (writing) {
                    TesseraTextField(
                        state = own,
                        label = { Text(stringResource(R.string.reply_write)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    replies.forEach { r ->
                        Text(
                            r,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        onDismiss()
                                        onSend(r)
                                    }.padding(vertical = 14.dp),
                        )
                    }
                    Text(
                        stringResource(R.string.reply_write),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { writing = true }.padding(vertical = 14.dp),
                    )
                }
            }
        },
        confirmButton = {
            if (writing) {
                TextButton(onClick = {
                    onDismiss()
                    onSend(own.text.toString())
                }, enabled = own.text.isNotBlank()) { Text(stringResource(R.string.reply_send)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** "Call with": one button per SIM; the end button below cancels (a dual-SIM phone set to ask every time). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SimChoice(
    call: CallInfo,
    actions: InCallActions,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.call_with), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 16.dp))
        call.simChoices.forEachIndexed { i, label ->
            Button(
                onClick = { actions.chooseSim(call.id, i) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 56.dp),
            ) {
                Icon(painterResource(DesignR.drawable.ic_sim_card), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(label)
            }
        }
    }
}
