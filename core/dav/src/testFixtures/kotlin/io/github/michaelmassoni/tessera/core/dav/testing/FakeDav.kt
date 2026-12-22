package io.github.michaelmassoni.tessera.core.dav.testing

import io.github.michaelmassoni.tessera.core.dav.DavClient
import io.github.michaelmassoni.tessera.core.dav.DavKind
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

/**
 * A small CalDAV or CardDAV server holding one collection, for sync tests: ETags and their
 * conditions, sync tokens and multiget as real servers do them, plus refusals on request.
 */
class FakeDav(
    private val kind: DavKind,
) : Dispatcher(),
    AutoCloseable {
    class Resource(
        val etag: String,
        val text: String,
    )

    private val server = MockWebServer()
    val resources = linkedMapOf<String, Resource>()

    /** Every change in order; a sync token is a position in it. */
    private val log = mutableListOf<String>()
    private var version = 0

    /** The status to refuse a request with (method, resource name), or null to serve it. */
    var refuse: (String, String) -> Int? = { _, _ -> null }

    /** Resources multiget answers for without their data. */
    val withoutData = mutableSetOf<String>()

    /** Tokens from before this position are no longer known. */
    var oldestToken = 0

    /** At most this many resources in one sync-collection reply; the rest wait for the next token. */
    var pageSize = Int.MAX_VALUE

    /** "PUT a.ics" and so on, in order. */
    val requests = mutableListOf<String>()

    init {
        server.dispatcher = this
        server.start()
    }

    val collection: String get() = server.url("/dav/home/").toString()

    fun client() = DavClient("tester", "sesame")

    /** Another client's upload. */
    fun store(
        name: String,
        text: String,
    ): String {
        val etag = "\"e${++version}\""
        resources[name] = Resource(etag, text)
        log += name
        return etag
    }

    /** Another client's deletion. */
    fun remove(name: String) {
        resources.remove(name)
        log += name
    }

    val token: String get() = "token-${log.size}"

    fun requests(method: String) = requests.filter { it.startsWith("$method ") }

    override fun close() = server.close()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val method = request.method
        val name = request.url.encodedPath.substringAfterLast('/')
        val body = request.body?.utf8().orEmpty()
        synchronized(this) {
            requests += "$method $name"
            refuse(method, name)?.let { return reply(it) }
            val existing = resources[name]
            val ifMatch = request.headers["If-Match"]
            return when (method) {
                "PUT" -> {
                    val refused = if (request.headers["If-None-Match"] == "*") existing != null else ifMatch != existing?.etag
                    if (refused) reply(412) else reply(if (existing == null) 201 else 204, etag = store(name, body))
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
                            remove(name)
                            reply(204)
                        }
                    }
                }

                "REPORT" -> {
                    report(body)
                }

                else -> {
                    reply(405)
                }
            }
        }
    }

    private fun report(body: String): MockResponse =
        when {
            "sync-collection" in body -> {
                val from =
                    Regex("token-(\\d+)")
                        .find(body)
                        ?.groupValues
                        ?.get(1)
                        ?.toInt()
                if (from != null && from < oldestToken) reply(403) else reply(207, changes(from ?: 0, first = from == null))
            }

            "multiget" in body -> {
                val names = Regex("<d:href>([^<]*)</d:href>").findAll(body).map { it.groupValues[1].substringAfterLast('/') }
                reply(207, multistatus(names.joinToString("") { data(it) }))
            }

            else -> {
                reply(207, multistatus(resources.keys.joinToString("") { listed(it) }))
            }
        }

    private fun changes(
        from: Int,
        first: Boolean,
    ): String {
        val names = mutableSetOf<String>()
        var at = from
        while (at < log.size && names.size < pageSize) names += log[at++]
        val more = if (at < log.size) "<d:response><d:href>/dav/home/</d:href><d:status>HTTP/1.1 507 More</d:status></d:response>" else ""
        // A first listing names only what exists.
        val shown = if (first) names.filter { it in resources } else names
        return multistatus(shown.joinToString("") { listed(it) } + more + "<d:sync-token>token-$at</d:sync-token>")
    }

    private fun listed(name: String): String {
        val r = resources[name] ?: return missing(name)
        return response(name, "<d:getetag>${r.etag}</d:getetag>")
    }

    private fun data(name: String): String {
        val r = resources[name] ?: return missing(name)
        if (name in withoutData) return response(name, "<d:getetag>${r.etag}</d:getetag>")
        val element = if (kind == DavKind.CalDav) "c:calendar-data" else "card:address-data"
        val text =
            r.text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace("\r", "&#13;")
        return response(name, "<d:getetag>${r.etag}</d:getetag><$element>$text</$element>")
    }

    private fun response(
        name: String,
        props: String,
    ) = "<d:response><d:href>/dav/home/$name</d:href><d:propstat><d:prop>$props</d:prop>" +
        "<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"

    private fun missing(name: String) =
        "<d:response><d:href>/dav/home/$name</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response>"

    private fun multistatus(content: String) =
        """<d:multistatus xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:card="urn:ietf:params:xml:ns:carddav">""" +
            "$content</d:multistatus>"

    private fun reply(
        code: Int,
        body: String = "",
        etag: String? = null,
    ) = MockResponse
        .Builder()
        .code(code)
        .body(body)
        .apply { etag?.let { addHeader("ETag", it) } }
        .build()
}
