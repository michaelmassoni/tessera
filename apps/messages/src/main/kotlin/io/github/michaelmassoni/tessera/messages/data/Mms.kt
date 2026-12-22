package io.github.michaelmassoni.tessera.messages.data

import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.scale
import io.github.michaelmassoni.tessera.messages.engine.Addresses
import io.github.michaelmassoni.tessera.messages.engine.Pdu
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

/** Pictures ([uris]) that can't be opened or made small enough to send, so nothing was sent. */
class UnreadablePictures(
    val uris: List<Uri>,
    cause: Throwable? = null,
) : IOException("Pictures that can't be read: ${uris.size}", cause)

/**
 * Picture and group messages. Android moves the bytes (`SmsManager` downloads and sends PDUs over
 * the carrier's MMS connection); the app builds and reads the PDUs and records the messages.
 * Calls block; run them off the main thread.
 */
class Mms(
    private val context: Context,
) {
    private val store = MessageStore(context)

    private fun dir() = File(context.cacheDir, "mms").apply { mkdirs() }

    private fun uriFor(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.mms", file)

    private fun smsManager(subscription: Int): SmsManager = SimCards(context).smsManager(subscription)

    // ---- Receiving ----

    /**
     * A WAP push announced a new MMS. Records it straight away (so it shows even if the download
     * fails, with a Download button), then downloads it.
     */
    fun onNotification(
        pdu: ByteArray,
        subscription: Int,
    ): Long? {
        val n = Pdu.parseNotification(pdu)
        val from = n.from ?: UNKNOWN
        val thread = store.threadId(listOf(from))
        val row =
            store.insertMms(
                thread,
                MessageStore.MmsInfo(
                    box = Telephony.Mms.MESSAGE_BOX_INBOX,
                    type = MessageStore.TYPE_NOTIFICATION,
                    from = from,
                    to = emptyList(),
                    subject = n.subject,
                    transactionId = n.transactionId,
                    contentLocation = n.contentLocation,
                    expiry = n.expiry,
                    size = n.size,
                    subscription = subscription,
                ),
                emptyList(),
            ) ?: return null
        val id = row.lastPathSegment?.toLongOrNull() ?: return thread
        download(id, n.contentLocation, n.transactionId, subscription)
        return thread
    }

    /** Downloads (again) the MMS recorded as notification row [id]. */
    fun retry(id: Long) {
        context.contentResolver
            .query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms.CONTENT_LOCATION, Telephony.Mms.TRANSACTION_ID, Telephony.Mms.SUBSCRIPTION_ID),
                "${Telephony.Mms._ID} = ?",
                arrayOf(id.toString()),
                null,
            )?.use { c -> if (c.moveToFirst()) download(id, c.getString(0) ?: return, c.getString(1).orEmpty(), c.getInt(2)) }
    }

    private fun download(
        id: Long,
        location: String,
        transactionId: String,
        subscription: Int,
    ) {
        val file = File(dir(), "download-$id.pdu").apply { delete() }
        val done =
            Intent(context, MmsDownloadedReceiver::class.java)
                .putExtra(EXTRA_ROW, id)
                .putExtra(EXTRA_FILE, file.path)
                .putExtra(EXTRA_TRANSACTION, transactionId)
                .putExtra(EXTRA_SUBSCRIPTION, subscription)
        val pending =
            PendingIntent.getBroadcast(
                context,
                id.toInt(),
                done,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        smsManager(subscription).downloadMultimediaMessage(context, location, uriFor(file), null, pending)
    }

    /** The download finished; on success, records the full message and acknowledges it. */
    fun onDownloaded(
        ok: Boolean,
        id: Long,
        file: File,
        transactionId: String,
        subscription: Int,
    ): Long? {
        val bytes = if (ok && file.exists()) file.readBytes() else null
        file.delete()
        val retrieved = bytes?.let { runCatching { Pdu.parseRetrieved(it) }.getOrNull() } ?: return null
        val own = ownNumbers()
        val from = retrieved.from ?: UNKNOWN
        val others = (retrieved.to + retrieved.cc).filterNot { a -> own.any { Addresses.same(it, a) } }
        // A group conversation is everyone but us; a message only to us is a one-to-one thread.
        val participants =
            (
                listOf(from) +
                    if (retrieved.to.size + retrieved.cc.size >
                        1
                    ) {
                        others
                    } else {
                        emptyList()
                    }
            ).distinctBy(Addresses::normalize)
        val thread = store.threadId(participants)
        store.insertMms(
            thread,
            MessageStore.MmsInfo(
                box = Telephony.Mms.MESSAGE_BOX_INBOX,
                type = MessageStore.TYPE_RETRIEVE_CONF,
                from = from,
                to = retrieved.to,
                cc = retrieved.cc,
                date = retrieved.date ?: (System.currentTimeMillis() / 1000),
                subject = retrieved.subject,
                transactionId = retrieved.transactionId ?: transactionId,
                messageId = retrieved.messageId,
                subscription = subscription,
            ),
            retrieved.parts,
        )
        store.deleteMms(id)
        // Tell the MMSC we have it, or it may send the notification again.
        val ack = retrieved.transactionId?.let(Pdu::acknowledge) ?: Pdu.notifyResponse(transactionId)
        val _ = runCatching { sendPdu(ack, subscription, null) }
        return thread
    }

    // ---- Sending ----

    /**
     * Sends [text] and [images] to [recipients] as one MMS (a group message if several) on the SIM
     * [subscription] (-1: Android's default). False when
     * it couldn't be sent but is kept in the conversation as not sent; throws when nothing was
     * recorded, with [UnreadablePictures] if a picture can't be opened (nothing is sent without it).
     */
    fun send(
        recipients: List<String>,
        text: String,
        images: List<Uri>,
        subscription: Int,
    ): Boolean {
        val manager = smsManager(subscription)
        val limit =
            runCatching { manager.carrierConfigValues.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, DEFAULT_LIMIT) }
                .getOrDefault(DEFAULT_LIMIT)
                .takeIf { it > 0 } ?: DEFAULT_LIMIT
        val perImage = if (images.isEmpty()) 0 else (limit - OVERHEAD) / images.size
        val pictures = images.map { it to compress(it, perImage) }
        val unreadable = pictures.filter { it.second == null }.map { it.first }
        if (unreadable.isNotEmpty()) throw UnreadablePictures(unreadable)
        val parts =
            buildList {
                pictures.forEachIndexed { i, (_, jpeg) -> jpeg?.let { add(Pdu.Part("image/jpeg", it, name = "image_$i.jpg")) } }
                if (text.isNotBlank()) add(Pdu.Part("text/plain", text.toByteArray(), charset = Pdu.UTF_8))
            }
        require(parts.isNotEmpty()) { "Nothing to send" }
        val row = if (context.isDefaultSmsApp()) record(store.threadId(recipients), recipients, parts, null, subscription) else null
        return handOver(recipients, parts, null, row, subscription)
    }

    /**
     * Sends the failed MMS [id] again from its stored parts, as a new message. The failed copy goes
     * only once the new one is stored whole. Returns and throws like [send].
     */
    fun resend(id: Long): Boolean {
        val uri = ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, id)
        val (thread, subject, sim) =
            context.contentResolver
                .query(
                    uri,
                    arrayOf(Telephony.Mms.THREAD_ID, Telephony.Mms.SUBJECT, Telephony.Mms.SUBSCRIPTION_ID),
                    "${Telephony.Mms.MESSAGE_BOX} = ${Telephony.Mms.MESSAGE_BOX_FAILED}",
                    null,
                    null,
                )?.use { c -> if (c.moveToFirst()) Triple(c.getLong(0), c.getString(1)?.takeIf(String::isNotBlank), c.getInt(2)) else null }
                // Already sent again, or deleted.
                ?: return true
        val recipients = store.mmsRecipients(id).ifEmpty { MessagesRepository(context).addresses(thread) }
        val parts =
            try {
                store.mmsParts(id)
            } catch (e: IOException) {
                throw UnreadablePictures(emptyList(), e)
            }
        require(recipients.isNotEmpty() && parts.isNotEmpty()) { "Nothing to send again in MMS $id" }
        val subscription = SimCards(context).forSending(sim) { thread }
        val row =
            if (context.isDefaultSmsApp()) {
                record(thread, recipients, parts, subject, subscription) ?: throw IOException("Not recorded")
            } else {
                null
            }
        if (row != null) {
            val copied = runCatching { store.mmsParts(ContentUris.parseId(row)) }.getOrNull()
            if (copied?.map { it.contentType to it.data.size } != parts.map { it.contentType to it.data.size }) {
                context.contentResolver.delete(row, null, null)
                throw IOException("MMS $id wasn't copied whole")
            }
            store.deleteMms(id)
        }
        Notifier(context).clearNotSent(thread)
        return handOver(recipients, parts, subject, row, subscription)
    }

    private fun record(
        thread: Long,
        recipients: List<String>,
        parts: List<Pdu.Part>,
        subject: String?,
        subscription: Int,
    ): Uri? =
        store.insertMms(
            thread,
            MessageStore.MmsInfo(
                box = Telephony.Mms.MESSAGE_BOX_OUTBOX,
                type = MessageStore.TYPE_SEND_REQ,
                from = null,
                to = recipients,
                subject = subject,
                subscription = subscription,
            ),
            parts,
        )

    /** Gives the message to Android. If that throws, a recorded message is marked and reported as not sent. */
    private fun handOver(
        recipients: List<String>,
        parts: List<Pdu.Part>,
        subject: String?,
        row: Uri?,
        subscription: Int,
    ): Boolean {
        val text = parts.filter { it.isText }.joinToString("\n") { it.text() }
        try {
            val transaction = UUID.randomUUID().toString().take(TRANSACTION_LENGTH)
            sendPdu(Pdu.sendRequest(recipients, parts, transaction, subject), subscription, row, recipients, text)
            return true
        } catch (e: Exception) {
            if (row == null) throw e
            Log.w(TAG, "MMS not sent", e)
            store.setMmsBox(row, Telephony.Mms.MESSAGE_BOX_FAILED)
            Notifier(context).notSent(store.threadOf(row), recipients, text)
            return false
        }
    }

    /** Sends [pdu]. [recipients] and [text] describe a message, to report it if it fails; an acknowledgement has none. */
    private fun sendPdu(
        pdu: ByteArray,
        subscription: Int,
        row: Uri?,
        recipients: List<String>? = null,
        text: String = "",
    ) {
        val file = File(dir(), "send-${UUID.randomUUID()}.pdu").apply { writeBytes(pdu) }
        val sent =
            Intent(context, MmsSentReceiver::class.java)
                .putExtra(EXTRA_FILE, file.path)
                .putExtra(SentReceiver.EXTRA_TEXT, text.take(SentReceiver.PREVIEW))
                .apply {
                    recipients?.let { putExtra(SentReceiver.EXTRA_ADDRESSES, it.toTypedArray()) }
                    row?.let { putExtra(EXTRA_ROW_URI, it.toString()) }
                }
        val pending =
            PendingIntent.getBroadcast(
                context,
                file.name.hashCode(),
                sent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        try {
            smsManager(subscription).sendMultimediaMessage(context, uriFor(file), null, null, pending)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    /** Records the outcome; true if it failed and is still there to tell about. */
    fun onSent(
        ok: Boolean,
        file: File,
        row: Uri?,
    ): Boolean {
        file.delete()
        val box = if (ok) Telephony.Mms.MESSAGE_BOX_SENT else Telephony.Mms.MESSAGE_BOX_FAILED
        // The database can refuse the write (no longer the default app): still say it failed.
        val there = row == null || runCatching { store.setMmsBox(row, box) }.getOrDefault(true)
        return !ok && there
    }

    /** Whether [uri] opens as a picture, checked before keeping it for later. */
    fun isReadable(uri: Uri): Boolean = decode(uri) != null

    private fun decode(uri: Uri): Bitmap? =
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > MAX_SIDE) decoder.setTargetSampleSize((longest + MAX_SIDE - 1) / MAX_SIDE)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()

    /** Scales and re-encodes a picture as JPEG to fit in [maxBytes]. */
    private fun compress(
        uri: Uri,
        maxBytes: Int,
    ): ByteArray? {
        var bitmap = decode(uri) ?: return null
        repeat(SHRINK_STEPS) {
            for (quality in QUALITIES) {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                if (out.size() <= maxBytes) return out.toByteArray()
            }
            bitmap = bitmap.scale((bitmap.width * SHRINK).toInt().coerceAtLeast(1), (bitmap.height * SHRINK).toInt().coerceAtLeast(1))
        }
        return null
    }

    /** Our own numbers, to leave out of group conversations (and imports); empty if Android won't say. */
    fun ownNumbers(): Set<String> {
        // The default SMS role usually grants these; nothing asks for them separately.
        val granted =
            listOf(Manifest.permission.READ_PHONE_NUMBERS, Manifest.permission.READ_PHONE_STATE).all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        if (!granted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return emptySet()
        return try {
            val subscriptions = context.getSystemService(SubscriptionManager::class.java)
            subscriptions.activeSubscriptionInfoList
                .orEmpty()
                .map {
                    subscriptions.getPhoneNumber(it.subscriptionId)
                }.filter { it.isNotBlank() }
                .toSet()
        } catch (_: SecurityException) {
            emptySet()
        }
    }

    companion object {
        const val EXTRA_ROW = "row"
        const val EXTRA_ROW_URI = "row_uri"
        const val EXTRA_FILE = "file"
        const val EXTRA_TRANSACTION = "transaction"
        const val EXTRA_SUBSCRIPTION = "subscription"

        private const val UNKNOWN = "Unknown"
        private const val DEFAULT_LIMIT = 300 * 1024
        private const val OVERHEAD = 8 * 1024
        private const val MAX_SIDE = 1600
        private const val SHRINK = 0.75f
        private const val SHRINK_STEPS = 6
        private const val TRANSACTION_LENGTH = 20
        private val QUALITIES = listOf(85, 70, 55)
    }
}
