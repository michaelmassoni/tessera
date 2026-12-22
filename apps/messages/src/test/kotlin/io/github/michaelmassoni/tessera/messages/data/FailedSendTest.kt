package io.github.michaelmassoni.tessera.messages.data

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.net.toUri
import io.github.michaelmassoni.tessera.messages.MainActivity
import io.github.michaelmassoni.tessera.messages.engine.Pdu
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.IOException

/** What happens to a message that can't be sent: kept, reported once, and sent again (docs/messages.md, Failed messages). */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SplittingSmsManager::class])
class FailedSendTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val noSending = NoSending(app)
    private val store = MessageStore(app)
    private val sam = listOf("0412345678")
    private val group = listOf("0412345678", "0498765432")
    private val picture = Pdu.Part("image/jpeg", byteArrayOf(1, 2, 3, -1), name = "image_0.jpg")
    private val caption = Pdu.Part("text/plain", "Look 😀".toByteArray(), charset = Pdu.UTF_8)

    @Before fun setUp() {
        FakeTelephony.install()
        // Without it there is no SmsManager.
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING, true)
        default(true)
    }

    @After fun tearDown() {
        Foreground.openThread = null
    }

    @Suppress("DEPRECATION") // The replacements need a UserHandle and an API this doesn't test.
    private fun default(on: Boolean) {
        val roles = shadowOf(app.getSystemService(RoleManager::class.java))
        if (on) roles.addHeldRole(RoleManager.ROLE_SMS) else roles.removeHeldRole(RoleManager.ROLE_SMS)
    }

    private fun notices(): List<Notification> =
        app
            .getSystemService(NotificationManager::class.java)
            .activeNotifications
            .filter { it.tag == Notifier.NOT_SENT_TAG }
            .map { it.notification }

    private fun text(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    private fun toasts(): Int {
        ShadowLooper.idleMainLooper()
        return ShadowToast.shownToastCount()
    }

    /** The results Android will send back for the last text, one per part. */
    private fun results(): List<Intent> =
        shadowOf(app.getSystemService(SmsManager::class.java)).lastSentMultipartTextMessageParams.sentIntents.map {
            shadowOf(it).savedIntent
        }

    private fun failedMms(
        to: List<String> = group,
        parts: List<Pdu.Part> = listOf(picture, caption),
    ): Long {
        val info = MessageStore.MmsInfo(Telephony.Mms.MESSAGE_BOX_FAILED, MessageStore.TYPE_SEND_REQ, from = null, to = to, subject = "Hi")
        return store.insertMms(store.threadId(to), info, parts)!!.lastPathSegment!!.toLong()
    }

    private fun mms(): List<Pair<Long, Int>> =
        app.contentResolver
            .query(Telephony.Mms.CONTENT_URI, arrayOf("_id", "msg_box"), null, null, "_id")!!
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getInt(1)) } }

    // ---- Reporting ----

    @Test fun `a long text that fails is reported once, and opens its conversation`() {
        assertTrue(MessagesRepository(app).send(sam, "long ".repeat(100)))
        val parts = results()
        assertTrue(parts.size > 1)
        SentReceiver.finished(app, parts[0], ok = false)
        val first = notices().single()
        assertTrue(text(first).startsWith("To 0412345678: long"))
        val open = shadowOf(first.contentIntent).savedIntent
        assertEquals(store.threadId(sam), open.getLongExtra(MainActivity.EXTRA_THREAD, -1))

        app.getSystemService(NotificationManager::class.java).cancelAll()
        SentReceiver.finished(app, parts[1], ok = false)
        assertTrue(notices().isEmpty())
        assertEquals(Telephony.Sms.MESSAGE_TYPE_FAILED, app.outgoing().single().second)
    }

    @Test fun `a sent text reports nothing`() {
        MessagesRepository(app).send(sam, "hi")
        SentReceiver.finished(app, results().single(), ok = true)
        assertTrue(notices().isEmpty())
        assertEquals("hi" to Telephony.Sms.MESSAGE_TYPE_SENT, app.outgoing().single())
    }

    @Test fun `the open conversation gets a toast instead`() {
        MessagesRepository(app).send(sam, "hi")
        Foreground.openThread = store.threadId(sam)
        SentReceiver.finished(app, results().single(), ok = false)
        assertTrue(notices().isEmpty())
        assertEquals(1, toasts())
    }

    @Test fun `with notifications off it falls back to a toast`() {
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        Notifier(app).notSent(1, sam, "hi")
        assertEquals(1, toasts())
    }

    @Test fun `one notification per conversation, apart from its new messages`() {
        Notifier(app).notSent(1, sam, "one")
        Notifier(app).notSent(1, sam, "two")
        Notifier(app).notSent(2, group, "")
        assertEquals(listOf("To 0412345678, 0498765432: Picture message", "To 0412345678: two"), notices().map(::text).sorted())
        Notifier(app).cancel(1)
        assertEquals(2, notices().size)
        Notifier(app).clearNotSent(1)
        assertEquals(1, notices().size)
    }

    // ---- Not the default SMS app ----

    @Test fun `without a database row, the app's own copy fails and can be sent again`() {
        default(false)
        val repository = MessagesRepository(app)
        repository.send(sam, "one")
        val one = results().single()
        repository.send(sam, "two")
        // Each message keeps its own result, though both were sent the same way.
        SentReceiver.finished(app, one, ok = false)
        assertEquals("To 0412345678: one", text(notices().single()))
        val failed = repository.messages(null, sam).single { it.failed }
        assertEquals("one", failed.body)

        assertTrue(repository.retry(failed.id))
        assertEquals(listOf("two", "one"), repository.messages(null, sam).map { it.body })
        assertTrue(repository.messages(null, sam).none { it.failed })
        assertTrue(notices().isEmpty())
    }

    // ---- Sending that throws ----

    @Test fun `a text Android refuses stays in the conversation as not sent`() {
        assertFalse(MessagesRepository(noSending).send(sam, "hi"))
        assertEquals("hi" to Telephony.Sms.MESSAGE_TYPE_FAILED, app.outgoing().single())
        assertEquals(1, notices().size)
    }

    @Test fun `a retry that fails again keeps one copy`() {
        MessagesRepository(noSending).send(sam, "hi")
        val id = MessagesRepository(app).messages(store.threadId(sam), sam).single().id
        assertFalse(MessagesRepository(noSending).retry(id))
        assertEquals("hi" to Telephony.Sms.MESSAGE_TYPE_FAILED, app.outgoing().single())
    }

    @Test fun `a scheduled text that throws moves to the conversation and isn't sent again`() {
        val scheduled = ScheduledMessages(noSending)
        val message = scheduled.schedule(sam, "Happy birthday", emptyList(), at = 1)
        scheduled.send(message.id)
        assertTrue(scheduled.all().isEmpty())
        assertEquals("Happy birthday" to Telephony.Sms.MESSAGE_TYPE_FAILED, app.outgoing().single())
        scheduled.rearm()
        assertEquals(1, app.outgoing().size)
        assertEquals("To 0412345678: Happy birthday", text(notices().single()))
    }

    @Test fun `a scheduled message that can't be recorded either is kept, and only sent by hand`() {
        default(false)
        val scheduled = ScheduledMessages(noSending)
        val message = scheduled.schedule(group, "Happy birthday", emptyList(), at = 1)
        scheduled.send(message.id)
        assertEquals("Happy birthday", scheduled.waiting().single { it.failed }.text)
        assertEquals(1, notices().size)

        // No loop on the next start.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        scheduled.rearm()
        assertTrue(notices().isEmpty())

        ScheduledMessages(app).send(message.id, byUser = true)
        assertTrue(scheduled.all().isEmpty())
    }

    @Test fun `a reply that can't be recorded becomes the draft`() {
        default(false)
        MessagesRepository(noSending).sendOrKeep(group, "On my way")
        assertEquals("On my way", LocalThreads(app).draft(store.threadId(group)))
        assertEquals(1, notices().size)
    }

    // ---- Picture messages ----

    @Test fun `a failed group picture message is sent again whole, and replaces the failed copy`() {
        val old = failedMms()
        assertTrue(MessagesRepository(app).retry("m$old"))
        val (id, box) = mms().single()
        assertTrue(id != old)
        assertEquals(Telephony.Mms.MESSAGE_BOX_OUTBOX, box)
        assertEquals(group, store.mmsRecipients(id))
        val parts = store.mmsParts(id)
        assertEquals(listOf("image/jpeg", "text/plain"), parts.map { it.contentType })
        assertArrayEquals(picture.data, parts[0].data)
        assertEquals("Look 😀", parts[1].text())
        assertEquals(store.threadId(group), store.threadOf("content://mms/$id".toUri()))
        // A second tap finds nothing left to send.
        assertTrue(MessagesRepository(app).retry("m$old"))
        assertEquals(1, mms().size)
    }

    @Test fun `the failed copy stays if the new one isn't recorded whole`() {
        val old = failedMms()
        FakeTelephony.refuse = "part"
        assertThrows(IOException::class.java) { MessagesRepository(app).retry("m$old") }
        FakeTelephony.refuse = "pdu"
        assertThrows(IOException::class.java) { MessagesRepository(app).retry("m$old") }
        assertEquals(listOf(old to Telephony.Mms.MESSAGE_BOX_FAILED), mms())
        assertEquals(2, store.mmsParts(old).size)
    }

    @Test fun `a failed picture message with an empty picture isn't sent without it`() {
        val old = failedMms(parts = listOf(picture.copy(data = ByteArray(0)), caption))
        assertThrows(UnreadablePictures::class.java) { MessagesRepository(app).retry("m$old") }
        assertEquals(old, mms().single().first)
    }

    @Test fun `a picture message Android refuses stays as not sent`() {
        assertFalse(Mms(noSending).resend(failedMms()))
        assertEquals(Telephony.Mms.MESSAGE_BOX_FAILED, mms().single().second)
        assertEquals("To 0412345678, 0498765432: Look 😀", text(notices().single()))
    }

    @Test fun `an unreadable picture stops the message and says which`() {
        val gone = Uri.fromFile(File(app.cacheDir, "gone.jpg"))
        val error = assertThrows(UnreadablePictures::class.java) { MessagesRepository(app).send(sam, "Look", listOf(gone)) }
        assertEquals(listOf(gone), error.uris)
        assertTrue(mms().isEmpty())
        assertThrows(UnreadablePictures::class.java) { ScheduledMessages(app).schedule(sam, "Look", listOf(gone), at = 1) }
        assertNull(ScheduledMessages(app).all().firstOrNull())
    }

    @Test fun `only a message still there is reported when an MMS fails`() {
        val row = "content://mms/${failedMms()}".toUri()
        val pdu = File(app.cacheDir, "x.pdu")
        assertTrue(Mms(app).onSent(false, pdu, row))
        assertFalse(Mms(app).onSent(true, pdu, row))
        store.deleteMms(row.lastPathSegment!!.toLong())
        assertFalse(Mms(app).onSent(false, pdu, row))
    }
}
