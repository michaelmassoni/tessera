package io.github.michaelmassoni.tessera.messages.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import io.github.michaelmassoni.tessera.messages.engine.Attachment
import io.github.michaelmassoni.tessera.messages.engine.Conversation
import io.github.michaelmassoni.tessera.messages.engine.Message
import io.github.michaelmassoni.tessera.messages.engine.ScheduledMessage
import io.github.michaelmassoni.tessera.messages.engine.Sims

data class MessagesState(
    val loaded: Boolean = false,
    val conversations: List<Conversation> = emptyList(),
    val names: Map<String, String> = emptyMap(),
    /** Contact photos (thumbnail URIs) by address. */
    val photos: Map<String, String> = emptyMap(),
    /** Full-size contact photos by address, for the larger pictures (details, the conversation's top bar). */
    val largePhotos: Map<String, String> = emptyMap(),
    val hasPermissions: Boolean = true,
    /** Tessera Messages is the default SMS app: it receives, and may delete and mark read. */
    val isDefault: Boolean = false,
    val pinned: Set<Long> = emptySet(),
    val archived: Set<Long> = emptySet(),
    /** Unsent text by conversation, shown as "Draft: …" in the list. */
    val drafts: Map<Long, String> = emptyMap(),
    /** The new-message screen is showing (from the button, Forward, or a share from another app). */
    val composing: Boolean = false,
    /** The phone's SIMs: with two or more, the compose bar shows which one sends. */
    val sims: Sims = Sims(),
)

/** The open conversation; [threadId] is null for a brand-new one. */
data class OpenThread(
    val threadId: Long?,
    val addresses: List<String>,
    val messages: List<Message> = emptyList(),
    val draft: String = "",
    /** False until the first messages have been read, so the screen can show it is loading. */
    val loaded: Boolean = false,
    /** Messages scheduled to send later in this conversation, soonest first. */
    val scheduled: List<ScheduledMessage> = emptyList(),
    /** Pictures waiting to be sent with the draft (content URIs). */
    val attachments: List<String> = emptyList(),
    /** The SIM picked for the next message, or null for the conversation's own ([Sims.pick]). */
    val sim: Int? = null,
)

interface MessagesActions {
    fun open(conversation: Conversation)

    /** Starts (or opens) the conversation with [addresses], with any pending draft typed in. */
    fun startNew(addresses: List<String>)

    fun close()

    /** Opens the new-message screen; [draft] (forwarded text) goes into the conversation picked. */
    fun compose(draft: String = "")

    fun cancelCompose()

    fun setDraft(text: String)

    fun send()

    /** Send the next message with this SIM. */
    fun pickSim(id: Int) {}

    fun attach()

    /** Takes a picture with the camera app and attaches it. */
    fun takePhoto()

    fun removeAttachment(uri: String)

    fun suggestions(query: String): List<Pair<String, String>>

    /** Conversations with a message containing [query], with that message's text. Blocking. */
    fun searchMessages(query: String): Map<Long, String> = emptyMap()

    /** [dialable] laid out for the phone's country, or null. */
    fun formatNumber(dialable: String): String?

    fun isValidNumber(dialable: String): Boolean

    fun grant()

    fun openSettings()

    fun makeDefault()

    fun pin(
        threads: Set<Long>,
        on: Boolean,
    )

    fun archive(
        threads: Set<Long>,
        on: Boolean,
    )

    fun markRead(threads: Set<Long>)

    /** Marks the newest received message in each of [threads] unread. */
    fun markUnread(threads: Set<Long>)

    /** Android's blocked numbers list, where numbers are unblocked. */
    fun openBlockedNumbers()

    fun deleteThreads(threads: Set<Long>)

    fun block(address: String)

    fun deleteMessages(ids: Set<String>)

    fun download(messageId: String)

    /** Sends a failed message again, with its pictures. */
    fun retry(messageId: String) {}

    fun openAttachment(attachment: Attachment)

    fun share(text: String)

    /** Schedules the draft to send at [at] (epoch milliseconds). */
    fun schedule(at: Long)

    fun cancelScheduled(id: Long)

    fun sendScheduledNow(id: Long)

    /** Whether scheduled messages go out on time, or may be a few minutes late. */
    fun scheduleIsExact(): Boolean

