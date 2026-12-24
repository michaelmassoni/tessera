package io.github.michaelmassoni.tessera.core.dav

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Digest against the RFCs' own examples. */
class DigestLoginTest {
    private fun login(
        vararg parameters: Pair<String, String>,
        username: String = "Mufasa",
        password: String = "Circle of Life",
        cnonce: String = "f2/wE4q74E6zIJEtWaHKaf5wv/H5QzzpXusqGemxURZJ",
    ) = DigestLogin.of(listOf("Digest" to mapOf(*parameters)), username, password, cnonce)

    private fun response(header: String) = Regex("response=\"([^\"]*)\"").find(header)!!.groupValues[1]

    private val rfc7616 =
        arrayOf(
            "realm" to "http-auth@example.org",
            "qop" to "auth, auth-int",
            "nonce" to "7ypf/xlj9XXwfDPEoM4URrv/xwf94BcCAzFZH4GiTo0v",
            "opaque" to "FQhe/qaU925kfnzjCev0ciny7QMkPqMAFRtzCUYo5tdS",
        )

    @Test
    fun `answers as RFC 7616 does`() {
        val md5 = login(*rfc7616, "algorithm" to "MD5")!!.header("GET", "/dir/index.html")
        assertEquals("8ca523f5e9506fed4657c9700eebdbec", response(md5))
        assertTrue(md5, "nc=00000001" in md5 && "opaque=\"FQhe/qaU925kfnzjCev0ciny7QMkPqMAFRtzCUYo5tdS\"" in md5)
        val sha = login(*rfc7616, "algorithm" to "SHA-256")!!.header("GET", "/dir/index.html")
        assertEquals("753927fa0e85d155564e2e272a28d1802ca10daf4496794697cf8db5856cb6c1", response(sha))
    }

    @Test
    fun `without qop, as RFC 2069 does`() {
        val header =
            login("realm" to "testrealm@host.com", "nonce" to "dcd98b7102dd2f0e8b11d0f600bfb0c093", password = "CircleOfLife")!!
                .header("GET", "/dir/index.html")
        assertEquals("1949323746fe6a43ef61f9606e7febea", response(header))
        assertFalse(header, "nc=" in header)
    }

    @Test
    fun `counts each use, and prefers the stronger hash`() {
        val login =
            DigestLogin.of(
                listOf("Digest" to mapOf(*rfc7616), "digest" to mapOf(*rfc7616, "Algorithm" to "SHA-256")),
                "a \"b\"",
                "p",
                "c",
            )!!
        val first = login.header("GET", "/")
        assertTrue(first, "algorithm=SHA-256" in first && "username=\"a \\\"b\\\"\"" in first)
        assertTrue("nc=00000002" in login.header("GET", "/"))
    }

    @Test
    fun `what it can't do`() {
        assertNull(login(*rfc7616, "algorithm" to "SHA-512-256"))
        assertNull(login("realm" to "r", "nonce" to "n", "qop" to "auth-int"))
        assertNull(login("realm" to "r"))
        assertNull(DigestLogin.of(listOf("Basic" to mapOf("realm" to "r")), "u", "p", "c"))
    }
}

/** Finding the service, and signing in, on servers set up in different ways. */
class SignInTest {
    private val server = MockWebServer()
    private val requests = mutableListOf<RecordedRequest>()

