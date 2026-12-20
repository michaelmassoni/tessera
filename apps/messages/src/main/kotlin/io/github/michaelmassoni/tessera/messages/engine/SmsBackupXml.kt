package io.github.michaelmassoni.tessera.messages.engine

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlSerializer
import java.text.DateFormat
import java.util.Base64
import java.util.Date

/** One message in a backup file. */
sealed interface BackupItem {
    /** When it was sent or received, epoch milliseconds. */
    val date: Long
}

/** A text, with the columns of Android's `sms` table that a backup keeps. */
data class BackupSms(
    val address: String,
    val body: String,
    override val date: Long,
    val dateSent: Long,
    /** `Telephony.Sms.TYPE`: 1 received, 2 sent, and so on. */
    val type: Int,
    val read: Boolean,
    val status: Int = -1,
    val locked: Boolean = false,
    val serviceCenter: String? = null,
) : BackupItem

/** A picture or group message: its addresses and parts, as Android's `mms` tables hold them. */
data class BackupMms(
    override val date: Long,
    val dateSent: Long,
    /** `Telephony.Mms.MESSAGE_BOX`: 1 received, 2 sent. */
    val box: Int,
    val read: Boolean,
    /** The conversation's other people; empty when the file doesn't say. */
    val conversation: List<String>,
    val addresses: List<Addr>,
    val parts: List<Part>,
    val subject: String? = null,
    val messageId: String? = null,
    val messageType: Int = if (box == 1) 132 else 128,
    val locked: Boolean = false,
) : BackupItem {
    data class Addr(
        val address: String,
        /** 137 from, 151 to, 130 cc, 129 bcc. */
        val type: Int,
        val charset: Int = 106,
    )

    data class Part(
        val seq: Int,
        val contentType: String,
        val name: String? = null,
        val charset: Int? = null,
        val contentId: String? = null,
        val contentLocation: String? = null,
        val fileName: String? = null,
        /** A text or SMIL part's text. */
        val text: String? = null,
        /** Any other part's bytes. */
        val data: ByteArray? = null,
    ) {
        override fun equals(other: Any?) =
            other is Part && seq == other.seq && contentType == other.contentType && name == other.name && charset == other.charset &&
                contentId == other.contentId && contentLocation == other.contentLocation && fileName == other.fileName &&
                text == other.text && (data?.contentEquals(other.data) ?: (other.data == null))

        override fun hashCode() = contentType.hashCode() * 31 + (text?.hashCode() ?: data?.contentHashCode() ?: 0)
    }
}

/**
 * The XML of SMS Backup & Restore, the usual way texts move between Android phones
 * (docs/messages.md). Streams both ways: a backup with years of pictures needn't fit in memory.
 */
object SmsBackupXml {
    /** The file isn't such a backup. */
    class NotABackup(
        message: String,
    ) : Exception(message)

    private const val NULL = "null"
    private const val UTF_8 = "UTF-8"

    /** Writes [count] messages from [items] to [out]; [onItem] is called after each, with how many are done. */
    fun write(
        out: XmlSerializer,
        items: Sequence<BackupItem>,
        count: Int,
        backupDate: Long,
        onItem: (Int) -> Unit = {},
    ) {
        out.startDocument(UTF_8, true)
        out.startTag(null, "smses")
        out.attribute(null, "count", count.toString())
        out.attribute(null, "backup_date", backupDate.toString())
        out.attribute(null, "type", "full")
        var done = 0
        items.forEach { item ->
            when (item) {
                is BackupSms -> writeSms(out, item)
                is BackupMms -> writeMms(out, item)
            }
            onItem(++done)
        }
        out.endTag(null, "smses")
        out.endDocument()
    }

    private fun readable(date: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date(date))

    private fun XmlSerializer.attr(
        name: String,
        value: Any?,
    ) {
        attribute(null, name, value?.toString()?.let(::clean) ?: NULL)
    }

    private fun writeSms(
        out: XmlSerializer,
        sms: BackupSms,
    ) = with(out) {
        startTag(null, "sms")
        attr("protocol", 0)
        attr("address", sms.address)
        attr("date", sms.date)
        attr("type", sms.type)
        attr("subject", null)
        attr("body", sms.body)
        attr("toa", null)
        attr("sc_toa", null)
        attr("service_center", sms.serviceCenter)
        attr("read", if (sms.read) 1 else 0)
        attr("status", sms.status)
        attr("locked", if (sms.locked) 1 else 0)
        attr("date_sent", sms.dateSent)
        attr("sub_id", -1)
        attr("readable_date", readable(sms.date))
        attr("contact_name", "(Unknown)")
        endTag(null, "sms")
    }