    /** Opens the setting that lets scheduled messages go out on time. */
    fun allowExactSchedule()

    /** Shows the contact with [address] in the contacts app, or offers to add it as one. */
    fun openContact(address: String) {}

    /** Opens Android's notification settings for this conversation. */
    fun notificationSettings(threadId: Long) {}
}

private val Wide = 840.dp

// What the phone layout shows: the list, a conversation (and which of its pages) or a new message.
private data class Shown(
    val open: OpenThread?,
    val composing: Boolean,
    val page: ThreadPage,
)

@Composable
fun MessagesApp(
    state: MessagesState,
    open: OpenThread?,
    actions: MessagesActions,
    modifier: Modifier = Modifier,
) {
    val composing = state.composing
    // What of the open conversation is showing: itself, its details (from its name in the top bar)
    // or its pictures (from the details). Another conversation starts on itself.
    var threadPage by rememberSaveable(open?.addresses) { mutableStateOf(ThreadPage.Conversation) }
    val page = if (open != null) threadPage else ThreadPage.Conversation
    BackHandler(open != null) { actions.close() }
    BackHandler(open == null && composing) { actions.cancelCompose() }
    // Registered last, so back leaves the pictures, then the details, before the conversation.
    BackHandler(page != ThreadPage.Conversation) { threadPage = ThreadPage.entries[page.ordinal - 1] }
    // The list keeps its scroll position, search and Archived view while a conversation is open over
    // it; a closed conversation's state is dropped.
    val saveable = rememberSaveableStateHolder()
    val pages = remember(saveable) { PageStack(saveable::removeState) }
    val stack = messagePages(open?.addresses, composing, page)
    SideEffect { pages.show(stack) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= Wide
        val list: @Composable (
            Modifier,
        ) -> Unit = { m -> ConversationList(state, open?.threadId, actions, onNew = { actions.compose() }, modifier = m) }
        val detail: @Composable (Modifier, OpenThread?, Boolean, ThreadPage) -> Unit = { m, open, composing, page ->
            when {
                open != null && page == ThreadPage.Media -> {
                    ConversationMedia(open, actions, onBack = { threadPage = ThreadPage.Details }, modifier = m)
                }

                open != null && page == ThreadPage.Details -> {
                    ConversationDetails(
                        open,
                        state,
                        actions,
                        onBack = { threadPage = ThreadPage.Conversation },
                        onMedia = { threadPage = ThreadPage.Media },
                        modifier = m,
                    )
                }

                open != null -> {
                    ConversationScreen(
                        open,
                        state,
                        actions,
                        showBack = !wide,
                        onForward = { actions.compose(it) },
                        onDetails = { threadPage = ThreadPage.Details },
                        modifier = m,
                    )
                }

                composing -> {
                    NewMessage(
                        actions,
                        onClose = actions::cancelCompose,
                        onPick = { actions.startNew(it) },
                        modifier = m,
                    )
                }

                else -> {
                    Box(m.background(MaterialTheme.colorScheme.surface))
                }
            }
        }
        if (wide) {
            // Both panes sit on the same tinted background, each with its own rounded sheet.
            Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                list(Modifier.width(400.dp).fillMaxHeight())
                detail(Modifier.weight(1f).fillMaxHeight(), open, composing, page)
            }
        } else {
            // Each page keeps what it was shown with, so a conversation sliding away still shows itself.
            TesseraPageTransition(
                Shown(open, composing, page),
                depth = { messagePages(it.open?.addresses, it.composing, it.page).size },
                // Over the BackHandlers above, which still step back beside the list on a wide screen.
                onBack =
                    when {
                        page != ThreadPage.Conversation -> ({ threadPage = ThreadPage.entries[page.ordinal - 1] })
                        open != null -> actions::close
                        composing -> actions::cancelCompose
                        else -> null
                    },
                contentKey = { messagePages(it.open?.addresses, it.composing, it.page).last() },
                label = "page",
            ) { s ->
                val key = messagePages(s.open?.addresses, s.composing, s.page).last()
                saveable.SaveableStateProvider(key) {
                    if (s.open != null || s.composing) {
                        detail(Modifier.fillMaxSize(), s.open, s.composing, s.page)
                    } else {
                        list(Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}
