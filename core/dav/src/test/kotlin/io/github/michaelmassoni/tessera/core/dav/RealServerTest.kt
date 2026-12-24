package io.github.michaelmassoni.tessera.core.dav

import io.github.michaelmassoni.tessera.core.dav.testing.RealServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

/** What the apps ask of a server, asked of real ones (scripts/dav-servers.sh). */
class RealServerTest {
    private fun event(title: String) =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Tessera//Test//EN\r\nBEGIN:VEVENT\r\nUID:e\r\nDTSTAMP:20260101T000000Z\r\n" +
            "DTSTART:20400102T030000Z\r\nDTEND:20400102T040000Z\r\nSUMMARY:$title\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"

    private fun signIn(
        server: RealServer,
        kind: DavKind,
        address: String = server.address,
        password: String = RealServer.PASSWORD,
    ) = DavSignIn.discover(address, RealServer.USERNAME, password, kind)

    @Test
    fun `signing in to a real server with only its address`() =
        RealServer.each { server ->
            for (kind in DavKind.entries) {
                val account = signIn(server, kind).getOrThrow()
                assertTrue(account.home, account.home.endsWith("/tester/"))
                assertNotNull(server.client.collections(account.home))
            }
        }

    @Test
    fun `a wrong password on a real server is called that`() =
        RealServer.each { server ->
            for (kind in DavKind.entries) {
                val problem = (signIn(server, kind, password = "wrong").exceptionOrNull() as? SignInError)?.problem
                assertEquals(SignInProblem.WrongLogin, problem)
            }
        }

    @Test
    fun `a calendar on a real server`() =
        RealServer.each { server ->
            val client = server.client
            server.withCalendar("VEVENT") { calendar ->
                val home = client.findHome(server.address)
                val listed = client.calendars(home, "VEVENT").single { it.href == calendar }
                assertEquals("Tessera test", listed.displayName)
                assertEquals(true, listed.writable)
                assertTrue(client.calendars(home, "VTODO").none { it.href == calendar })
                assertTrue(client.setColor(calendar, 0xFF112233.toInt()))
                val color = client.calendars(home, "VEVENT").single { it.href == calendar }.color
                assertEquals(0xFF112233.toInt(), Dav.color(color))

                val empty = client.changes(calendar, null)!!
                assertTrue(empty.responses.isEmpty())
                val href = calendar + "e e.ics".replace(" ", "%20")
                assertEquals(201, client.put(href, event("One"), null).code)
                assertEquals("made twice", 412, client.put(href, event("Two"), null).code)
                val first = client.changes(calendar, empty.syncToken)!!
                val etag = first.responses.single().etag!!
                assertEquals(href, first.responses.single().href)
                val fetched = client.fetch(calendar, listOf(href)).single()
                assertTrue(fetched.data, "SUMMARY:One" in fetched.data.orEmpty())
                assertEquals(etag, fetched.etag)

                assertTrue(client.put(href, event("Three"), etag).code in 200..299)
                assertEquals("changed since", 412, client.put(href, event("Four"), etag).code)
                assertEquals("changed since", 412, client.delete(href, etag).code)
                val second = client.changes(calendar, first.syncToken)!!
                assertEquals(second.responses.single().etag, client.etags(calendar, component = "VEVENT").single().etag)
                assertTrue(client.delete(href, second.responses.single().etag).code in 200..299)
                val gone = client.changes(calendar, second.syncToken)!!.responses.single()
                assertEquals(404, gone.status)
                assertNull("an unknown token", client.changes(calendar, "http://example.com/unknown"))
            }
        }

    @Test
    fun `an address book on a real server`() =
        RealServer.each { server ->
            val client = server.client
            server.withAddressBook { book ->
                val home = client.findHome(server.address, DavKind.CardDav)
                assertEquals("Tessera test", client.addressBooks(home).single { it.href == book }.displayName)
                val card = "BEGIN:VCARD\r\nVERSION:3.0\r\nUID:c\r\nFN:Zoë Ng\r\nN:Ng;Zoë;;;\r\nX-OTHER:kept\r\nEND:VCARD\r\n"
                assertEquals(201, client.put("${book}c.vcf", card, null, DavKind.CardDav).code)
                val listed = client.etags(book, DavKind.CardDav).single()
                val fetched = client.fetch(book, listOf(listed.href), DavKind.CardDav).single()
                assertEquals(listed.etag, fetched.etag)
                assertTrue(fetched.data, "FN:Zoë Ng" in fetched.data.orEmpty() && "X-OTHER:kept" in fetched.data.orEmpty())
                assertEquals(listOf(listed.href), client.changes(book, null)!!.responses.map { it.href })
            }
        }

    @Test
    fun `files on a real server`() =
        RealServer.each(RealServer::hasFiles) { server ->
            val client = server.client
            val home = DavSignIn.discoverFiles(server.address, RealServer.USERNAME, RealServer.PASSWORD).getOrThrow().home
            val folder = "${home}Tessera%20test/"
            assertNull(client.files(folder))
            assertEquals(201, client.makeFolder(folder).code)
            try {
                val content = byteArrayOf(0, 1, 2, -1)
                val href = "${folder}Zo%C3%AB%20%26%20co.md"
                assertEquals(201, client.upload(href, content, "text/markdown", null).code)
                assertEquals("made twice", 412, client.upload(href, content, "text/markdown", null).code)
                val file = client.files(folder)!!.single()
                // Nextcloud writes %c3 where others write %C3.
                assertEquals(URI(href).path, URI(file.href).path)
                val down = client.download(href)!!
                assertArrayEquals(content, down.content)
                assertEquals(file.etag, down.etag)
                // Nextcloud gives versions written within the same second the same ETag.
                Thread.sleep(1_100)
                assertTrue(client.upload(href, byteArrayOf(3), "text/markdown", down.etag).code in 200..299)
                assertEquals("changed since", 412, client.upload(href, content, "text/markdown", down.etag).code)
            } finally {
                client.deleteCollection(folder)
            }
            assertNull(client.files(folder))
        }
}
