package io.github.michaelmassoni.tessera.notes.sync

import io.github.michaelmassoni.tessera.core.dav.DavClient
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.testing.RealServer
import io.github.michaelmassoni.tessera.notes.data.NoteRepository
import io.github.michaelmassoni.tessera.notes.engine.Note
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URLDecoder

/** Two phones and a pretend file server. */
class NoteSyncerTest {
    @get:Rule val temp = TemporaryFolder()

    private class Server :
        Dispatcher(),
        AutoCloseable {
        class Stored(
            val etag: String,
            val content: ByteArray,
        )

        val files = sortedMapOf<String, Stored>()
        val folders = mutableSetOf<String>()
        val writes = mutableListOf<String>()
        var version = 0

        /** Off: a new version gets the same ETag, as Nextcloud gives one written in the same second. */
        var newTags = true

        private fun tag() = "\"${if (newTags) ++version else version}\""

        var refuse: (String, String) -> Int? = { _, _ -> null }

        /** Runs before a request is answered: something else happening meanwhile. */
        var before: (String, String) -> Unit = { _, _ -> }
        private val web = MockWebServer()

        init {
            web.dispatcher = this
            web.start()
        }

        val folder: String get() = web.url("/dav/Notes/").toString()

        fun put(
            name: String,
            text: String,
        ) {
            files[name] = Stored(tag(), text.toByteArray())
        }

        fun text(name: String) = files.getValue(name).content.decodeToString()

        override fun close() = web.close()

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = URLDecoder.decode(request.url.encodedPath, "UTF-8").removePrefix("/dav/Notes/").trimEnd('/')
            val method = request.method
            before(method, path)
            refuse(method, path)?.let { return reply(it) }
            if (method in setOf("PUT", "DELETE", "MKCOL")) writes += "$method $path"
            val existing = files[path]
            val ifMatch = request.headers["If-Match"]
            return when (method) {
                "MKCOL" -> {
                    if (folders.add(path)) reply(201) else reply(405)
                }

                "PROPFIND" -> {
                    if ("" !in folders) return reply(404)
                    val all =
                        files.filterKeys { '/' !in it }.map { (name, f) ->
                            "<d:response><d:href>/dav/Notes/${name.replace(" ", "%20")}</d:href><d:propstat><d:prop><d:getetag>${f.etag}" +
                                "</d:getetag><d:resourcetype/></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
                        }
                    reply(207, "<d:multistatus xmlns:d=\"DAV:\">${all.joinToString("")}</d:multistatus>".toByteArray())
                }

                "GET" -> {
                    if (existing == null) reply(404) else reply(200, existing.content, existing.etag)
                }

                "PUT" -> {
                    val refused = if (request.headers["If-None-Match"] == "*") existing != null else ifMatch != existing?.etag
                    when {
                        path.substringBeforeLast('/', "") !in folders -> {
                            reply(409)
                        }

                        refused -> {
                            reply(412)
                        }

                        else -> {
                            files[path] = Stored(tag(), request.body?.toByteArray() ?: ByteArray(0))
                            reply(201, etag = files.getValue(path).etag)
                        }
                    }
                }

                "DELETE" -> {
                    when {
                        existing == null -> {
                            reply(404)
                        }

                        ifMatch != null && ifMatch != existing.etag -> {
                            reply(412)
                        }

                        else -> {
                            files.remove(path)
                            reply(204)
                        }
                    }
                }

                else -> {
                    reply(405)
                }
            }
        }

