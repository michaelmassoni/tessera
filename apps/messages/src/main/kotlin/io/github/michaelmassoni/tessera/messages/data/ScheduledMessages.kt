package io.github.michaelmassoni.tessera.messages.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.michaelmassoni.tessera.messages.engine.ScheduledMessage
import io.github.michaelmassoni.tessera.messages.engine.Sims
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Messages scheduled to send later. Kept on this device in the app's own storage (Android's
 * message database has no scheduled state), and sent by an alarm. Pictures are copied in when
 * scheduled, because the photo picker's access doesn't outlive the app.
 */
class ScheduledMessages(
    private val context: Context,
) {
    private val prefs = context.getSharedPreferences("scheduled", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val dir get() = File(context.filesDir, "scheduled").apply { mkdirs() }

    fun all(): List<ScheduledMessage> = decode(prefs.getString(KEY, null)).sortedBy { it.at }

    /** What to show in conversations: [all] but any being sent right now. */
    fun waiting(): List<ScheduledMessage> = synchronized(LOCK) { all().filterNot { it.id in SENDING } }

    /** Whether alarms fire on time; without the exact-alarm permission they may be minutes late. */
    fun exact(): Boolean = alarms.canScheduleExactAlarms()

    /**
     * Stores the message, copying [images] into app storage, and sets its alarm. Throws
     * [UnreadablePictures], storing nothing, if a picture can't be opened.
     */
    fun schedule(
        addresses: List<String>,
        text: String,
        images: List<Uri>,
        at: Long,
        sim: Int = Sims.NONE,
    ): ScheduledMessage {
        val id = System.currentTimeMillis()
        val mms = Mms(context)
        val files = images.indices.map { File(dir, "${id}_$it") }
        val unreadable =
            images.zip(files).mapNotNull { (uri, file) ->
                val copied =
                    runCatching {
                        context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
                    }
                uri.takeUnless { copied.isSuccess && mms.isReadable(Uri.fromFile(file)) }
            }
        if (unreadable.isNotEmpty()) {
            files.forEach { it.delete() }
            throw UnreadablePictures(unreadable)
        }
        val message = ScheduledMessage(id, addresses, text, at, files.map { Uri.fromFile(it).toString() }, sim = sim)
        synchronized(LOCK) { save(all() + message) }
        arm(message)
        return message
    }

    fun cancel(id: Long) {
        val message = all().firstOrNull { it.id == id } ?: return
        alarms.cancel(intent(id))
        forget(message)
    }

    /**
     * Sends [id] (its alarm went off, or "Send now" when [byUser]), then forgets it: from there it's
     * in the conversation, sent or not. If it can't be sent or recorded there, it stays here as
     * [ScheduledMessage.failed], with its pictures, and [Notifier.notSent] says so.
     */
    fun send(
        id: Long,
        byUser: Boolean = false,
    ) {
        // The alarm and a re-arm at app start can race: only one of them may take the message.
        val message =
            synchronized(LOCK) {
                val found = all().firstOrNull { it.id == id && id !in SENDING && (byUser || !it.failed) } ?: return
                alarms.cancel(intent(id))
                // Marked first: if sending throws or the app dies here, it must not be sent again in a
                // loop on the next boot. Only the user sends a failed one.
                save(all().map { if (it.id == id) it.copy(failed = true) else it })
                SENDING += id
                found
            }
        val repository = MessagesRepository(context)
        try {
            repository.send(message.addresses, message.text, message.attachments.map(String::toUri), message.sim)
            forget(message)
        } catch (e: Exception) {
            Log.w(TAG, "Scheduled message not sent", e)
            Notifier(context).notSent(repository.threadFor(message.addresses), message.addresses, message.text)
        } finally {
            synchronized(LOCK) { SENDING -= id }
        }
    }

    /** After a reboot or update, alarms are gone: set them again, and send anything already due. */
    fun rearm() {
        val now = System.currentTimeMillis()
        all().filterNot { it.failed }.forEach { if (it.at <= now) send(it.id) else arm(it) }
    }

    private fun arm(message: ScheduledMessage) {
        val pending = intent(message.id)
        if (exact()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, message.at, pending)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, message.at, pending)
        }
    }

    private fun intent(id: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            id.toInt(),
            // The data URI makes each message's alarm distinct, whatever the request code.
            Intent(context, ScheduledSendReceiver::class.java)
                .setAction(ACTION_SEND)
                .setData("tessera-scheduled://$id".toUri())
                .putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun forget(message: ScheduledMessage) {
        synchronized(LOCK) { save(all().filterNot { it.id == message.id }) }
        message.attachments.forEach { val _ = runCatching { File(it.toUri().path!!).delete() } }
    }

    // Committed, not applied: [send] relies on the mark being on disk before it sends.
    private fun save(list: List<ScheduledMessage>) = prefs.edit(commit = true) { putString(KEY, encode(list)) }

    private fun encode(list: List<ScheduledMessage>): String =
        JSONArray(
            list.map { m ->
                JSONObject()
                    .put("id", m.id)
                    .put("addresses", JSONArray(m.addresses))
                    .put("text", m.text)
                    .put("at", m.at)
                    .put("attachments", JSONArray(m.attachments))
                    .put("failed", m.failed)
                    .put("sim", m.sim)
            },
        ).toString()

    private fun decode(json: String?): List<ScheduledMessage> {
        if (json == null) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                ScheduledMessage(
                    id = o.getLong("id"),
                    addresses = o.getJSONArray("addresses").strings(),
                    text = o.getString("text"),
                    at = o.getLong("at"),
                    attachments = o.optJSONArray("attachments")?.strings().orEmpty(),
                    failed = o.optBoolean("failed"),
                    sim = o.optInt("sim", Sims.NONE),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun JSONArray.strings() = (0 until length()).map(::getString)

    companion object {
        private const val KEY = "messages"
        const val ACTION_SEND = "io.github.michaelmassoni.tessera.messages.SEND_SCHEDULED"
        const val EXTRA_ID = "id"
        private val LOCK = Any()

        /** Being sent in this process; guarded by [LOCK]. */
        private val SENDING = mutableSetOf<Long>()
    }
}

/** Sends a scheduled message when its alarm fires, and re-arms everything after a reboot or update. */
class ScheduledSendReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val scheduled = ScheduledMessages(context)
                when (intent.action) {
                    ScheduledMessages.ACTION_SEND -> scheduled.send(intent.getLongExtra(ScheduledMessages.EXTRA_ID, -1))

                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
                    -> scheduled.rearm()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Scheduled messages", e)
            } finally {
                pending.finish()
            }
        }
    }
}
