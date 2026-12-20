package io.github.michaelmassoni.tessera.messages.data

import android.content.ContentProviderOperation
import android.content.Context
import android.net.Uri
import android.provider.Telephony
import android.util.Xml
import androidx.core.net.toUri
import io.github.michaelmassoni.tessera.messages.engine.Addresses
import io.github.michaelmassoni.tessera.messages.engine.BackupItem
import io.github.michaelmassoni.tessera.messages.engine.BackupMms
import io.github.michaelmassoni.tessera.messages.engine.BackupSms
import io.github.michaelmassoni.tessera.messages.engine.Pdu
import io.github.michaelmassoni.tessera.messages.engine.SmsBackupXml
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Exports every text and picture message to a backup file, and imports one into Android's
 * message database (docs/messages.md, Export and import). Calls block; run them off the main thread.
 */
class MessageBackup(
    private val context: Context,
) {
    private val resolver = context.contentResolver

    /** How an import went: messages added, and those skipped (already here, or unusable). */
    data class Imported(
        val added: Int,
        val skipped: Int,
    )

    // ---- Export ----

    /** Messages an export would write. Picture messages never downloaded have nothing to keep. */
    fun count(): Int = countOf(Telephony.Sms.CONTENT_URI, SMS_KEPT) + countOf(Telephony.Mms.CONTENT_URI, MMS_KEPT)

    private fun countOf(
        uri: Uri,
        selection: String,
    ) = resolver.query(uri, arrayOf("_id"), selection, null, null)?.use { it.count } ?: 0

    /** Writes every message to [out], oldest texts first then picture messages; returns how many. */
    fun export(
        out: OutputStream,
        onProgress: (done: Int, total: Int) -> Unit,
    ): Int {
        val total = count()
        var written = 0
        val buffered = BufferedOutputStream(out, BUFFER)
        val serializer = Xml.newSerializer().apply { setOutput(buffered, "UTF-8") }
        SmsBackupXml.write(serializer, texts() + pictureMessages(), total, System.currentTimeMillis()) {
            written = it
            onProgress(it, total)
        }
        serializer.flush()
        buffered.flush()
        return written
    }

    private fun texts(): Sequence<BackupItem> =
        sequence {
            resolver
                .query(
                    Telephony.Sms.CONTENT_URI,
                    arrayOf("address", "body", "date", "date_sent", "type", "read", "status", "locked", "service_center"),
                    SMS_KEPT,
                    null,
                    "date ASC",
                )?.use { c ->
                    while (c.moveToNext()) {
                        yield(
                            BackupSms(
                                address = c.getString(0).orEmpty(),
                                body = c.getString(1).orEmpty(),
                                date = c.getLong(2),
                                dateSent = c.getLong(3),
                                type = c.getInt(4),
                                read = c.getInt(5) == 1,
                                status = c.getInt(6),
                                locked = c.getInt(7) == 1,
                                serviceCenter = c.getString(8),
                            ),
                        )
                    }
                }
        }

    private fun pictureMessages(): Sequence<BackupItem> =
        sequence {
            val repository = MessagesRepository(context)
            val threads = HashMap<Long, List<String>>()
            resolver
                .query(
                    Telephony.Mms.CONTENT_URI,
                    arrayOf("_id", "date", "date_sent", "msg_box", "read", "sub", "m_id", "m_type", "locked", "thread_id"),
                    MMS_KEPT,
                    null,
                    "date ASC",
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val thread = c.getLong(9)
                        yield(
                            BackupMms(
                                // MMS dates are in seconds; the file has milliseconds.
                                date = c.getLong(1) * 1000,
                                dateSent = c.getLong(2) * 1000,
                                box = c.getInt(3),
                                read = c.getInt(4) == 1,
                                conversation = threads.getOrPut(thread) { repository.addresses(thread) },
                                addresses = addresses(id),
                                parts = parts(id),
                                subject = c.getString(5)?.takeIf { it.isNotBlank() },
                                messageId = c.getString(6),
                                messageType = c.getInt(7),
                                locked = c.getInt(8) == 1,
                            ),
                        )
                    }
                }
        }

    private fun addresses(mms: Long): List<BackupMms.Addr> =
        resolver
            .query("content://mms/$mms/addr".toUri(), arrayOf("address", "type", "charset"), null, null, null)
            ?.use { c ->
                buildList { while (c.moveToNext()) c.getString(0)?.let { add(BackupMms.Addr(it, c.getInt(1), c.getInt(2))) } }
            }.orEmpty()

    private fun parts(mms: Long): List<BackupMms.Part> =
        resolver
            .query(
                "content://mms/part".toUri(),
                arrayOf("_id", "seq", "ct", "name", "chset", "cid", "cl", "fn", "text"),
                "mid = ?",
                arrayOf(mms.toString()),
                "seq ASC",
            )?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val type = c.getString(2) ?: continue
                        val text = type == "application/smil" || (type.startsWith("text/") && type != "text/x-vcard")
                        val data =
                            if (text) {
                                null
                            } else {
                                runCatching {
                                    resolver
                                        .openInputStream(
                                            "content://mms/part/${c.getLong(0)}".toUri(),
                                        )?.use { it.readBytes() }
                                }.getOrNull() ?: continue
                            }
                        add(
                            BackupMms.Part(
                                seq = c.getInt(1),
                                contentType = type,
                                name = c.getString(3),
                                charset = if (c.isNull(4)) null else c.getInt(4),
                                contentId = c.getString(5),
                                contentLocation = c.getString(6),
                                fileName = c.getString(7),
                                text = if (text) c.getString(8).orEmpty() else null,
                                data = data,
                            ),
                        )
                    }
                }
            }.orEmpty()

    // ---- Import ----

    /**
     * Adds the messages in [input] that aren't on the phone yet. Needs the default SMS app.
     * Throws [SmsBackupXml.NotABackup] for a file that isn't a backup.
     */
    fun import(
        input: InputStream,
        onProgress: (done: Int, total: Int) -> Unit,
    ): Imported {
        val store = MessageStore(context)
        val texts = existingTexts()
        val pictures = existingPictureMessages()
        val own = Mms(context).ownNumbers()
        val threads = HashMap<Set<String>, Long>()
        val batch = ArrayList<ContentProviderOperation>()
        var total = 0
        var done = 0
        var added = 0
        var skipped = 0

        fun flush() {
            if (batch.isEmpty()) return
            resolver.applyBatch(Telephony.Sms.CONTENT_URI.authority!!, batch)
            batch.clear()
        }

        fun thread(addresses: List<String>) = threads.getOrPut(addresses.toSet()) { store.threadId(addresses) }

        val parser = Xml.newPullParser().apply { setInput(BufferedInputStream(input, BUFFER), null) }
        SmsBackupXml.read(parser, onCount = { total = it }) { item ->
            when (item) {
                is BackupSms -> {
                    if (item.address.isBlank() || !texts.add(textKey(item.date, item.type, item.body))) {
                        skipped++
                    } else {
                        batch +=
                            ContentProviderOperation
                                .newInsert(Telephony.Sms.CONTENT_URI)
                                .withValue(Telephony.Sms.ADDRESS, item.address)
                                .withValue(Telephony.Sms.BODY, item.body)
                                .withValue(Telephony.Sms.DATE, item.date)
                                .withValue(Telephony.Sms.DATE_SENT, item.dateSent)
                                .withValue(Telephony.Sms.TYPE, item.type)
                                .withValue(Telephony.Sms.READ, if (item.read) 1 else 0)
                                .withValue(Telephony.Sms.SEEN, 1)
                                .withValue(Telephony.Sms.STATUS, item.status)
                                .withValue(Telephony.Sms.LOCKED, if (item.locked) 1 else 0)
                                .withValue(Telephony.Sms.THREAD_ID, thread(listOf(item.address)))
                                .build()
                        added++
                        if (batch.size >= BATCH) flush()
                    }
                }

                is BackupMms -> {
                    val people = conversation(item, own)
                    if (people.isEmpty() || item.parts.isEmpty() || !pictures.add(pictureKey(item.date / 1000, item.box))) {
                        skipped++
                    } else {
                        insertPictureMessage(store, thread(people), item)
                        added++
                    }
                }
            }
            onProgress(++done, maxOf(total, done))
        }
        flush()
        return Imported(added, skipped)
    }

    /** Who a picture message's conversation is with: as the file says, or its addresses minus us. */
    private fun conversation(
        mms: BackupMms,
        own: Set<String>,
    ): List<String> {
        if (mms.conversation.isNotEmpty()) return mms.conversation
        val received = mms.box == Telephony.Mms.MESSAGE_BOX_INBOX
        return mms.addresses
            .filter { it.type == TO || it.type == CC || (received && it.type == FROM) }
            .map { it.address }
            .filter { a -> a != "insert-address-token" && own.none { Addresses.same(it, a) } }
            .distinct()
    }

    private fun insertPictureMessage(
        store: MessageStore,
        thread: Long,
        mms: BackupMms,
    ) {
        val from =
            mms.addresses
                .firstOrNull { it.type == FROM }
                ?.address
                ?.takeIf { it != "insert-address-token" }
        store.insertMms(
            thread,
            MessageStore.MmsInfo(
                box = mms.box,
                type = mms.messageType,
                from = from,
                to = mms.addresses.filter { it.type == TO }.map { it.address },
                cc = mms.addresses.filter { it.type == CC }.map { it.address },
                date = mms.date / 1000,
                subject = mms.subject,
                messageId = mms.messageId,
                read = mms.read,
            ),
            mms.parts.map { p ->
                val text = p.data == null
                Pdu.Part(
                    contentType = p.contentType,
                    data = p.data ?: p.text.orEmpty().toByteArray(),
                    name = p.name ?: p.fileName,
                    charset = if (text) Pdu.UTF_8 else p.charset,
                    contentId = p.contentId,
                    contentLocation = p.contentLocation,
                )
            },
        )
    }

    private fun textKey(
        date: Long,
        type: Int,
        body: String,
    ) = "$date|$type|${body.hashCode()}"

    private fun pictureKey(
        dateSeconds: Long,
        box: Int,
    ) = "$dateSeconds|$box"

    private fun existingTexts(): HashSet<String> =
        resolver
            .query(Telephony.Sms.CONTENT_URI, arrayOf("date", "type", "body"), null, null, null)
            ?.use { c ->
                HashSet<String>(
                    c.count * 2,
                ).apply { while (c.moveToNext()) add(textKey(c.getLong(0), c.getInt(1), c.getString(2).orEmpty())) }
            }
            ?: HashSet()

    private fun existingPictureMessages(): HashSet<String> =
        resolver
            .query(Telephony.Mms.CONTENT_URI, arrayOf("date", "msg_box"), null, null, null)
            ?.use { c -> HashSet<String>(c.count * 2).apply { while (c.moveToNext()) add(pictureKey(c.getLong(0), c.getInt(1))) } }
            ?: HashSet()

    private companion object {
        /** Drafts aren't messages yet. */
        const val SMS_KEPT = "type != 3"

        /** Picture messages that were downloaded (not just announced). */
        const val MMS_KEPT = "m_type != 130"
        const val BATCH = 200
        const val BUFFER = 64 * 1024
        const val FROM = 137
        const val TO = 151
        const val CC = 130
    }
}
