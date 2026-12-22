package io.github.michaelmassoni.tessera.podcasts.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

class ResumableDownloadTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var target: File
    private lateinit var partial: PartialFile

    private val old = ByteArray(200_000) { (it % 251).toByte() }
    private val new = ByteArray(200_000) { (it % 241).toByte() }
    private val client = OkHttpClient.Builder().readTimeout(500, TimeUnit.MILLISECONDS).build()

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
        target = File(folder.root, "show-1.mp3")
        partial = PartialFile(target)
    }

    @After
    fun stop() = server.close()

    private val url get() = server.url("/a.mp3").toString()

    private fun reply(
        code: Int,
        bytes: ByteArray = ByteArray(0),
        vararg headers: Pair<String, String>,
    ) = MockResponse
        .Builder()
        .code(code)
        .body(Buffer().write(bytes))
        .apply { headers.forEach { (name, value) -> setHeader(name, value) } }
        .build()

    /** The rest of [bytes] from [from], as a server that can carry on sends it. */
    private fun rest(
        bytes: ByteArray,
        from: Int,
        etag: String = TAG,
        range: String = "bytes $from-${bytes.size - 1}/${bytes.size}",
    ) = reply(206, bytes.copyOfRange(from, bytes.size), "ETag" to etag, "Content-Range" to range)

    /** Promises all of [old], and stops after [sent] bytes. */
    private fun cutOff(
        sent: Int,
        vararg headers: Pair<String, String>,
    ) = reply(200, old.copyOf(sent), "Content-Length" to "${old.size}", *headers)

    private fun have(
        length: Int,
        info: PartialInfo? = PartialInfo(url, TAG, old.size.toLong()),
    ) {
        partial.begin(info)
        partial.data.writeBytes(old.copyOf(length))
    }

    private fun fetch(progress: MutableList<Int> = mutableListOf()) =
        runBlocking { ResumableDownload(client).fetch(url, partial) { progress += it } }

    @Test
    fun `a whole file`() {
        server.enqueue(reply(200, old, "ETag" to TAG))
        val progress = mutableListOf<Int>()
        fetch(progress)
        partial.finish()
        assertArrayEquals(old, target.readBytes())
        assertEquals(listOf("show-1.mp3"), folder.root.list()!!.toList())
        assertEquals(100, progress.last())
        assertEquals("identity", server.takeRequest().headers["Accept-Encoding"])
    }

    @Test
    fun `an interrupted download carries on where it stopped`() {
        server.enqueue(cutOff(80_000, "ETag" to TAG))
        assertThrows(IOException::class.java) { fetch() }
        val here = partial.length.toInt()
        assertTrue(here in 1..80_000)
        server.enqueue(rest(old, here))
        val progress = mutableListOf<Int>()
        fetch(progress)
        assertArrayEquals(old, partial.data.readBytes())
        assertTrue(progress.first() >= here * 100 / old.size)
        server.takeRequest()
        val second = server.takeRequest()
        assertEquals("bytes=$here-", second.headers["Range"])
        assertEquals(TAG, second.headers["If-Range"])
    }

    @Test
    fun `a file that changed is sent whole and replaces the old part`() {
        have(80_000)
        server.enqueue(reply(200, new, "ETag" to "\"b\""))
        fetch()
        assertArrayEquals(new, partial.data.readBytes())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a rest that doesn't fit is never joined`() {
        val wrong =
            listOf(
                rest(new, 80_000, etag = "\"b\""),
                rest(new, 80_000, range = "bytes 80000-199999/200001"),
                rest(new, 80_000, range = "bytes 79999-199999/200000"),
                rest(new, 80_000, range = "bytes 80000-150000/200000"),
                rest(new, 80_000, range = "bytes 80000-199999/*"),
                reply(206, new.copyOfRange(80_000, new.size), "ETag" to TAG),
                reply(206, new.copyOfRange(80_000, new.size), "Content-Range" to "bytes 80000-199999/200000"),
                reply(416),
            )
        for (reply in wrong) {
            have(80_000)
            server.enqueue(reply)
            server.enqueue(reply(200, new, "ETag" to "\"b\""))
            fetch()
            assertArrayEquals(new, partial.data.readBytes())
            server.takeRequest()
            assertNull(server.takeRequest().headers["Range"])
        }
    }

    @Test
    fun `a server error leaves what arrived for the next try`() {
        have(80_000)
        server.enqueue(reply(503))
        assertThrows(IOException::class.java) { fetch() }
        assertEquals(80_000, partial.length)
        assertNotNull(partial.resumable(url))
    }

    @Test
    fun `another address starts again`() {
        have(80_000, PartialInfo("https://example.com/other.mp3", TAG, old.size.toLong()))
        server.enqueue(reply(200, old))
        fetch()
        assertArrayEquals(old, partial.data.readBytes())
        assertNull(server.takeRequest().headers["Range"])
    }

    @Test
    fun `a complete part needs no server`() {
        have(old.size)
        fetch()
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `without a mark that can be trusted, an interrupted download isn't kept`() {
        val now = "Tue, 22 Dec 2026 06:00:00 GMT"
        val marks =
            listOf(
                emptyArray(),
                arrayOf("ETag" to "W/\"a\""),
                arrayOf("Last-Modified" to "Tue, 22 Dec 2026 05:59:30 GMT", "Date" to now),
                arrayOf("Last-Modified" to "Tue, 22 Dec 2026 05:00:00 GMT"),
            )
        for (mark in marks) {
            server.enqueue(cutOff(80_000, *mark))
            assertThrows(IOException::class.java) { fetch() }
            assertFalse(partial.data.exists())
        }
        val modified = "Tue, 22 Dec 2026 05:00:00 GMT"
        server.enqueue(cutOff(80_000, "Last-Modified" to modified, "Date" to now))
        assertThrows(IOException::class.java) { fetch() }
        assertEquals(modified, partial.resumable(url)?.validator)
    }

    @Test
    fun `gzip is unpacked, and can't be carried on`() {
        val zipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(old) } }.toByteArray()
        server.enqueue(reply(200, zipped, "ETag" to TAG, "Content-Encoding" to "gzip"))
        fetch()
        assertArrayEquals(old, partial.data.readBytes())
        assertNull(partial.info())
    }

    @Test
    fun `full storage gives its space back`() {
        have(80_000)
        server.enqueue(rest(old, 80_000))
        val full =
            object : OutputStream() {
                override fun write(b: Int) = throw IOException("No space left on device")
            }
        assertThrows(IOException::class.java) {
            runBlocking { ResumableDownload(client) { full }.fetch(url, partial) }
        }
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test
    fun `cancelling ends a stalled download at once, and keeps what arrived`() =
        runBlocking {
            server.enqueue(cutOff(80_000, "ETag" to TAG))
            val patient = client.newBuilder().readTimeout(1, TimeUnit.MINUTES).build()
            val job = launch(Dispatchers.IO) { ResumableDownload(patient).fetch(url, partial) }
            while (partial.length < 80_000) delay(10)
            val before = System.nanoTime()
            job.cancelAndJoin()
            assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - before) < 10)
            assertNotNull(partial.resumable(url))
        }

    @Test
    fun `partial files with no download queued are left over`() {
        val names = listOf("a-1.mp3", "a-1.mp3.part", "a-1.mp3.part.json", "a-2.m4a.part", "b-1.mp3")
        assertEquals(listOf("a-1.mp3.part", "a-1.mp3.part.json"), PartialFile.leftovers(names, setOf("a:2")))
    }

    private companion object {
        const val TAG = "\"a\""
    }
}
