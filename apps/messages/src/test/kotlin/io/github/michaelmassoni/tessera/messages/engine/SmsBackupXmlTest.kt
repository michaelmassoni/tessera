package io.github.michaelmassoni.tessera.messages.engine

import android.util.Xml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream

/** Under Robolectric, so the XML goes through Android's own serializer and parser. */
@RunWith(RobolectricTestRunner::class)
class SmsBackupXmlTest {
    private fun write(items: List<BackupItem>): String {
        val bytes = ByteArrayOutputStream()
        val serializer = Xml.newSerializer().apply { setOutput(bytes, "UTF-8") }
        SmsBackupXml.write(serializer, items.asSequence(), items.size, backupDate = 1_766_000_000_000)
        return bytes.toString(Charsets.UTF_8)
    }

    private fun read(xml: String): List<BackupItem> {
        val parser = Xml.newPullParser().apply { setInput(xml.reader()) }
        return buildList { SmsBackupXml.read(parser) { add(it) } }
    }

    private val sms =
        BackupSms(
            address = "+61 412 345 678",
            body = "Line one\nLine two & \"quotes\" <tags> 😀",
            date = 1_765_000_000_123,
            dateSent = 1_765_000_000_000,
            type = 1,
            read = false,
        )

    private val mms =
        BackupMms(
            date = 1_765_000_100_000,
            dateSent = 1_765_000_100_000,
            box = 2,
            read = true,
            conversation = listOf("+61412345678", "0298765432"),
            addresses = listOf(BackupMms.Addr("insert-address-token", 137), BackupMms.Addr("+61412345678", 151)),
            parts =
                listOf(
                    BackupMms.Part(0, "application/smil", contentId = "<smil>", text = "<smil></smil>"),
                    BackupMms.Part(1, "text/plain", charset = 106, contentLocation = "text0.txt", text = "Look 👀"),
                    BackupMms.Part(2, "image/jpeg", name = "photo.jpg", data = byteArrayOf(-1, -40, -1, 0, 1, 2, 127)),
                ),
            messageId = "abc@mmsc",
        )

    @Test fun `texts and picture messages survive a round trip`() {
        val xml = write(listOf(sms, mms))
        assertTrue(xml.contains("<smses count=\"2\""))
        assertEquals(listOf(sms, mms), read(xml))
    }

    @Test fun `characters XML cannot hold are left out`() {
        val odd = sms.copy(body = "a\u0000b\u000Bc\uD83D")
        assertEquals("abc", (read(write(listOf(odd))).single() as BackupSms).body)
    }

    @Test fun `reads SMS Backup and Restore files, emoji as surrogate references`() {
        val xml =
            """
            <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
            <!--File Created By SMS Backup & Restore-->
            <smses count="2" backup_set="x" backup_date="1">
              <sms protocol="0" address="0412345678" date="1700000000000" type="2" subject="null" body="Hi &#55357;&#56832;&#10;there" toa="null" sc_toa="null" service_center="null" read="1" status="-1" locked="0" date_sent="0" sub_id="1" readable_date="x" contact_name="Ada" />
              <mms date="1700000001000" ct_t="application/vnd.wap.multipart.related" msg_box="1" read="0" sub="null" m_id="m1" address="0412345678" m_type="132" readable_date="x" contact_name="Ada">
                <parts>
                  <part seq="-1" ct="application/smil" name="null" chset="null" cd="null" fn="null" cid="&lt;smil&gt;" cl="smil.xml" ctt_s="null" ctt_t="null" text="&lt;smil/&gt;" />
                  <part seq="0" ct="image/png" name="a.png" chset="null" cd="null" fn="null" cid="null" cl="a.png" ctt_s="null" ctt_t="null" text="null" data="AAEC" />
                </parts>
                <addrs>
                  <addr address="0412345678" type="137" charset="106" />
                  <addr address="0400000000" type="151" charset="106" />
                </addrs>
              </mms>
            </smses>
            """.trimIndent()
        val items = read(xml)
        val text = items[0] as BackupSms
        assertEquals("Hi 😀\nthere", text.body)
        assertEquals(2, text.type)
        val picture = items[1] as BackupMms
        assertEquals(listOf("0412345678"), picture.conversation)
        assertEquals("<smil/>", picture.parts[0].text)
        assertTrue(byteArrayOf(0, 1, 2).contentEquals(picture.parts[1].data))
        assertEquals(listOf(137, 151), picture.addresses.map { it.type })
        assertEquals(false, picture.read)
    }

    @Test(expected = SmsBackupXml.NotABackup::class)
    fun `other XML is refused`() {
        read("<?xml version='1.0'?><notes><note/></notes>")
    }
}
