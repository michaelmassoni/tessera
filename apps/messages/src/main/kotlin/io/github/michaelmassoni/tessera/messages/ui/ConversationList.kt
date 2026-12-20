package io.github.michaelmassoni.tessera.messages.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.michaelmassoni.tessera.core.design.TesseraSearchTopBar
import io.github.michaelmassoni.tessera.messages.R
import io.github.michaelmassoni.tessera.messages.engine.Conversation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What a conversation needs to be shown or acted on: its title and whether it's a group. */
internal fun Conversation.title(
    names: Map<String, String>,
    unknown: String,
) = addresses.joinToString { names[it] ?: it }.ifBlank { unknown }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConversationList(
    state: MessagesState,
    open: Long?,
    actions: MessagesActions,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val closeSearch = {
        searching = false
        query = ""
    }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(emptySet<Long>()) }
    var dialog by rememberSaveable { mutableStateOf<ListDialog?>(null) }
    val unknown = stringResource(R.string.unknown)
    val context = LocalContext.current
    BackHandler(selected.isNotEmpty()) { selected = emptySet() }
    BackHandler(selected.isEmpty() && searching) { closeSearch() }
    BackHandler(selected.isEmpty() && showArchived) { showArchived = false }

    // Messages anywhere in a conversation that contain the query (not just its latest), shortly
    // after typing stops; each conversation shows its newest matching message.
    val hits by produceState(emptyMap<Long, String>(), query) {
        value = emptyMap()
        if (query.trim().length >= 2) {
            delay(SEARCH_DELAY_MS)
            value = withContext(Dispatchers.IO) { actions.searchMessages(query) }
        }
    }
    val shown =
        state.conversations
            .filter { (it.threadId in state.archived) == showArchived }
            .filter { c ->
                query.isBlank() || c.snippet.contains(query, true) || c.threadId in hits ||
                    c.addresses.any { a -> a.contains(query) || state.names[a]?.contains(query, true) == true }
            }.sortedByDescending { it.threadId in state.pinned }
    // Drop selections that disappeared (deleted, or archived out of this view).
    val live = selected.filter { id -> shown.any { it.threadId == id } }.toSet()
    if (live != selected) selected = live

    /** Runs [action] if Android allows it, or explains that it needs the default SMS app. */
    fun needsDefault(action: () -> Unit) = if (state.isDefault) action() else dialog = ListDialog.NeedsDefault

    val chrome = MaterialTheme.colorScheme.surfaceContainer
    val barColors = TopAppBarDefaults.topAppBarColors(containerColor = chrome, scrolledContainerColor = chrome)
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // "36 min" moves on while the list is open.
    val clock = LocalNow.current
    val now by produceState(clock()) {
        while (true) {
            delay(MINUTE_MS)
            value = clock()
        }
    }
    val locale = LocalConfiguration.current.locales[0]
    Scaffold(
        modifier = modifier,
        containerColor = chrome,
        topBar = {
            if (selected.isNotEmpty()) {
                val chosen = shown.filter { it.threadId in selected }
                val allPinned = chosen.all { it.threadId in state.pinned }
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
                        IconButton(onClick = {
                            actions.pin(selected, !allPinned)
                            selected = emptySet()
                        }) {
                            Icon(
                                painterResource(if (allPinned) DesignR.drawable.ic_push_pin_filled else DesignR.drawable.ic_push_pin),
                                contentDescription = stringResource(if (allPinned) R.string.unpin else R.string.pin),
                            )
                        }
                        IconButton(onClick = {
                            actions.archive(selected, !showArchived)
                            selected = emptySet()
                        }) {
                            Icon(
                                painterResource(if (showArchived) DesignR.drawable.ic_unarchive else DesignR.drawable.ic_archive),
                                contentDescription = stringResource(if (showArchived) R.string.unarchive else R.string.archive),
                            )
                        }
                        // Mark as read while any is unread, otherwise Mark as unread.
                        val anyUnread = chosen.any { it.unread }
                        IconButton(onClick = {
                            needsDefault {
                                if (anyUnread) actions.markRead(selected) else actions.markUnread(selected)
                                selected = emptySet()
                            }
                        }) {
                            Icon(
                                painterResource(
                                    if (anyUnread) DesignR.drawable.ic_mark_chat_read else DesignR.drawable.ic_mark_chat_unread,
                                ),
                                contentDescription = stringResource(if (anyUnread) R.string.mark_read else R.string.mark_unread),
                            )
                        }
                        if (chosen.size == 1 && chosen.single().addresses.size == 1) {
                            IconButton(onClick = { needsDefault { dialog = ListDialog.Block(chosen.single().addresses.single()) } }) {
                                Icon(painterResource(DesignR.drawable.ic_block), contentDescription = stringResource(R.string.block))
                            }
                        }
                        IconButton(onClick = { needsDefault { dialog = ListDialog.Delete } }) {
                            Icon(painterResource(DesignR.drawable.ic_delete), contentDescription = stringResource(R.string.delete))
                        }
                    },
                )
            } else if (searching) {
                SearchBar(query, onQuery = { query = it }, onClose = closeSearch)
            } else {
                TopAppBar(
                    title = { Text(stringResource(if (showArchived) R.string.archived else R.string.app_name)) },
                    colors = barColors,
                    navigationIcon = {
                        if (showArchived) {
                            IconButton(onClick = {
                                showArchived = false
                            }) { Icon(painterResource(DesignR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back)) }
                        }
                    },
                    actions = {
                        IconButton(onClick = { searching = true }) {
                            Icon(painterResource(DesignR.drawable.ic_search), contentDescription = stringResource(R.string.search))
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(
                                    painterResource(DesignR.drawable.ic_more_vert),
                                    contentDescription = stringResource(R.string.more_options),
                                )
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (!showArchived) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.archived)) },
                                        leadingIcon = { Icon(painterResource(DesignR.drawable.ic_archive), contentDescription = null) },
                                        onClick = {
                                            menu = false
                                            showArchived = true
                                        },
                                    )
                                }
                                // Android lets only the default SMS (or phone) app open its blocked list.
                                if (state.isDefault) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.blocked_numbers)) },
                                        leadingIcon = { Icon(painterResource(DesignR.drawable.ic_block), contentDescription = null) },
                                        onClick = {
                                            menu = false
                                            actions.openBlockedNumbers()
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.settings)) },
                                    leadingIcon = { Icon(painterResource(DesignR.drawable.ic_settings), contentDescription = null) },
                                    onClick = {
                                        menu = false
                                        actions.openSettings()
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (selected.isEmpty() && !showArchived) {
                ExtendedFloatingActionButton(onClick = onNew, icon = {
                    Icon(painterResource(DesignR.drawable.ic_chat), contentDescription = null)
                }, text = { Text(stringResource(R.string.start_chat)) })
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
            when {
                !state.hasPermissions -> {
                    Notice(stringResource(R.string.permissions_needed), stringResource(R.string.grant), actions::grant)
                }

                !state.isDefault && state.loaded -> {
                    Notice(
                        stringResource(R.string.default_note),
                        stringResource(R.string.set_default),
                        actions::makeDefault,
                    )
                }
            }
            if (state.loaded && shown.isEmpty()) {
                Text(
                    stringResource(if (showArchived) R.string.empty_archived else R.string.empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 96.dp),
            ) {
                items(shown, key = { it.threadId }) { c ->
                    val isSelected = c.threadId in selected
                    val archiveLabel = stringResource(if (showArchived) R.string.unarchive else R.string.archive)
                    val deleteLabel = stringResource(R.string.delete)
                    val archive = { actions.archive(setOf(c.threadId), !showArchived) }
                    val delete = { needsDefault { dialog = ListDialog.DeleteOne(c.threadId) } }
                    // Swipe towards the start to archive, towards the end to delete (after confirming).
                    val swipe = rememberSwipeToDismissBoxState()
                    SwipeToDismissBox(
                        state = swipe,
                        backgroundContent = { SwipeBackground(swipe.dismissDirection, showArchived) },
                        enableDismissFromStartToEnd = state.isDefault && selected.isEmpty(),
                        enableDismissFromEndToStart = selected.isEmpty(),
                        onDismiss = { value ->
                            if (value == SwipeToDismissBoxValue.EndToStart) {
                                archive()
                            } else {
                                delete()
                                // The row comes back; it goes only if the delete is confirmed.
                                scope.launch { swipe.reset() }
                            }
                        },
                    ) {
                        ConversationRow(
                            c,
                            title = c.title(state.names, unknown),
                            photo = c.addresses.singleOrNull()?.let { state.photos[it] },
                            snippet = if (query.isNotBlank()) hits[c.threadId] ?: c.snippet else c.snippet,
                            draft = state.drafts[c.threadId].takeIf { query.isBlank() },
                            name = c.addresses.singleOrNull()?.let { state.names[it] },
                            time = listTime(context, c.date, now, locale),
                            pinned = c.threadId in state.pinned,
                            highlighted = isSelected || (selected.isEmpty() && c.threadId == open),
                            selected = isSelected,
                            onClick = {
                                if (selected.isEmpty()) {
                                    actions.open(c)
                                } else {
                                    selected =
                                        if (isSelected) selected - c.threadId else selected + c.threadId
                                }
                            },
                            onLongClick = { selected = if (isSelected) selected - c.threadId else selected + c.threadId },
                            // TalkBack can't swipe a row: the same as actions.
                            swipeActions =
                                listOfNotNull(
                                    CustomAccessibilityAction(archiveLabel) {
                                        archive()
                                        true
                                    },
                                    CustomAccessibilityAction(deleteLabel) {
                                        delete()
                                        true
                                    }.takeIf { state.isDefault },
                                ),
                        )
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        ListDialog.NeedsDefault -> {
            NeedsDefaultDialog(onDismiss = { dialog = null }, onMakeDefault = actions::makeDefault)
        }

        is ListDialog.DeleteOne -> {
            ConfirmDialog(
                title = pluralStringResource(R.plurals.delete_conversations, 1, 1),
                text = stringResource(R.string.delete_conversations_text),
                confirm = stringResource(R.string.delete),
                onDismiss = { dialog = null },
            ) { actions.deleteThreads(setOf(d.thread)) }
        }

        ListDialog.Delete -> {
            ConfirmDialog(
                title = pluralStringResource(R.plurals.delete_conversations, selected.size, selected.size),
                text = stringResource(R.string.delete_conversations_text),
                confirm = stringResource(R.string.delete),
                onDismiss = { dialog = null },
            ) {
                actions.deleteThreads(selected)
                selected = emptySet()
            }
        }

        is ListDialog.Block -> {
            ConfirmDialog(
                title = stringResource(R.string.block_title, state.names[d.address] ?: d.address),
                text = stringResource(R.string.block_text),
                confirm = stringResource(R.string.block),
                onDismiss = { dialog = null },
            ) {
                actions.block(d.address)
                selected = emptySet()
            }
        }

        null -> {}
    }
}

/** Dialogs from the conversation list, saveable across rotation. */
internal sealed interface ListDialog : java.io.Serializable {
    data object NeedsDefault : ListDialog {
        private fun readResolve(): Any = NeedsDefault
    }

    data object Delete : ListDialog {
        private fun readResolve(): Any = Delete
    }

    data class DeleteOne(
        val thread: Long,
    ) : ListDialog

    data class Block(
        val address: String,
    ) : ListDialog
}

@Composable
private fun ConversationRow(
    c: Conversation,
    title: String,
    // The contact's name, or null for a number that isn't a contact (it gets a person icon).
    name: String?,
    photo: String?,
    snippet: String,
    // Unsent text: shown instead of the latest message, after "Draft:".
    draft: String?,
    time: String,
    pinned: Boolean,
    highlighted: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    swipeActions: List<CustomAccessibilityAction> = emptyList(),
) {
    val weight = if (c.unread) FontWeight.Bold else null
    val scheme = MaterialTheme.colorScheme
    // Unread: name, text and time in full colour and bold; read: the text and time recede.
    val quiet = if (c.unread) scheme.onSurface else scheme.onSurfaceVariant
    Surface(
        color = if (highlighted) scheme.secondaryContainer else scheme.surface,
        shape = MaterialTheme.shapes.large,
        modifier =
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.select))
                .semantics {
                    this.selected = selected
                    customActions = swipeActions
                },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Avatar(
                    name,
                    key = c.addresses.singleOrNull() ?: "group:${c.threadId}",
                    group = c.addresses.size > 1,
                    photo = photo,
                    size = 52.dp,
                )
                if (selected) {
                    Icon(
                        painterResource(DesignR.drawable.ic_check_circle),
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.align(Alignment.BottomEnd).size(20.dp),
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = messageText(),
                        fontWeight = weight,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        time,
                        style = MaterialTheme.typography.labelMedium,
                        color = quiet,
                        fontWeight = weight,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    val draftLabel = stringResource(R.string.draft_label)
                    Text(
                        if (draft == null) {
                            AnnotatedString(snippet)
                        } else {
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = scheme.primary)) { append(draftLabel) }
                                append(" ")
                                append(draft.replace('\n', ' '))
                            }
                        },
                        // A step below the name, as the latest text is secondary to who it is from.
                        style = MaterialTheme.typography.bodyMedium.copy(letterSpacing = 0.sp),
                        color = quiet,
                        fontWeight = weight,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (pinned) {
                        Icon(
                            painterResource(DesignR.drawable.ic_push_pin_filled),
                            contentDescription = stringResource(R.string.pinned),
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp).size(16.dp),
                        )
                    } else if (c.unread) {
                        Surface(color = scheme.primary, shape = CircleShape, modifier = Modifier.padding(start = 8.dp).size(10.dp)) {}
                    }
                }
            }
        }
    }
}

