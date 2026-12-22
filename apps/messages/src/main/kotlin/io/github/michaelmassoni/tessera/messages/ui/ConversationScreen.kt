package io.github.michaelmassoni.tessera.messages.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import io.github.michaelmassoni.tessera.messages.R
import io.github.michaelmassoni.tessera.messages.data.copyCode
import io.github.michaelmassoni.tessera.messages.engine.Attachment
import io.github.michaelmassoni.tessera.messages.engine.Codes
import io.github.michaelmassoni.tessera.messages.engine.Grouping
import io.github.michaelmassoni.tessera.messages.engine.Message
import io.github.michaelmassoni.tessera.messages.engine.MessageLink
import io.github.michaelmassoni.tessera.messages.engine.MessageLinks
import io.github.michaelmassoni.tessera.messages.engine.Reactions
import io.github.michaelmassoni.tessera.messages.engine.Row
import io.github.michaelmassoni.tessera.messages.engine.Sim
import io.github.michaelmassoni.tessera.messages.engine.Sims
import io.github.michaelmassoni.tessera.messages.engine.SmsLength
import kotlinx.coroutines.launch
import java.time.ZoneId
import io.github.michaelmassoni.tessera.core.design.R as DesignR

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ConversationScreen(
    thread: OpenThread,
    state: MessagesState,
    actions: MessagesActions,
    showBack: Boolean,
    onForward: (String) -> Unit,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val names = state.names
    val group = thread.addresses.size > 1
    val title = thread.addresses.joinToString { names[it] ?: it }
    val locale = LocalConfiguration.current.locales[0]
    val rows = remember(thread.messages) { Grouping.rows(thread.messages, ZoneId.systemDefault()).asReversed() }
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable(thread.threadId) { mutableStateOf(emptySet<String>()) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(selected.isNotEmpty()) { selected = emptySet() }
    val chosen = thread.messages.filter { it.id in selected }
    val chosenText = chosen.joinToString("\n") { it.body }
    val chrome = MaterialTheme.colorScheme.surfaceContainer
    val now = LocalNow.current()
    // The newest message you sent: it alone says whether it was delivered.
    val newestOut =
        remember(thread.messages) {
            thread.messages
                .filter { it.outgoing }
                .maxByOrNull { it.date }
                ?.id
        }

    Scaffold(
        modifier = modifier,
        containerColor = chrome,
        topBar = {
            if (selected.isNotEmpty()) {
                TopAppBar(
                    title = { Text(selected.size.toString()) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    navigationIcon = {
                        IconButton(onClick = {
                            selected = emptySet()
                        }) {
                            Icon(
                                painterResource(DesignR.drawable.ic_close),
                                contentDescription = stringResource(R.string.clear_selection),
                            )
                        }
                    },
                    actions = {
                        if (chosenText.isNotBlank()) {
                            IconButton(onClick = {
                                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(title, chosenText))) }
                                selected = emptySet()
                            }) {
                                Icon(
                                    painterResource(DesignR.drawable.ic_content_copy),
                                    contentDescription = stringResource(R.string.copy),
                                )
                            }
                            IconButton(onClick = {
                                actions.share(chosenText)
                                selected = emptySet()
                            }) { Icon(painterResource(DesignR.drawable.ic_share), contentDescription = stringResource(R.string.share)) }
                            IconButton(onClick = {
                                selected = emptySet()
                                onForward(chosenText)
                            }) { Icon(painterResource(DesignR.drawable.ic_forward), contentDescription = stringResource(R.string.forward)) }
                        }
                        // One message with text: pick out part of it to copy.
                        if (chosen.singleOrNull()?.body?.isNotBlank() == true) {
                            IconButton(onClick = { dialog = DIALOG_SELECT_TEXT }) {
                                Icon(
                                    painterResource(DesignR.drawable.ic_select_all),
                                    contentDescription = stringResource(R.string.select_text),
                                )
                            }
                        }
                        if (chosen.size == 1) {
                            IconButton(onClick = {
                                dialog = DIALOG_DETAILS
                            }) { Icon(painterResource(DesignR.drawable.ic_info), contentDescription = stringResource(R.string.details)) }
                        }
                        IconButton(onClick = { dialog = if (state.isDefault) DIALOG_DELETE else DIALOG_NEEDS_DEFAULT }) {
                            Icon(painterResource(DesignR.drawable.ic_delete), contentDescription = stringResource(R.string.delete))
                        }
                    },
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = chrome, scrolledContainerColor = chrome),
                    title = {
                        // Their picture and name: tap for the conversation's details.
                        val one = thread.addresses.singleOrNull()
                        Row(
                            Modifier
                                .clip(MaterialTheme.shapes.large)
                                .clickable(onClickLabel = stringResource(R.string.open_details), role = Role.Button, onClick = onDetails)
                                .padding(end = 8.dp)
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(
                                one?.let { names[it] },
                                key = one ?: "group:${thread.threadId}",
                                group = group,
                                photo = one?.let { state.largePhotos[it] ?: state.photos[it] },
                            )
                            Text(
                                title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(start = 16.dp),
                            )
                        }
                    },
                    navigationIcon = {
                        if (showBack) {
                            IconButton(onClick = actions::close) {
                                Icon(painterResource(DesignR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                            }
                        }
                    },
                    actions = {
                        // One person with a phone number: call them (the phone app opens with the number).
                        val number = thread.addresses.singleOrNull()?.takeIf { a -> a.count(Char::isDigit) >= 3 }
                        if (number != null) {
                            val context = LocalContext.current
                            IconButton(onClick = { dial(context, "tel:$number") }) {
                                Icon(painterResource(DesignR.drawable.ic_call), contentDescription = stringResource(R.string.call, title))
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        Sheet(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .padding(start = padding.calculateStartPadding(direction), end = padding.calculateEndPadding(direction)),
        ) {
            Column(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()).imePadding()) {
                if (!thread.loaded && thread.threadId != null) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                } else {
                    val listState = rememberLazyListState()
                    // The newest message is item 0 (the list is reversed). When one arrives, a reversed list
                    // stays on what was showing, leaving it just out of sight: follow it if you sent it, or
                    // if you were already at the bottom.
                    val newest = thread.messages.maxByOrNull { it.date }
                    LaunchedEffect(newest?.key) {
                        if (newest != null && (newest.outgoing || listState.firstVisibleItemIndex <= 1)) listState.animateScrollToItem(0)
                    }
                    val scrolledBack by remember { derivedStateOf { listState.firstVisibleItemIndex > JUMP_AFTER_ROWS } }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = listState,
                            reverseLayout = true,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            items(rows, key = { r -> if (r is Row.Bubble) r.message.key else "h" + (r as Row.Header).at }) { row ->
                                // New bubbles fade in and the rest slide up to make room.
                                Box(Modifier.animateItem()) {
                                    when (row) {
                                        is Row.Header -> {
                                            Text(
                                                headerTime(context, row.at, now, locale),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp),
                                            )
                                        }

                                        is Row.Bubble -> {
                                            val id = row.message.id
                                            val isSelected = id in selected
                                            val toggle = { selected = if (isSelected) selected - id else selected + id }
                                            // A failed message: tapping it sends it again.
                                            val retry = row.message.failed
                                            Bubble(
                                                row,
                                                time = DateUtils.formatDateTime(context, row.message.date, DateUtils.FORMAT_SHOW_TIME),
                                                sender =
                                                    if (group &&
                                                        !row.message.outgoing
                                                    ) {
                                                        row.message.sender?.let { names[it] ?: it }
                                                    } else {
                                                        null
                                                    },
                                                selected = isSelected,
                                                newestOut = id == newestOut,
                                                tapShowsTime = selected.isEmpty() && !retry,
                                                onClick = {
                                                    when {
                                                        selected.isNotEmpty() -> toggle()
                                                        retry -> actions.retry(id)
                                                    }
                                                },
                                                selecting = selected.isNotEmpty(),
                                                onLongClick = toggle,
                                                actions = actions,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            scrolledBack,
                            enter = fadeIn() + scaleIn(),
                            exit = fadeOut() + scaleOut(),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                        ) {
                            SmallFloatingActionButton(
                                onClick = { scope.launch { listState.animateScrollToItem(0) } },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                shape = CircleShape,
                            ) {
                                Icon(
                                    painterResource(DesignR.drawable.ic_arrow_downward),
                                    contentDescription = stringResource(R.string.jump_to_latest),
                                )
                            }
                        }
                    }
                }
                Composer(thread, state.sims, actions)
            }
        }
    }

    when (dialog) {
        DIALOG_NEEDS_DEFAULT -> {
            NeedsDefaultDialog(onDismiss = { dialog = null }, onMakeDefault = actions::makeDefault)
        }

        DIALOG_DELETE -> {
            ConfirmDialog(
                title = stringResource(if (selected.size == 1) R.string.delete_message else R.string.delete_messages),
                text = null,
                confirm = stringResource(R.string.delete),
                onDismiss = { dialog = null },
            ) {
                // A message's reactions came as texts of their own: they go with it.
                val reactionIds = thread.messages.filter { it.id in selected }.flatMap { m -> m.reactions.map { it.messageId } }
                actions.deleteMessages(selected + reactionIds)
                selected = emptySet()
            }
        }

        DIALOG_DETAILS -> {
            chosen.singleOrNull()?.let { m -> Details(m, thread, names, state.sims) { dialog = null } } ?: run { dialog = null }
        }

        DIALOG_SELECT_TEXT -> {
            chosen.singleOrNull()?.let { m -> SelectTextDialog(m.body) { dialog = null } } ?: run { dialog = null }
        }
    }
}

private const val DIALOG_NEEDS_DEFAULT = "needs_default"

/** Scrolled back this many rows from the newest: offer a way back down. */
private const val JUMP_AFTER_ROWS = 6
private const val DIALOG_DELETE = "delete"
private const val DIALOG_DETAILS = "details"
private const val DIALOG_SELECT_TEXT = "select_text"

@Composable
private fun Details(
    m: Message,
    thread: OpenThread,
    names: Map<String, String>,
    sims: Sims,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val who =
        (if (m.outgoing) thread.addresses else listOfNotNull(m.sender ?: thread.addresses.firstOrNull())).joinToString { a ->
            names[a]?.let { "$it ($a)" }
                ?: a
        }
    val time =
        DateUtils.formatDateTime(
            context,
            m.date,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR,
        )
    val type = stringResource(if (m.id.startsWith("m")) R.string.type_mms else R.string.type_sms)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.details)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.detail_type, type))
                Text(stringResource(if (m.outgoing) R.string.detail_to else R.string.detail_from, who))
                Text(stringResource(if (m.outgoing) R.string.detail_sent else R.string.detail_received, time))
                if (sims.choice) sims.byId(m.sim)?.let { Text(stringResource(R.string.detail_sim, it.name)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}

@Composable
private fun Bubble(
    row: Row.Bubble,
    time: String,
    sender: String?,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    actions: MessagesActions,
    // Messages are being selected: a tap or long-press selects, even on a link.
    selecting: Boolean = false,
    // The newest message you sent: shows whether it was delivered.
    newestOut: Boolean = false,
    // A tap shows the message's time (or hides it again) instead of calling onClick.
    tapShowsTime: Boolean = false,
) {
    val m = row.message
    var showTime by remember { mutableStateOf(false) }
    // The whole row takes the touch, but the press ripple is drawn on the bubble, in its shape.
    val interaction = remember { MutableInteractionSource() }
    val shape = bubbleShape(m.outgoing, first = row.firstInGroup, last = row.lastInGroup)
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    // Long-press on a link, email or number: a menu to copy or open it. Anywhere else: select the message.
    val links = remember(m.body) { MessageLinks.find(m.body) }
    var pressAt by remember { mutableStateOf(Offset.Zero) }
    var bubbleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var textCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var linkMenu by remember { mutableStateOf<MessageLink?>(null) }
    val openLabel = stringResource(R.string.open_item)
    val copyLabel = stringResource(R.string.copy_item)

    fun linkPressed(): MessageLink? {
        val outer = bubbleCoords ?: return null
        val inner = textCoords?.takeIf { it.isAttached } ?: return null
        val layout = textLayout ?: return null
        val local = inner.localPositionOf(outer, pressAt)
        if (local.x < 0 || local.y < 0 || local.x > inner.size.width || local.y > inner.size.height) return null
        val offset = layout.getOffsetForPosition(local)
        return links.firstOrNull { offset in it.start until it.end }
    }
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bubbleCoords = it }
            // Where the finger went down (watched, not taken: selecting still works).
            .pointerInput(Unit) {
                awaitEachGesture { pressAt = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position }
            }.combinedClickable(
                interactionSource = interaction,
                indication = null,
                // The bubble handles its links: a tap opens one, a long-press offers to copy it.
                onClick = {
                    val link = if (selecting) null else linkPressed()
                    when {
                        link != null -> openLink(context, link)
                        tapShowsTime -> showTime = !showTime
                        else -> onClick()
                    }
                },
                onClickLabel = if (tapShowsTime) stringResource(R.string.show_time) else null,
                onLongClick = { (if (selecting) null else linkPressed())?.let { linkMenu = it } ?: onLongClick() },
                onLongClickLabel = stringResource(R.string.select),
            ).semantics {
                this.selected = selected
                // TalkBack can't touch a link inside the bubble: each gets Open and Copy actions.
                customActions =
                    links.flatMap { link ->
                        val shown = m.body.substring(link.start, link.end)
                        listOf(
                            CustomAccessibilityAction(openLabel.format(shown)) {
                                openLink(context, link)
                                true
                            },
                            CustomAccessibilityAction(copyLabel.format(shown)) {
                                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(shown, copyValue(link, shown)))) }
                                true
                            },
                        )
                    }
            },
        horizontalAlignment = if (m.outgoing) Alignment.End else Alignment.Start,
    ) {
        // A run of messages from one side sits close together, a gap before the next run.
        if (row.firstInGroup) Spacer(Modifier.height(6.dp))
        if (sender != null && row.firstInGroup) {
            Text(
                sender,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
            )
        }
        // Yours and theirs differ by colour; the text is the same plain colour on both.
        Surface(
            color =
                when {
                    selected -> scheme.tertiaryContainer
                    m.outgoing -> scheme.primaryContainer
                    else -> scheme.surfaceContainerHigh
                },
            contentColor = if (selected) scheme.onTertiaryContainer else scheme.onSurface,
            shape = shape,
            modifier = Modifier.widthIn(max = 320.dp).clip(shape).indication(interaction, ripple()),
        ) {
            Column {
                // A tap on a failed message's picture sends it again, like the rest of the bubble.
                m.attachments.forEach { a -> AttachmentView(a, actions, enabled = !selected && !(m.failed && a.isImage)) }
                // A picture with no text has no text area (it left an empty band under the picture).
                val label = m.hasMedia && m.attachments.isEmpty()
                if (m.downloadable || label || m.body.isNotEmpty()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        if (m.downloadable) {
                            Text(stringResource(R.string.picture_not_downloaded), style = MaterialTheme.typography.bodyMedium)
                            FilledTonalButton(onClick = { actions.download(m.id) }, modifier = Modifier.padding(top = 6.dp)) {
                                Icon(
                                    painterResource(DesignR.drawable.ic_download),
                                    contentDescription = null,
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                                Text(stringResource(R.string.download))
                            }
                        }
                        if (label) {
                            Text(
                                stringResource(R.string.picture_message),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        if (m.body.isNotEmpty()) {
                            Box {
                                Text(
                                    linked(m.body),
                                    style = messageText(),
                                    onTextLayout = { textLayout = it },
                                    modifier = Modifier.onGloballyPositioned { textCoords = it },
                                )
                                linkMenu?.let { link -> LinkMenu(link, m.body.substring(link.start, link.end)) { linkMenu = null } }
                            }
                        }
                    }
                }
            }
        }
        val reactions = remember(m.reactions) { Reactions.summary(m.reactions) }
        if (reactions.isNotEmpty()) ReactionChip(reactions)
        // A one-time code in a received text: copy just the code.
        val code = remember(m.body, m.outgoing) { if (m.outgoing) null else Codes.find(m.body) }
        if (code != null && !selecting) {
            AssistChip(
                onClick = { copyCode(context, code) },
                label = { Text(stringResource(R.string.copy_code_value, code)) },
                leadingIcon = {
                    Icon(painterResource(DesignR.drawable.ic_content_copy), contentDescription = null, modifier = Modifier.size(18.dp))
                },
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        // Times are in the headers; a message's own shows when tapped. Trouble and delivery always show.
        val delivered = m.delivered && newestOut
        if (showTime || m.failed || m.pending || delivered) {
            Text(
                when {
                    m.failed -> stringResource(R.string.not_sent_retry)
                    m.pending -> stringResource(R.string.sending)
                    m.delivered -> stringResource(R.string.delivered_at, time)
                    else -> time
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (m.failed) scheme.error else scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/** The reactions on a message, in a pill that tucks under the bubble's bottom edge. */
@Composable
private fun ReactionChip(reactions: List<Pair<String, Int>>) {
    val text = reactions.joinToString(" ") { (emoji, count) -> if (count > 1) "$emoji $count" else emoji }
    val description = stringResource(R.string.reactions_description, text)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = CircleShape,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.surface),
        modifier =
            Modifier
                .padding(horizontal = 10.dp)
                // Overlap the bubble by a few dp without leaving the same gap below.
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val overlap = REACTION_OVERLAP.roundToPx()
                    layout(placeable.width, placeable.height - overlap) { placeable.place(0, -overlap) }
                }.clearAndSetSemantics { contentDescription = description },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

private val REACTION_OVERLAP = 6.dp

@Composable
private fun AttachmentView(
    a: Attachment,
    actions: MessagesActions,
    enabled: Boolean,
) {
    if (a.isImage) {
        AsyncImage(
            model = a.uri,
            contentDescription = stringResource(R.string.picture),
            contentScale = ContentScale.FillWidth,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .clip(RoundedCornerShape(20.dp))
                    // Left off rather than disabled: a disabled one still swallows the bubble's taps.
                    .then(if (enabled) Modifier.combinedClickable(onClick = { actions.openAttachment(a) }) else Modifier),
        )
    } else {
        AssistChip(
            onClick = { actions.openAttachment(a) },
            enabled = enabled,
            label = { Text(stringResource(if (a.mime.startsWith("video/")) R.string.video else R.string.audio)) },
            modifier = Modifier.padding(start = 12.dp, top = 8.dp),
        )
    }
}

@Composable
private fun Composer(
    thread: OpenThread,
    sims: Sims,
    actions: MessagesActions,
) {
    val draft = thread.draft
    val info = SmsLength.info(draft)
    var scheduling by rememberSaveable { mutableStateOf(false) }
    val mms = thread.attachments.isNotEmpty() || thread.addresses.size > 1
    Column(Modifier.fillMaxWidth()) {
        thread.scheduled.forEach { ScheduledRow(it, actions) }
        if (thread.attachments.isNotEmpty()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(thread.attachments) { uri ->
                    Box {
                        AsyncImage(
                            model = uri,
                            contentDescription = stringResource(R.string.picture),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)),
                        )
                        FilledIconButton(
                            onClick = { actions.removeAttachment(uri) },
                            modifier = Modifier.align(Alignment.TopEnd).size(32.dp),
                        ) {
                            Icon(
                                painterResource(DesignR.drawable.ic_close),
                                contentDescription = stringResource(R.string.remove_picture),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // The field and its picture button share one rounded pill, the send button beside it.
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.weight(1f),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = draft,
                        onValueChange = actions::setDraft,
                        placeholder = {
                            Text(
                                stringResource(if (mms) R.string.mms_message else R.string.text_message),
                                style = messageText(),
                            )
                        },
                        textStyle = messageText(),
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                        supportingText =
                            if (!mms && draft.isNotEmpty() &&
                                (info.segments > 1 || info.remaining < 20)
                            ) {
                                ({ Text("${info.remaining} / ${info.segments}") })
                            } else {
                                null
                            },
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    if (sims.choice) {
                        val sim = sims.byId(sims.pickFor(thread.sim, thread.messages))
                        if (sim != null) SimButton(sim, sims.active, actions::pickSim)
                    }
                    // A picture from Photos, or a new one from the camera.
                    Box(Modifier.padding(end = 4.dp)) {
                        var attachMenu by remember { mutableStateOf(false) }
                        IconButton(onClick = { attachMenu = true }) {
                            Icon(painterResource(DesignR.drawable.ic_image), contentDescription = stringResource(R.string.attach_picture))
                        }
                        DropdownMenu(expanded = attachMenu, onDismissRequest = { attachMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.attach_photos)) },
                                leadingIcon = { Icon(painterResource(DesignR.drawable.ic_photo_library), contentDescription = null) },
                                onClick = {
                                    attachMenu = false
                                    actions.attach()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.attach_camera)) },
                                leadingIcon = { Icon(painterResource(DesignR.drawable.ic_photo_camera), contentDescription = null) },
                                onClick = {
                                    attachMenu = false
                                    actions.takePhoto()
                                },
                            )
                        }
                    }
                }
            }
            SendButton(
                enabled = draft.isNotBlank() || thread.attachments.isNotEmpty(),
                onSend = actions::send,
                onSchedule = { scheduling = true },
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
    if (scheduling) ScheduleSheet(actions, onDismiss = { scheduling = false })
}

/** Which SIM sends the message, by its number, and a menu to change it. Only shown with two SIMs. */
@Composable
private fun SimButton(
    sim: Sim,
    sims: List<Sim>,
    onPick: (Int) -> Unit,
) {
    Box {
        var menu by remember { mutableStateOf(false) }
        val label = stringResource(R.string.send_with, sim.name)
        IconButton(onClick = { menu = true }) {
            BadgedBox(
                badge = {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.primary,
                        // The button's label already names the SIM.
                        modifier = Modifier.clearAndSetSemantics {},
                    ) { Text(sim.number.toString()) }
                },
            ) { Icon(painterResource(DesignR.drawable.ic_sim_card), contentDescription = label) }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            sims.forEach {
                DropdownMenuItem(
                    text = { Text(it.name) },
                    leadingIcon = { RadioButton(selected = it.id == sim.id, onClick = null) },
                    onClick = {
                        menu = false
                        onPick(it.id)
                    },
                    modifier = Modifier.semantics { selected = it.id == sim.id },
                )
            }
        }
    }
}

/** [text] with its web links, email addresses and phone numbers underlined and tappable. */
@Composable
private fun linked(text: String): AnnotatedString {
    val links = remember(text) { MessageLinks.find(text) }
    if (links.isEmpty()) return AnnotatedString(text)
    val style = SpanStyle(textDecoration = TextDecoration.Underline)
    return remember(text, links) {
        buildAnnotatedString {
            append(text)
            // Drawn as links; the bubble opens them on a tap and offers Copy on a long-press.
            links.forEach { link -> addStyle(style, link.start, link.end) }
        }
    }
}

/** Opens the default phone app with [tel] ready to call. */
private fun dial(
    context: Context,
    tel: String,
) {
    val _ = runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, tel.toUri())) }
}

/** Long-press on a link, email address or number in a message: copy it, or open it. */
@Composable
private fun LinkMenu(
    link: MessageLink,
    shown: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val kind =
        when {
            link.target.startsWith("tel:") -> LinkKind.Number
            link.target.startsWith("mailto:") -> LinkKind.Email
            else -> LinkKind.Web
        }
    val copied = copyValue(link, shown)
    DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        when (kind) {
                            LinkKind.Number -> R.string.copy_number
                            LinkKind.Email -> R.string.copy_email
                            LinkKind.Web -> R.string.copy_link
                        },
                    ),
                )
            },
            leadingIcon = { Icon(painterResource(DesignR.drawable.ic_content_copy), contentDescription = null) },
            onClick = {
                onDismiss()
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(shown, copied))) }
            },
        )
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        when (kind) {
                            LinkKind.Number -> R.string.call_number
                            LinkKind.Email -> R.string.send_email
                            LinkKind.Web -> R.string.open_link
                        },
                    ),
                )
            },
            leadingIcon = {
                Icon(
                    painterResource(
                        when (kind) {
                            LinkKind.Number -> DesignR.drawable.ic_call
                            LinkKind.Email -> DesignR.drawable.ic_mail
                            LinkKind.Web -> DesignR.drawable.ic_open_in_new
                        },
                    ),
                    contentDescription = null,
                )
            },
            onClick = {
                onDismiss()
                openLink(context, link)
            },
        )
    }
}