    /** Answers a request by its path; null is a 404. */
    private var serve: (RecordedRequest) -> MockResponse? = { null }

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    synchronized(requests) { requests += request }
                    return serve(request) ?: reply(404)
                }
            }
        server.start()
    }

    @After
    fun tearDown() = server.close()

    private fun reply(
        code: Int,
        body: String = "",
        vararg headers: Pair<String, String>,
    ) = MockResponse
        .Builder()
        .code(code)
        .body(body)
        .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
        .build()

    /** A DAV service at [root], as Nextcloud and Baïkal answer. */
    private fun dav(
        request: RecordedRequest,
        root: String,
    ): MockResponse? {
        val prop =
            when (request.url.encodedPath) {
                root -> "<d:current-user-principal><d:href>${root}me/</d:href></d:current-user-principal>"
                "${root}me/" -> "<c:calendar-home-set><d:href>${root}calendars/me/</d:href></c:calendar-home-set>"
                "${root}files/me/" -> "<d:resourcetype><d:collection/></d:resourcetype>"
                else -> return null
            }
        return reply(
            207,
            """<d:multistatus xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav"><d:response><d:href>/</d:href><d:propstat>""" +
                "<d:prop>$prop</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>",
        )
    }

    private fun url(path: String) = server.url(path).toString()

    private fun paths() = requests.map { it.url.encodedPath }

    private val client = DavClient("me", "secret")

    @Test
    fun `a server without the well-known address`() {
        // A website at the root, as Nextcloud's login page: no PROPFIND there.
        serve = { dav(it, "/remote.php/dav/") ?: reply(405) }
        assertEquals(url("/remote.php/dav/calendars/me/"), client.findHome(url("/")))
        serve = { dav(it, "/dav.php/") ?: reply(403) }
        assertEquals(url("/dav.php/calendars/me/"), client.findHome(url("/")))
    }

    @Test
    fun `in a folder of a website, the folder is asked before the site`() {
        serve = { dav(it, "/cloud/remote.php/dav/") ?: if (it.url.encodedPath.startsWith("/.well-known")) reply(401) else null }
        assertEquals(url("/cloud/remote.php/dav/calendars/me/"), client.findHome(url("/cloud")))
        assertFalse(paths().any { it.startsWith("/.well-known") })
    }

    @Test
    fun `a wrong password isn't tried everywhere`() {
        serve = { reply(401) }
        assertEquals(SyncProblem.WrongLogin, assertThrows(SyncException::class.java) { client.findHome(url("/")) }.problem)
        assertEquals(1, requests.size)
    }

    @Test
    fun `no service, or none allowed`() {
        assertEquals(SyncProblem.NotCalDav, assertThrows(SyncException::class.java) { client.findHome(url("/")) }.problem)
        serve = { reply(403) }
        assertEquals(SyncProblem.WrongLogin, assertThrows(SyncException::class.java) { client.findHome(url("/")) }.problem)
    }

    @Test
    fun `files, given the address for calendars`() {
        serve = { dav(it, "/remote.php/dav/") }
        assertEquals(url("/remote.php/dav/files/me/"), client.findFiles(url("/remote.php/dav")))
        assertEquals(url("/remote.php/dav/files/me/"), client.findFiles(url("/")))
        // The address Nextcloud shows for files.
        assertEquals(url("/remote.php/dav/files/me/"), client.findFiles(url("/remote.php/dav/files/me")))
    }

    private fun challenge(nonce: String) = "WWW-Authenticate" to "Digest realm=\"BaikalDAV\",qop=\"auth\",nonce=\"$nonce\",opaque=\"o\""

    @Test
    fun `Digest through a redirect, and again with a new nonce`() {
        var nonce = "one"
        serve = { request ->
            val authorization = request.headers["Authorization"].orEmpty()
            when {
                request.url.encodedPath.startsWith("/.well-known") -> reply(308, "", "Location" to "/dav.php/")
                !request.url.encodedPath.startsWith("/dav.php/") -> null
                "nonce=\"$nonce\"" !in authorization -> reply(401, "", challenge(nonce))
                "uri=\"${request.url.encodedPath}\"" !in authorization -> reply(400)
                request.method == "PUT" -> reply(201, "", "ETag" to "\"${request.body?.utf8()}\"")
                else -> dav(request, "/dav.php/")
            }
        }
        assertEquals(url("/dav.php/calendars/me/"), client.findHome(url("/")))
        requests.clear()
        // Known by now: no refusal first.
        assertEquals("\"text\"", client.put(url("/dav.php/a.ics"), "text", null).etag)
        assertEquals(1, requests.size)
        nonce = "two"
        assertEquals("\"text\"", client.put(url("/dav.php/a.ics"), "text", null).etag)
        assertEquals(3, requests.size)
    }

    @Test
    fun `a password Digest refuses is wrong, after one try`() {
        serve = { reply(401, "", challenge("n")) }
        assertEquals(SyncProblem.WrongLogin, assertThrows(SyncException::class.java) { client.send("PROPFIND", url("/")) }.problem)
        assertEquals(2, requests.size)
    }

    @Test
    fun `Digest isn't tried where Basic was refused, or on another server`() {
        serve = { reply(401, "", "WWW-Authenticate" to "Basic realm=\"r\"", challenge("n")) }
        assertThrows(SyncException::class.java) { client.send("PROPFIND", url("/")) }
        assertEquals(1, requests.size)
        requests.clear()
        MockWebServer().use { other ->
            other.start()
            other.enqueue(reply(401, "", challenge("n")))
            serve = { reply(308, "", "Location" to other.url("/").toString()) }
            assertThrows(SyncException::class.java) { client.send("PROPFIND", url("/")) }
            assertEquals(1, other.requestCount)
            assertNull(other.takeRequest().headers["Authorization"])
        }
    }
}
