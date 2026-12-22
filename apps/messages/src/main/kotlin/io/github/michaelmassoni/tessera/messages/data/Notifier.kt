package io.github.michaelmassoni.tessera.messages.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import io.github.michaelmassoni.tessera.messages.MainActivity
import io.github.michaelmassoni.tessera.messages.R
import io.github.michaelmassoni.tessera.messages.engine.Codes
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Message notifications: one per conversation, listing its unread messages, with Reply and Mark
 * as read. Each conversation is also published as a shortcut, so Android shows it in the
 * notification shade's Conversations section. Calls block; run them off the main thread.
 */
class Notifier(
    private val context: Context,
) {
    private val manager = NotificationManagerCompat.from(context)

    /**
     * Shows (or updates, or clears) the notification for [thread] from its unread messages. After a
     * reply from the notification, [afterReply] shows the latest messages, including the reply,
     * silently.
     */
    fun notify(
        thread: Long,
        afterReply: Boolean = false,
    ) {
        if (Foreground.openThread == thread) {
            if (context.isDefaultSmsApp()) MessageStore(context).markRead(listOf(thread))
            return
        }
        val repository = MessagesRepository(context)
        val shown = if (afterReply) repository.messages(thread, repository.addresses(thread)) else repository.unreadIncoming(thread)
        if (shown.isEmpty()) return cancel(thread)
        if (!manager.areNotificationsEnabled()) return
        createChannel()

        val addresses = repository.addresses(thread)
        val group = addresses.size > 1
        val title = addresses.joinToString { repository.name(it) ?: it }.ifEmpty { context.getString(R.string.unknown) }
        val me = Person.Builder().setName(context.getString(R.string.you)).build()
        val people = mutableMapOf<String, Person>()

        fun person(address: String) =
            people.getOrPut(address) {
                Person
                    .Builder()
                    .setName(repository.name(address) ?: address)
                    .setKey(address)
                    // Lets Do Not Disturb match the sender against starred contacts.
                    .apply { if (address.any(Char::isDigit) && !address.contains('@')) setUri("tel:$address") }
                    .build()
            }
        val style =
            NotificationCompat.MessagingStyle(me).setGroupConversation(group).also { if (group) it.conversationTitle = title }
        shown.takeLast(MAX_LINES).forEach { m ->
            val text = context.reactionText(m.body) ?: m.body.ifEmpty { context.getString(R.string.picture_message) }
            // A null person is "me" in MessagingStyle.
            style.addMessage(text, m.date, if (m.outgoing) null else person(m.sender ?: addresses.firstOrNull().orEmpty()))
        }

        val shortcutId = shortcutId(thread)
        val open =
            PendingIntent.getActivity(
                context,
                thread.toInt(),
                openIntent(thread),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        pushShortcut(thread, title, addresses.map(::person))

        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(DesignR.drawable.ic_chat)
                .setStyle(style)
                .setShortcutId(shortcutId)
                .setLocusId(LocusIdCompat(shortcutId))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                // MessagingStyle's senders aren't in the people list Do Not Disturb checks for starred contacts.
                .apply { addresses.forEach { addPerson(person(it)) } }
                .setContentIntent(open)
                .setAutoCancel(true)
                .setSilent(afterReply)
                .apply {
                    // A one-time code in the newest received text: copy it without opening anything.
                    val code = shown.lastOrNull { !it.outgoing }?.let { Codes.find(it.body) }
                    // Android may suggest its own copy chip for the code: one is enough.
                    setAllowSystemGeneratedContextualActions(code == null)
                    code?.let { code ->
                        addAction(
                            NotificationCompat.Action
                                .Builder(
                                    DesignR.drawable.ic_content_copy,
                                    context.getString(R.string.copy_code_value, code),
                                    copyAction(thread, code),
                                ).setShowsUserInterface(false)
                                .build(),
                        )
                    }
                }.addAction(replyAction(thread))
                .addAction(
                    NotificationCompat.Action
                        .Builder(
                            // Icons, as Android Auto shows actions as buttons.
                            DesignR.drawable.ic_mark_chat_read,
                            context.getString(R.string.mark_read),
                            action(thread, NotificationActionReceiver.ACTION_MARK_READ, mutable = false),
                        ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                        .setShowsUserInterface(false)
                        .build(),
                ).build()
        try {
            manager.notify(thread.toInt(), notification)
        } catch (_: SecurityException) {
            // Notifications were turned off between the check and here.
        }
    }

    fun cancel(thread: Long) = manager.cancel(thread.toInt())

    /**
     * Says that a message to [addresses] wasn't sent: a toast while its conversation is on screen
     * (where it shows as not sent), otherwise a notification that opens it, one per conversation.
     * [thread] is null when Android won't say; the notification then opens the conversation by number.
     */
    fun notSent(
        thread: Long?,
        addresses: List<String>,
        text: String,
    ) {
        createNotSentChannel()
        val onScreen = thread != null && Foreground.openThread == thread
        if (onScreen || !canPostNotSent()) return toastNotSent()
        val repository = MessagesRepository(context)
        val name = addresses.joinToString { repository.name(it) ?: it }.ifEmpty { context.getString(R.string.unknown) }
        val body = context.getString(R.string.not_sent_to, name, text.ifBlank { context.getString(R.string.picture_message) })
        val id = notSentId(thread, addresses)
        val open =
            if (thread != null) {
                openIntent(thread).putExtra(MainActivity.EXTRA_ADDRESSES, addresses.toTypedArray())
            } else {
                Intent(Intent.ACTION_SENDTO, "smsto:${Uri.encode(addresses.joinToString(","))}".toUri(), context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        val notification =
            NotificationCompat
                .Builder(context, NOT_SENT_CHANNEL)
                .setSmallIcon(DesignR.drawable.ic_chat)
                .setContentTitle(context.getString(R.string.send_failed))
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setContentIntent(
                    PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                ).setAutoCancel(true)
                .build()
        try {
            manager.notify(NOT_SENT_TAG, id, notification)
        } catch (_: SecurityException) {
            toastNotSent()
        }
    }

    /** The conversation was opened, or its message sent again. */
    fun clearNotSent(thread: Long) = manager.cancel(NOT_SENT_TAG, thread.toInt())

    private fun notSentId(
        thread: Long?,
        addresses: List<String>,
    ) = thread?.toInt() ?: addresses.toSet().hashCode()

    private fun canPostNotSent() =
        manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(NOT_SENT_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun toastNotSent() =
        ContextCompat.getMainExecutor(context).execute {
            Toast.makeText(context, R.string.send_failed, Toast.LENGTH_SHORT).show()
        }

    /** Its own channel, so muting new messages doesn't hide these (or the other way round). */
    private fun createNotSentChannel() {
        val name = context.getString(R.string.channel_not_sent)
        val channel =
            NotificationChannel(NOT_SENT_CHANNEL, name, NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun openIntent(thread: Long) =
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_THREAD, thread)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun action(
        thread: Long,
        name: String,
        mutable: Boolean,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            (thread * 2 + if (mutable) 1 else 0).toInt(),
            Intent(
                context,
                NotificationActionReceiver::class.java,
            ).setAction(name).putExtra(NotificationActionReceiver.EXTRA_THREAD, thread),
            // The reply action must be mutable so Android can add the typed text.
            (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE) or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun copyAction(
        thread: Long,
        code: String,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            // Apart from reply (odd) and mark read (even) for the same thread.
            -(thread.toInt() + 1),
            Intent(context, NotificationActionReceiver::class.java)
                .setAction(NotificationActionReceiver.ACTION_COPY_CODE)
                .putExtra(NotificationActionReceiver.EXTRA_THREAD, thread)
                .putExtra(NotificationActionReceiver.EXTRA_CODE, code),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun replyAction(thread: Long) =
        NotificationCompat.Action
            .Builder(
                DesignR.drawable.ic_reply,
                context.getString(R.string.reply),
                action(thread, NotificationActionReceiver.ACTION_REPLY, mutable = true),
            ).addRemoteInput(RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY).setLabel(context.getString(R.string.reply)).build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(true)
            .build()

    /** Publishes [thread] as a long-lived conversation shortcut: Android's Conversations section and per-conversation settings. */
    private fun pushShortcut(
        thread: Long,
        title: String,
        persons: List<Person>,
    ) {
        val id = shortcutId(thread)
        val _ =
            runCatching {
                ShortcutManagerCompat.pushDynamicShortcut(
                    context,
                    ShortcutInfoCompat
                        .Builder(context, id)
                        .setShortLabel(title)
                        .setLongLived(true)
                        .setLocusId(LocusIdCompat(id))
                        .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                        .setIntent(openIntent(thread).setAction(Intent.ACTION_VIEW))
                        .setPersons(persons.toTypedArray())
                        .build(),
                )
            }
    }

    /**
     * Gives [thread] its own notification channel, a conversation channel under the messages channel,
     * so its sound, priority and the rest can differ from other conversations. Android sends its
     * notifications there from then on. Reads the database: call it off the main thread.
     */
    fun conversationChannel(thread: Long) {
        createChannel()
        val repository = MessagesRepository(context)
        val addresses = repository.addresses(thread)
        val title = addresses.joinToString { repository.name(it) ?: it }.ifEmpty { context.getString(R.string.unknown) }
        pushShortcut(
            thread,
            title,
            addresses.map {
                Person
                    .Builder()
                    .setName(repository.name(it) ?: it)
                    .setKey(it)
                    .build()
            },
        )
        val notifications = context.getSystemService(NotificationManager::class.java)
        val id = shortcutId(thread)
        // Without a conversation channel this returns the parent channel, so check it is the conversation's own.
        if (notifications.getNotificationChannel(CHANNEL, id)?.conversationId != id) {
            val channel =
                NotificationChannel("$CHANNEL:$id", title, NotificationManager.IMPORTANCE_HIGH).apply {
                    enableVibration(true)
                    setConversationId(CHANNEL, id)
                }
            notifications.createNotificationChannel(channel)
        }
    }

    /** Makes the channel if it isn't there yet. */
    fun createChannel() {
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.deleteNotificationChannel(OLD_CHANNEL)
        // The default sound, and vibration (a channel doesn't vibrate unless asked to). The phone's
        // own settings still decide: silent mode, vibrate mode, Do Not Disturb.
        val channel =
            NotificationChannel(CHANNEL, context.getString(R.string.channel_messages), NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
        notifications.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL = "incoming_messages"
        const val NOT_SENT_CHANNEL = "not_sent"

        /** Keeps these apart from the same conversation's new messages, which share the id. */
        const val NOT_SENT_TAG = "not_sent"

        /** Before 0.3.3: it didn't vibrate, and a channel's vibration can't be changed once made. */
        private const val OLD_CHANNEL = "messages"
        private const val MAX_LINES = 8

        /** The conversation shortcut (and Android conversation) of a thread. */
        fun shortcutId(thread: Long) = "thread_$thread"
    }
}
