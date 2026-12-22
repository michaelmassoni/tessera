package io.github.michaelmassoni.tessera.messages.data

import android.app.Application
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.provider.Telephony
import android.telephony.SubscriptionManager
import io.github.michaelmassoni.tessera.messages.engine.Pdu
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSubscriptionManager.SubscriptionInfoBuilder

/** Which SIM messages are recorded as sent on (docs/messages.md, Two SIMs). */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SplittingSmsManager::class])
class TwoSimsTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    /** Sending fails, so messages stay as not sent and can be tried again. */
    private val noSending = NoSending(app)
    private val store = MessageStore(app)
    private val sam = listOf("0412345678")

    @Suppress("DEPRECATION") // The replacement needs a UserHandle and an API this doesn't test.
    @Before
    fun setUp() {
        FakeTelephony.install()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING, true)
        shadowOf(app.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS)
        sims(HOME, WORK)
    }

    private fun sims(vararg ids: Int) =
        shadowOf(app.getSystemService(SubscriptionManager::class.java)).setActiveSubscriptionInfos(
            *ids
                .mapIndexed { slot, id ->
                    SubscriptionInfoBuilder
                        .newBuilder()
                        .setId(id)
                        .setSimSlotIndex(slot)
                        .setDisplayName("SIM $id")
                        .buildSubscriptionInfo()
                }.toTypedArray(),
        )

    private fun received(sim: Int) = store.insertIncomingSms(sam.single(), "Hello", System.currentTimeMillis(), sim)

    private fun sentOn(): List<Int> = MessagesRepository(app).messages(store.threadId(sam), sam).filter { it.outgoing }.map { it.sim }

    @Test fun `a reply goes out on the SIM that received the message`() {
        received(WORK)
        MessagesRepository(noSending).sendOrKeep(sam, "Hi")
        assertEquals(listOf(WORK), sentOn())
    }

    @Test fun `the chosen SIM is used, and trying again keeps it`() {
        received(WORK)
        MessagesRepository(noSending).send(sam, "Hi", sim = HOME)
        assertEquals(listOf(HOME), sentOn())
        received(WORK)
        val failed = MessagesRepository(app).messages(store.threadId(sam), sam).single { it.outgoing }
        MessagesRepository(noSending).retry(failed.id)
        assertEquals(listOf(HOME), sentOn())
    }

    @Test fun `a picture message tried again keeps its SIM`() {
        val info =
            MessageStore.MmsInfo(
                Telephony.Mms.MESSAGE_BOX_FAILED,
                MessageStore.TYPE_SEND_REQ,
                from = null,
                to = sam,
                subscription = HOME,
            )
        val text = Pdu.Part("text/plain", "Look".toByteArray(), charset = Pdu.UTF_8)
        val id = store.insertMms(store.threadId(sam), info, listOf(text))!!.lastPathSegment
        received(WORK)
        MessagesRepository(noSending).retry("m$id")
        assertEquals(listOf(HOME), sentOn())
    }

    @Test fun `a scheduled message keeps the SIM it was scheduled with, unless that's gone`() {
        received(WORK)
        val scheduled = ScheduledMessages(noSending)
        scheduled.send(scheduled.schedule(sam, "One", emptyList(), at = 1, sim = HOME).id)
        assertEquals(listOf(HOME), sentOn())
        val later = scheduled.schedule(sam, "Two", emptyList(), at = 1, sim = HOME)
        sims(OTHER, WORK)
        scheduled.send(later.id)
        assertEquals(listOf(HOME, WORK), sentOn())
    }

    @Test fun `with one SIM the choice is left to Android`() {
        sims(HOME)
        received(HOME)
        MessagesRepository(noSending).send(sam, "Hi", sim = HOME)
        val recorded =
            app.contentResolver
                .query(Telephony.Sms.CONTENT_URI, arrayOf("sub_id"), "type != ${Telephony.Sms.MESSAGE_TYPE_INBOX}", null, null)!!
                .use { c -> buildList { while (c.moveToNext()) add(c.isNull(0)) } }
        assertEquals(listOf(true), recorded)
    }

    private companion object {
        const val HOME = 3
        const val WORK = 5
        const val OTHER = 8
    }
}