/** Behind a row being swiped: what letting go does, on the side it's revealed. */
@Composable
private fun SwipeBackground(
    direction: SwipeToDismissBoxValue,
    archived: Boolean,
) {
    if (direction == SwipeToDismissBoxValue.Settled) return
    val delete = direction == SwipeToDismissBoxValue.StartToEnd
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(if (delete) scheme.errorContainer else scheme.tertiaryContainer, MaterialTheme.shapes.large)
            .padding(horizontal = 24.dp),
        contentAlignment = if (delete) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Icon(
            painterResource(
                when {
                    delete -> DesignR.drawable.ic_delete
                    archived -> DesignR.drawable.ic_unarchive
                    else -> DesignR.drawable.ic_archive
                },
            ),
            // The row's own actions carry the labels.
            contentDescription = null,
            tint = if (delete) scheme.onErrorContainer else scheme.onTertiaryContainer,
        )
    }
}

/** The top bar while searching: the field takes the title's place, with back to close. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(
    query: String,
    onQuery: (String) -> Unit,
    onClose: () -> Unit,
) {
    TesseraSearchTopBar(
        query = query,
        onQuery = onQuery,
        placeholder = stringResource(R.string.search),
        onBack = onClose,
        // Only when search opens: not again when coming back to the results from a conversation.
        focusOnOpen = true,
    )
}

private const val SEARCH_DELAY_MS = 250L
private const val MINUTE_MS = 60_000L