private enum class LinkKind { Web, Email, Number }

/** Opens a link: a number in the default phone app, anything else in whatever handles it. */
private fun openLink(
    context: Context,
    link: MessageLink,
) {
    if (link.target.startsWith("tel:")) {
        dial(context, link.target)
    } else {
        val _ = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, link.target.toUri())) }
    }
}

/** What Copy puts on the clipboard: a web link whole (with https://), a number or address as written. */
private fun copyValue(
    link: MessageLink,
    shown: String,
): String = if (link.target.startsWith("tel:") || link.target.startsWith("mailto:")) shown else link.target

/** A message's text, to pick out part of it and copy (Select text in the selection bar). */
@Composable
private fun SelectTextDialog(
    text: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.select_text)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.select_text_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                SelectionContainer(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    Text(text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}

/**
 * A bubble's corners: round, except where it meets the next or previous message of the same run,
 * on the side it sits (the left for theirs, the right for yours).
 */
private fun bubbleShape(
    outgoing: Boolean,
    first: Boolean,
    last: Boolean,
): RoundedCornerShape {
    val top = if (first) BubbleRound else BubbleJoin
    val bottom = if (last) BubbleRound else BubbleJoin
    return if (outgoing) {
        RoundedCornerShape(topStart = BubbleRound, topEnd = top, bottomEnd = bottom, bottomStart = BubbleRound)
    } else {
        RoundedCornerShape(topStart = top, topEnd = BubbleRound, bottomEnd = BubbleRound, bottomStart = bottom)
    }
}

private val BubbleRound = 24.dp
private val BubbleJoin = 6.dp
