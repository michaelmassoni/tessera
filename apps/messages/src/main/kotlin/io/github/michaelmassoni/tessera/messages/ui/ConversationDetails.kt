package io.github.michaelmassoni.tessera.messages.ui

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import io.github.michaelmassoni.tessera.messages.R
import io.github.michaelmassoni.tessera.messages.engine.Attachment
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * A conversation's details, from its name in the top bar: who it's with, calling and their contact,
 * the pictures sent in it, and what can be done to the conversation as a whole.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConversationDetails(
    thread: OpenThread,
    state: MessagesState,
    actions: MessagesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val names = state.names
    val one = thread.addresses.singleOrNull()
    val group = thread.addresses.size > 1
    val title = thread.addresses.joinToString { names[it] ?: it }.ifBlank { stringResource(R.string.unknown) }
    val id = thread.threadId
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }

    /** Runs [action] if Android allows it, or explains that it needs the default SMS app. */
    fun needsDefault(action: () -> Unit) = if (state.isDefault) action() else dialog = DETAILS_NEEDS_DEFAULT

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Avatar(
                    one?.let { names[it] },
                    key = one ?: "group:$id",
                    group = group,
                    photo = one?.let { state.photos[it] },
                    size = 112.dp,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    val subtitle =
                        when {
                            group -> pluralStringResource(R.plurals.group_count, thread.addresses.size, thread.addresses.size)
                            one != null && names[one] != null -> shownNumber(one, actions)
                            else -> null
                        }
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (one != null && dialable(one)) QuickActions(one, known = names[one] != null, actions)
                if (group) People(thread.addresses, state, actions)
                Pictures(thread, actions)
                if (id != null) {
                    val pinned = id in state.pinned
                    val archived = id in state.archived
                    DetailGroup(
                        listOf(
                            DetailRow(DesignR.drawable.ic_notifications, stringResource(R.string.notifications)) {
                                actions.notificationSettings(id)
                            },
                            DetailRow(
                                if (pinned) DesignR.drawable.ic_push_pin_filled else DesignR.drawable.ic_push_pin,
                                stringResource(if (pinned) R.string.unpin else R.string.pin),
                            ) { actions.pin(setOf(id), !pinned) },
                            DetailRow(
                                if (archived) DesignR.drawable.ic_unarchive else DesignR.drawable.ic_archive,
                                stringResource(if (archived) R.string.unarchive else R.string.archive),
                            ) { actions.archive(setOf(id), !archived) },
                        ),
                    )
                    DetailGroup(
                        listOfNotNull(
                            one?.takeIf(::dialable)?.let {
                                DetailRow(DesignR.drawable.ic_block, stringResource(R.string.block)) {
                                    needsDefault { dialog = DETAILS_BLOCK }
                                }
                            },
                            DetailRow(DesignR.drawable.ic_delete, stringResource(R.string.delete_conversation)) {
                                needsDefault { dialog = DETAILS_DELETE }
                            },
                        ),
                    )
                }
            }
        }
    }

    when (dialog) {
        DETAILS_NEEDS_DEFAULT -> {
            NeedsDefaultDialog(onDismiss = { dialog = null }, onMakeDefault = actions::makeDefault)
        }

        DETAILS_BLOCK -> {
            if (one != null) {
                ConfirmDialog(
                    title = stringResource(R.string.block_title, names[one] ?: one),
                    text = stringResource(R.string.block_text),
                    confirm = stringResource(R.string.block),
                    onDismiss = { dialog = null },
                ) { actions.block(one) }
            }
        }

        DETAILS_DELETE -> {
            if (id != null) {
                ConfirmDialog(
                    title = pluralStringResource(R.plurals.delete_conversations, 1, 1),
                    text = stringResource(R.string.delete_conversations_text),
                    confirm = stringResource(R.string.delete),
                    onDismiss = { dialog = null },
                ) { actions.deleteThreads(setOf(id)) }
            }
        }
    }
}

