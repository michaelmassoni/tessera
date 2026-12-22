package io.github.michaelmassoni.tessera.messages.ui

import io.github.michaelmassoni.tessera.messages.engine.Attachment
import io.github.michaelmassoni.tessera.messages.engine.Conversation

/** Actions that do nothing, for previews and tests. */
internal object NoActions : MessagesActions {
    override fun open(conversation: Conversation) = Unit

    override fun startNew(addresses: List<String>) = Unit

    override fun close() = Unit

    override fun compose(draft: String) = Unit

    override fun cancelCompose() = Unit

    override fun setDraft(text: String) = Unit

    override fun send() = Unit

    override fun attach() = Unit

    override fun takePhoto() = Unit

    override fun removeAttachment(uri: String) = Unit

    override fun suggestions(query: String) = emptyList<Pair<String, String>>()

    override fun formatNumber(dialable: String) =
        if (dialable.length ==
            10
        ) {
            "${dialable.take(4)} ${dialable.substring(4, 7)} ${dialable.substring(7)}"
        } else {
            null
        }

    override fun isValidNumber(dialable: String) = dialable.length == 10

    override fun grant() = Unit

    override fun openSettings() = Unit

    override fun makeDefault() = Unit

    override fun pin(
        threads: Set<Long>,
        on: Boolean,
    ) = Unit

    override fun archive(
        threads: Set<Long>,
        on: Boolean,
    ) = Unit

    override fun markRead(threads: Set<Long>) = Unit

    override fun markUnread(threads: Set<Long>) = Unit

    override fun openBlockedNumbers() = Unit

    override fun deleteThreads(threads: Set<Long>) = Unit

    override fun block(address: String) = Unit

    override fun deleteMessages(ids: Set<String>) = Unit

    override fun download(messageId: String) = Unit

    override fun openAttachment(attachment: Attachment) = Unit

    override fun share(text: String) = Unit

    override fun schedule(at: Long) = Unit

    override fun cancelScheduled(id: Long) = Unit

    override fun sendScheduledNow(id: Long) = Unit

    override fun scheduleIsExact() = true

    override fun allowExactSchedule() = Unit
}