        private fun reply(
            code: Int,
            body: ByteArray = ByteArray(0),
            etag: String? = null,
        ) = MockResponse
            .Builder()
            .code(code)
            .body(Buffer().write(body))
            .apply { etag?.let { addHeader("ETag", it) } }
            .apply { if (!newTags) for (name in listOf("Date", "Last-Modified")) setHeader(name, "Thu, 24 Dec 2026 09:26:43 GMT") }
            .build()
    }

    private inner class Phone(
        name: String,
        private val client: DavClient = DavClient("tester", "sesame"),
        private val folder: () -> String = { server.folder },
    ) {
        val dir = temp.newFolder(name)
        val images = File(dir, "images").apply { mkdirs() }
        var time = 1_000_000L
        val notes = NoteRepository(File(dir, "notes")) { time++ }.apply { load() }
        var editing: String? = null

        fun sync() =
            NoteSyncer(
                notes,
                client,
                folder(),
                File(dir, "sync.json"),
                images,
                { editing },
                { "$it (phone)" },
                { time++ },
            ).sync()

        fun forgetServer() = File(dir, "sync.json").delete()

        fun add(
            title: String,
            body: String = "text",
        ): Note = notes.save(notes.create().copy(title = title, body = body))!!

        fun edit(
            title: String,
            change: (Note) -> Note,
        ) = notes.save(change(find(title)))!!

        fun find(title: String) =
            notes.notes.value.values
                .single { it.title == title && !it.isTrashed }

        fun titles() =
            notes.notes.value.values
                .filterNot { it.isTrashed }
                .map { it.title }
                .sorted()
    }

    private val server = Server()
    private lateinit var a: Phone
    private lateinit var b: Phone

    @Before
    fun setUp() {
        a = Phone("a")
        b = Phone("b")
    }

    @After
    fun tearDown() = server.close()

    private fun syncAll() {
        a.sync()
        b.sync()
        a.sync()
    }

    @Test
    fun `notes, edits and deletions reach the other phone, and then all is quiet`() {
        a.add("Plan a trip")
        b.add("Milk")
        syncAll()
        assertEquals(listOf("Milk", "Plan a trip"), a.titles())
        assertEquals(a.notes.notes.value, b.notes.notes.value)
        assertTrue("Plan a trip.md" in server.files)

        b.edit("Plan a trip") { it.copy(body = "by train", labels = setOf("Travel")) }
        a.notes.delete(a.find("Milk").id)
        a.sync()
        b.sync()
        a.sync()
        assertEquals("by train", a.find("Plan a trip").body)
        assertEquals(listOf("Plan a trip"), b.titles())
        // Deleted by another phone: in Trash here, not gone.
        assertTrue(
            b.notes.notes.value.values
                .any { it.title == "Milk" && it.isTrashed },
        )
        server.writes.clear()
        syncAll()
        assertEquals(emptyList<String>(), server.writes)
    }

    @Test
    fun `two phones and a real server`() =
        RealServer.each(RealServer::hasFiles) { real ->
            val client = real.client
            val folder = client.findFiles(real.address) + "Tessera-test-${System.nanoTime()}/"
            a = Phone("${real.name}-a", client) { folder }
            b = Phone("${real.name}-b", client) { folder }
            try {
                a.add("Plan a trip: Zoë & co")
                b.add("Milk")
                syncAll()
                assertEquals(listOf("Milk", "Plan a trip: Zoë & co"), a.titles())
                assertEquals(a.notes.notes.value, b.notes.notes.value)

                b.edit("Plan a trip: Zoë & co") { it.copy(body = "by train", labels = setOf("Travel")) }
                a.edit("Milk") { it.copy(body = "one") }
                b.edit("Milk") { it.copy(body = "two") }
                syncAll()
                assertEquals("by train", a.find("Plan a trip: Zoë & co").body)
                assertEquals(listOf("Milk", "Milk (phone)", "Plan a trip: Zoë & co"), a.titles())
                assertEquals(a.titles(), b.titles())
                assertEquals(3, client.files(folder)!!.size)

                a.notes.delete(a.find("Milk (phone)").id)
                syncAll()
                assertEquals(2, client.files(folder)!!.size)
                assertEquals(listOf("Milk", "Plan a trip: Zoë & co"), b.titles())
                val before = client.files(folder)!!.map { it.etag }
                syncAll()
                assertEquals("nothing changed", before, client.files(folder)!!.map { it.etag })
            } finally {
                client.deleteCollection(folder)
            }
        }

    @Test
    fun `changed on both phones, both versions are kept`() {
        a.add("List", "one")
        syncAll()
        a.edit("List") { it.copy(body = "one, two") }
        b.edit("List") { it.copy(body = "one, three") }
        a.sync()
        b.sync()
        a.sync()
        assertEquals(listOf("List", "List (phone)"), a.titles())
        assertEquals("one, two", a.find("List").body)
        assertEquals("one, three", a.find("List (phone)").body)
        assertEquals(a.titles(), b.titles())
    }

    @Test
    fun `versions written in the same second aren't taken for the same one`() {
        server.newTags = false
        a.add("List", "one")
        a.add("Plan", "one")
        syncAll()
        a.edit("List") { it.copy(body = "one, two") }
        a.edit("Plan") { it.copy(body = "two") }
        b.edit("List") { it.copy(body = "one, three") }
        a.sync()
        b.sync()
        assertEquals("two", b.find("Plan").body)
        assertEquals("one, two", b.find("List").body)
        assertEquals("one, three", b.find("List (phone)").body)
    }

    @Test
    fun `a note deleted right after it was sent stays deleted`() {
        a.sync()
        a.notes.delete(a.add("List").also { a.sync() }.id)
        a.sync()
        assertEquals(emptySet<String>(), server.files.keys)
        assertEquals(emptyList<String>(), a.titles())
    }

    @Test
    fun `a new version tag on the same text isn't a change`() {
        a.add("List", "one")
        a.sync()
        server.put("List.md", server.text("List.md"))
        a.edit("List") { it.copy(body = "two") }
        a.sync()
        assertEquals(listOf("List"), a.titles())
        assertTrue("two" in server.text("List.md"))
    }

    @Test
    fun `an edit made while syncing isn't lost`() {
        a.add("List", "one")
        syncAll()
        a.edit("List") { it.copy(body = "from a") }
        a.sync()
        server.before = { method, _ -> if (method == "GET") b.edit("List") { it.copy(body = "from b") } }
        b.sync()
        assertEquals("from b", b.find("List").body)
        server.before = { _, _ -> }
        b.sync()
        assertEquals("from a", b.find("List").body)
        assertEquals("from b", b.find("List (phone)").body)
    }

    @Test
    fun `the note being edited waits`() {
        a.add("List", "one")
        syncAll()
        a.edit("List") { it.copy(body = "two") }
        a.sync()
        b.editing = b.find("List").id
        b.sync()
        assertEquals("one", b.find("List").body)
        b.editing = null
        b.sync()
        assertEquals("two", b.find("List").body)
    }

    @Test
    fun `after a restore, notes that are the same are matched, and nothing is deleted`() {
        a.add("Same")
        a.add("Newer there", "old")
        a.add("Not in the backup")
        a.sync()
        val backup =
            a.notes.notes.value.values
                .filter { it.title != "Not in the backup" }
        a.edit("Newer there") { it.copy(body = "new") }
        a.sync()
        // A restore: other notes, and no sync state.
        a.notes.notes.value.keys
            .toList()
            .forEach(a.notes::delete)
        a.notes.saveAll(backup)
        a.forgetServer()
        a.sync()
        assertEquals(listOf("Newer there", "Newer there (phone)", "Not in the backup", "Same"), a.titles())
        assertEquals("new", a.find("Newer there").body)
        assertEquals("old", a.find("Newer there (phone)").body)
        assertEquals(4, server.files.size)
    }

    @Test
    fun `a missing folder isn't every note deleted`() {
        a.add("Keep me")
        a.sync()
        server.folders.clear()
        assertThrows(SyncException::class.java) { a.sync() }
        assertEquals(listOf("Keep me"), a.titles())
    }

    @Test
    fun `files from other apps become notes, and keep what isn't Tessera's`() {
        server.folders += ""
        server.put("Seeds.md", "---\naliases: [x]\n---\nSow in spring")
        a.sync()
        assertEquals("Sow in spring", a.find("Seeds").body)
        // Reading it doesn't change it.
        a.sync()
        assertEquals("---\naliases: [x]\n---\nSow in spring", server.text("Seeds.md"))
        a.edit("Seeds") { it.copy(body = "Sow in May") }
        a.sync()
        assertTrue("aliases: [x]" in server.text("Seeds.md"))
        assertTrue("Sow in May" in server.text("Seeds.md"))
    }

    @Test
    fun `images follow their note and go with it`() {
        val picture = byteArrayOf(1, 2, 3, -1)
        File(a.images, "abc-1.jpg").writeBytes(picture)
        a.notes.save(a.add("Photo").copy(images = listOf("abc-1.jpg")))
        syncAll()
        assertArrayEquals(picture, File(b.images, "abc-1.jpg").readBytes())
        a.notes.delete(a.find("Photo").id)
        a.sync()
        assertTrue(server.files.isEmpty())
    }

    @Test
    fun `one note the server refuses doesn't hold up the others`() {
        a.add("Bad")
        a.add("Good")
        server.refuse = { method, path -> 507.takeIf { method == "PUT" && path == "Bad.md" } }
        assertThrows(SyncException::class.java) { a.sync() }
        assertEquals(setOf("Good.md"), server.files.keys)
        server.refuse = { _, _ -> null }
        a.sync()
        assertEquals(setOf("Bad.md", "Good.md"), server.files.keys)
        assertFalse(
            a.notes.notes.value
                .isEmpty(),
        )
    }
}