private const val DETAILS_NEEDS_DEFAULT = "needs_default"
private const val DETAILS_BLOCK = "block"
private const val DETAILS_DELETE = "delete"

/** A phone number rather than a sender name ("Telstra"): it can be called and saved as a contact. */
private fun dialable(address: String) = address.count(Char::isDigit) >= 3

/** [address] laid out for the phone's country when it's a number. */
private fun shownNumber(
    address: String,
    actions: MessagesActions,
): String = actions.formatNumber(address.filter { it.isDigit() || it == '+' }) ?: address

/** Call and Contact info (or Add contact): wide tonal buttons with their captions underneath. */
@Composable
private fun QuickActions(
    address: String,
    known: Boolean,
    actions: MessagesActions,
) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
        QuickAction(DesignR.drawable.ic_call, stringResource(R.string.call_short)) { dial(context, address) }
        QuickAction(
            if (known) DesignR.drawable.ic_person else DesignR.drawable.ic_person_add,
            stringResource(if (known) R.string.contact_info else R.string.add_contact),
        ) { actions.openContact(address) }
    }
}

@Composable
private fun QuickAction(
    icon: Int,
    label: String,
    onClick: () -> Unit,
) {
    // The button carries the label for TalkBack; the caption under it is not read a second time.
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(width = 96.dp, height = 56.dp)) {
            Icon(painterResource(icon), contentDescription = label)
        }
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics { })
    }
}

/** Everyone in a group conversation; tap one for their contact. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun People(
    addresses: List<String>,
    state: MessagesState,
    actions: MessagesActions,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        Text(
            stringResource(R.string.people),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, bottom = 4.dp),
        )
        addresses.forEachIndexed { i, a ->
            val name = state.names[a]
            SegmentedListItem(
                onClick = { actions.openContact(a) },
                shapes = ListItemDefaults.segmentedShapes(index = i, count = addresses.size),
                colors = detailColors(),
                leadingContent = { Avatar(name, key = a, photo = state.photos[a]) },
                supportingContent = if (name != null) ({ Text(shownNumber(a, actions)) }) else null,
            ) { Text(name ?: shownNumber(a, actions)) }
        }
    }
}

/** The pictures sent and received in the conversation, newest first; tap one to open it. */
@Composable
private fun Pictures(
    thread: OpenThread,
    actions: MessagesActions,
) {
    val context = LocalContext.current
    val pictures =
        remember(thread.messages) {
            thread.messages
                .sortedByDescending { it.date }
                .flatMap { m -> m.attachments.filter(Attachment::isImage).map { m.date to it } }
        }
    if (pictures.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(DesignR.drawable.ic_image), contentDescription = null)
                Text(
                    stringResource(R.string.images),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).padding(start = 16.dp),
                )
                Text(pictures.size.toString(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            }
            LazyRow(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(pictures, key = { it.second.uri }) { (date, picture) ->
                    val at = DateUtils.formatDateTime(context, date, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
                    AsyncImage(
                        model = picture.uri,
                        contentDescription = stringResource(R.string.picture_from, at),
                        contentScale = ContentScale.Crop,
                        modifier =
                            Modifier
                                .size(width = 160.dp, height = 120.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { actions.openAttachment(picture) },
                    )
                }
            }
        }
    }
}

private class DetailRow(
    val icon: Int,
    val label: String,
    val onClick: () -> Unit,
)

/** Rows that belong together, as one rounded group with small gaps between them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DetailGroup(rows: List<DetailRow>) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        rows.forEachIndexed { i, row ->
            SegmentedListItem(
                onClick = row.onClick,
                shapes = ListItemDefaults.segmentedShapes(index = i, count = rows.size),
                colors = detailColors(),
                leadingContent = { Icon(painterResource(row.icon), contentDescription = null) },
            ) { Text(row.label) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun detailColors() = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)

/** Opens the default phone app with [number] ready to call. */
private fun dial(
    context: Context,
    number: String,
) {
    val _ = runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, "tel:$number".toUri())) }
}