    private fun writeMms(
        out: XmlSerializer,
        mms: BackupMms,
    ) = with(out) {
        startTag(null, "mms")
        attr("date", mms.date)
        attr("date_sent", mms.dateSent / 1000)
        attr("msg_box", mms.box)
        attr("read", if (mms.read) 1 else 0)
        attr("seen", 1)
        attr("sub", mms.subject)
        attr("sub_cs", if (mms.subject == null) null else 106)
        attr("m_id", mms.messageId)
        attr("m_type", mms.messageType)
        attr("ct_t", "application/vnd.wap.multipart.related")
        attr("m_cls", "personal")
        attr("v", 18)
        attr("text_only", if (mms.parts.all { it.data == null }) 1 else 0)
        attr("locked", if (mms.locked) 1 else 0)
        attr("sub_id", -1)
        attr("address", mms.conversation.joinToString("~"))
        attr("readable_date", readable(mms.date))
        attr("contact_name", "(Unknown)")
        startTag(null, "parts")
        mms.parts.forEach { p ->
            startTag(null, "part")
            attr("seq", p.seq)
            attr("ct", p.contentType)
            attr("name", p.name)
            attr("chset", p.charset)
            attr("cd", null)
            attr("fn", p.fileName)
            attr("cid", p.contentId)
            attr("cl", p.contentLocation)
            attr("ctt_s", null)
            attr("ctt_t", null)
            attr("text", p.text)
            p.data?.let { attribute(null, "data", Base64.getEncoder().encodeToString(it)) }
            endTag(null, "part")
        }
        endTag(null, "parts")
        startTag(null, "addrs")
        mms.addresses.forEach { a ->
            startTag(null, "addr")
            attr("address", a.address)
            attr("type", a.type)
            attr("charset", a.charset)
            endTag(null, "addr")
        }
        endTag(null, "addrs")
        endTag(null, "mms")
    }

    /** Leaves out what XML 1.0 can't hold (control characters, lone surrogates). */
    fun clean(s: String): String {
        if (s.all(::allowed)) return s
        val b = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> {
                    b.append(c).append(s[i + 1])
                    i++
                }

                // A lone surrogate isn't allowed either.
                allowed(c) -> {
                    b.append(c)
                }
            }
            i++
        }
        return b.toString()
    }

    private fun allowed(c: Char) = c == '\t' || c == '\n' || c == '\r' || (c >= ' ' && c != '￾' && c != '￿' && !c.isSurrogate())

    /**
     * Reads a backup from [parser], calling [onItem] for each message (after [onCount] with the
     * file's count, when it has one). Throws [NotABackup] when the file isn't one. Unknown elements
     * and attributes are skipped.
     */
    fun read(
        parser: XmlPullParser,
        onCount: (Int) -> Unit = {},
        onItem: (BackupItem) -> Unit,
    ) {
        var event = parser.eventType
        while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) event = parser.next()
        if (event != XmlPullParser.START_TAG || parser.name != "smses") throw NotABackup("root is ${parser.name}")
        parser.int("count", -1).takeIf { it >= 0 }?.let(onCount)
        while (true) {
            event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            if (event != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "sms" -> readSms(parser)?.let(onItem)
                "mms" -> readMms(parser)?.let(onItem)
            }
        }
    }

    private fun XmlPullParser.value(name: String): String? = getAttributeValue(null, name)?.takeIf { it != NULL }

    private fun XmlPullParser.int(
        name: String,
        default: Int,
    ) = value(name)?.toIntOrNull() ?: default

    private fun XmlPullParser.long(name: String) = value(name)?.toLongOrNull()

    private fun readSms(p: XmlPullParser): BackupSms? {
        val date = p.long("date") ?: return null
        return BackupSms(
            address = p.value("address").orEmpty(),
            body = p.value("body").orEmpty(),
            date = date,
            dateSent = p.long("date_sent") ?: 0,
            type = p.int("type", 1),
            read = p.int("read", 1) == 1,
            status = p.int("status", -1),
            locked = p.int("locked", 0) == 1,
            serviceCenter = p.value("service_center"),
        )
    }

    private fun readMms(p: XmlPullParser): BackupMms? {
        val date = p.long("date")
        val box = p.int("msg_box", 1)
        val read = p.int("read", 1) == 1
        val conversation =
            p
                .value("address")
                .orEmpty()
                .split('~')
                .map(String::trim)
                .filter(String::isNotEmpty)
        val subject = p.value("sub")
        val messageId = p.value("m_id")
        val messageType = p.int("m_type", if (box == 1) 132 else 128)
        val locked = p.int("locked", 0) == 1
        val dateSent = (p.long("date_sent") ?: 0) * 1000
        val parts = mutableListOf<BackupMms.Part>()
        val addresses = mutableListOf<BackupMms.Addr>()
        val depth = p.depth
        while (true) {
            val event = p.next()
            if (event == XmlPullParser.END_DOCUMENT || (event == XmlPullParser.END_TAG && p.depth == depth)) break
            if (event != XmlPullParser.START_TAG) continue
            when (p.name) {
                "part" -> {
                    val ct = p.value("ct") ?: continue
                    val data = p.value("data")?.let { runCatching { Base64.getMimeDecoder().decode(it) }.getOrNull() }
                    parts +=
                        BackupMms.Part(
                            seq = p.int("seq", 0),
                            contentType = ct,
                            name = p.value("name"),
                            charset = p.value("chset")?.toIntOrNull(),
                            contentId = p.value("cid"),
                            contentLocation = p.value("cl"),
                            fileName = p.value("fn"),
                            text = if (data == null) p.value("text") else null,
                            data = data,
                        )
                }

                "addr" -> {
                    p.value("address")?.let { addresses += BackupMms.Addr(it, p.int("type", 151), p.int("charset", 106)) }
                }
            }
        }
        return BackupMms(
            date = date ?: return null,
            dateSent = dateSent,
            box = box,
            read = read,
            conversation = conversation,
            addresses = addresses,
            parts = parts,
            subject = subject,
            messageId = messageId,
            messageType = messageType,
            locked = locked,
        )
    }
}
