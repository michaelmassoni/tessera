package io.github.michaelmassoni.tessera.core.dav

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Why talking to the server failed. */
enum class SyncProblem { Unreachable, WrongLogin, NotCalDav, Other }

class SyncException(
    val problem: SyncProblem,
    message: String? = null,
    /** The HTTP status behind [SyncProblem.Other], where there was one. */
    val httpCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message ?: problem.name, cause)

/** A reply: status, body, the ETag header (for PUT) and the DAV header (what the server can do). */
data class DavReply(
    val code: Int,
    val body: String,
    val etag: String?,
    val features: String = "",
)

/** A downloaded file. */
class DavFile(
    val content: ByteArray,
    val etag: String?,
    /**
     * Written in the last seconds, as far as the server says. Its ETag may then not tell the next
     * version apart: Nextcloud makes them from the time in whole seconds.
     */
    val justWritten: Boolean = false,
)

/**
 * Talks WebDAV (CalDAV, CardDAV) to one server as one user. It signs in with Basic, as OpenCloud,
 * Nextcloud and Radicale expect, or with Digest where the server asks for that (Baïkal). Blocking: call off the main thread.
 */
open class DavClient(
    private val username: String,
    private val password: String,
    private val http: OkHttpClient = shared,
) {
    private val xml = "application/xml; charset=utf-8".toMediaType()
    private val ics = "text/calendar; charset=utf-8".toMediaType()
    private val vcard = "text/vcard; charset=utf-8".toMediaType()

    /** Set once the server has asked for Digest. */
    @Volatile private var digest: DigestLogin? = null

    fun send(
        method: String,
        url: String,
        body: String? = null,
        depth: String? = null,
        headers: Map<String, String> = emptyMap(),
        calendar: Boolean = false,
        card: Boolean = false,
    ): DavReply {
        val type =
            when {
                calendar -> ics
                card -> vcard
                else -> xml
            }
        val request =
            Request
                .Builder()
                .url(url)
                .method(method, body?.toRequestBody(type))
                .apply {
                    depth?.let { header("Depth", it) }
                    headers.forEach { (k, v) -> header(k, v) }
                }.build()
        return execute(request) { DavReply(it.code, it.body.string(), it.header("ETag"), it.headers("DAV").joinToString()) }
    }

    private fun <T> execute(
        request: Request,
        read: (Response) -> T,
    ): T {
        try {
            val (refused, login) =
                http.newCall(signed(request)).execute().use { r ->
                    val login = if (r.code == 401) digestFor(request, r) else null
                    if (login == null) return answer(request, r, read)
                    r.request.url to login
                }
            digest = login
            // Where a redirect led, if one did: the answer to a Digest challenge names the address.
            val again = request.newBuilder().url(refused).build()
            http.newCall(signed(again)).execute().use { return answer(again, it, read) }
        } catch (e: IOException) {
            throw SyncException(SyncProblem.Unreachable, e.message)
        } catch (e: IllegalArgumentException) {
            throw SyncException(SyncProblem.Other, e.message)
        }
    }

    private fun <T> answer(
        request: Request,
        r: Response,
        read: (Response) -> T,
    ): T {
        if (r.code == 401 || (r.code == 403 && request.method == "PROPFIND")) {
            throw SyncException(SyncProblem.WrongLogin, httpCode = r.code)
        }
        return read(r)
    }

    private fun signed(request: Request): Request {
        val url = request.url
        val uri = url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty()
        val login = digest?.header(request.method, uri) ?: Credentials.basic(username, password, Charsets.UTF_8)
        return request.newBuilder().header("Authorization", login).build()
    }

    /** What to answer a 401 with: a new Digest login, or null if the password was simply refused. */
    private fun digestFor(
        request: Request,
        refusal: Response,
    ): DigestLogin? {
        val from = refusal.request.url
        // Never to another server a redirect led to.
        if (from.scheme != request.url.scheme || from.host != request.url.host || from.port != request.url.port) return null
        val challenges = refusal.challenges().map { c -> c.scheme to c.authParams.mapNotNull { (k, v) -> k?.let { it to v } }.toMap() }
        // Basic was tried already.
        if (digest == null && challenges.any { (scheme, _) -> scheme.equals("Basic", ignoreCase = true) }) return null
        return DigestLogin.of(challenges, username, password, UUID.randomUUID().toString().replace("-", ""))
    }

    private fun multistatus(reply: DavReply): Multistatus {
        if (reply.code != 207) {
            val problem = if (reply.code == 404 || reply.code == 405) SyncProblem.NotCalDav else SyncProblem.Other
            throw SyncException(problem, "HTTP ${reply.code}")
        }
        return try {
            Dav.parse(reply.body)
        } catch (e: Exception) {
            throw SyncException(SyncProblem.NotCalDav, e.message)
        }
    }

    /**
     * The home for [kind] at [address]: its current-user-principal (asked of the address, then of
     * the well-known address and where servers usually answer), then that principal's calendar or
     * address book home set.
     */
    fun findHome(
        address: String,
        kind: DavKind = DavKind.CalDav,
    ): String {
        val base = if (address.endsWith("/")) address else "$address/"
        val problems = mutableListOf<SyncException>()
        val usual = USUAL_PLACES.map { base + it }
        val wellKnown = Dav.resolve(base, kind.wellKnown)
        // In a folder of a website (example.com/nextcloud), the site's own well-known address may be about something else.
        val places = if (URI(base).path == "/") listOf(wellKnown) + usual else usual + wellKnown
        val principal =
            (listOf(base) + places).firstNotNullOfOrNull { url ->
                runCatching { multistatus(send("PROPFIND", url, Dav.principalBody, "0")) }
                    .getOrElse {
                        // A 403 may be a website that doesn't do PROPFIND there; a 401 is about the password.
                        if (it !is SyncException || it.httpCode == 401) throw it
                        problems += it
                        null
                    }?.responses
                    ?.firstNotNullOfOrNull { r -> r.principal?.let { Dav.resolve(url, it) } }
            }
                // A server that can't be reached says so, rather than "not CalDAV".
                ?: throw mostTelling(problems)
        val home =
            multistatus(send("PROPFIND", principal, Dav.homeSetBody(kind), "0"))
                .responses
                .firstNotNullOfOrNull { if (kind == DavKind.CalDav) it.calendarHome else it.addressBookHome }
                ?: throw SyncException(SyncProblem.NotCalDav)
        return Dav.resolve(principal, home)
    }

    /** The email addresses invitations reach this user at. */
    fun emailAddresses(home: String): List<String> {
        val principal =
            multistatus(send("PROPFIND", home, Dav.principalBody, "0")).responses.firstNotNullOfOrNull { it.principal }
                ?: return emptyList()
        return multistatus(send("PROPFIND", Dav.resolve(home, principal), Dav.addressesBody, "0"))
            .responses
            .flatMap { it.addresses }
            .filter { it.startsWith("mailto:", ignoreCase = true) }
            .map { it.substring("mailto:".length) }
            .distinct()
    }

    /** Whether the server passes answers to invitations on to the organiser (RFC 6638). */
    fun sendsAnswers(home: String): Boolean = "calendar-auto-schedule" in send("OPTIONS", home).features

    /** Every collection in [home], with absolute hrefs. */
    fun collections(home: String): List<DavResponse> =
        multistatus(send("PROPFIND", home, Dav.collectionsBody, "1"))
            .responses
            .filter { it.href.isNotEmpty() }
            .map { it.copy(href = Dav.resolve(home, it.href)) }
            .filter { it.href.trimEnd('/') != home.trimEnd('/') }

    /** The calendars in [home] that hold [component] (VTODO, VEVENT). */
    fun calendars(
        home: String,
        component: String,
    ): List<DavResponse> = collections(home).filter { it.isCalendar && (it.components.isEmpty() || component in it.components) }

    fun addressBooks(home: String): List<DavResponse> = collections(home).filter { it.isAddressBook }

    /**
     * What changed in [collection] since [token] (all of it for null). Null when the server doesn't
     * do sync-collection or no longer knows the token: compare etags instead.
     */
    fun changes(
        collection: String,
        token: String?,
    ): Multistatus? {
        val found = linkedMapOf<String, DavResponse>()
        var from = token
        while (true) {
            val reply = send("REPORT", collection, Dav.syncCollectionBody(from), "1")
            if (reply.code != 207) return null
            val part = multistatus(reply)
            val (own, resources) =
                part.responses
                    .map { it.copy(href = Dav.resolve(collection, it.href)) }
                    .partition { it.href.trimEnd('/') == collection.trimEnd('/') }
            for (r in resources) {
                found.remove(r.href)
                found[r.href] = r
            }
            // 507 for the collection itself: there's more, from this part's token on (RFC 6578, 3.6).
            if (own.none { it.status == 507 }) return Multistatus(found.values.toList(), part.syncToken)
            if (part.syncToken == null || part.syncToken == from) return null
            from = part.syncToken
        }
    }

    /** Every resource in [collection] with its etag. */
    fun etags(
        collection: String,
        kind: DavKind = DavKind.CalDav,
        component: String = "VTODO",
    ): List<DavResponse> =
        multistatus(send("REPORT", collection, Dav.etagsBody(kind, component), "1"))
            .responses
            .map { it.copy(href = Dav.resolve(collection, it.href)) }
            .filter { it.href.trimEnd('/') != collection.trimEnd('/') }

    /** The data of [hrefs], fetched in batches. */
    fun fetch(
        collection: String,
        hrefs: List<String>,
        kind: DavKind = DavKind.CalDav,
    ): List<DavResponse> =
        hrefs.chunked(BATCH).flatMap { batch ->
            multistatus(send("REPORT", collection, Dav.multigetBody(batch.map { URI(it).rawPath }, kind), "1"))
                .responses
                .map { it.copy(href = Dav.resolve(collection, it.href)) }
        }

    /** Uploads; [etag] null means "only if it doesn't exist yet". Returns the reply (412: changed on the server). */
    fun put(
        href: String,
        body: String,
        etag: String?,
        kind: DavKind = DavKind.CalDav,
    ): DavReply =
        send(
            "PUT",
            href,
            body,
            headers = if (etag == null) mapOf("If-None-Match" to "*") else mapOf("If-Match" to etag),
            calendar = kind == DavKind.CalDav,
            card = kind == DavKind.CardDav,
        )

    fun delete(
        href: String,
        etag: String?,
    ): DavReply = send("DELETE", href, headers = etag?.let { mapOf("If-Match" to it) }.orEmpty())

    // ---- Plain files (Notes) ----

    /** What's directly in [folder], with absolute hrefs; null if there's no such folder. */
    fun files(folder: String): List<DavResponse>? {
        val reply = send("PROPFIND", folder, Dav.filesBody, "1")
        if (reply.code == 404) return null
        return multistatus(reply)
            .responses
            .map { it.copy(href = Dav.resolve(folder, it.href)) }
            .filter { it.href.trimEnd('/') != folder.trimEnd('/') }
    }

    /** Makes a folder. */
    fun makeFolder(folder: String): DavReply = send("MKCOL", folder)

    /** A file's content and ETag; null if it's gone. */
    fun download(href: String): DavFile? =
        execute(requestTo(href).get().build()) { r ->
            when {
                r.isSuccessful -> DavFile(r.body.bytes(), r.header("ETag"), justWritten(r))
                r.code == 404 || r.code == 410 -> null
                else -> throw SyncException(SyncProblem.Other, "GET ${r.code}", r.code)
            }
        }

    private fun justWritten(r: Response): Boolean {
        val written = r.headers.getDate("Last-Modified") ?: return false
        val now = r.headers.getDate("Date") ?: return false
        return now.time - written.time < 2_000
    }

    /** Uploads a file; [etag] null means "only if it doesn't exist yet" (412 otherwise). */
    fun upload(
        href: String,
        content: ByteArray,
        type: String,
        etag: String?,
    ): DavReply {
        val request =
            requestTo(href)
                .put(content.toRequestBody(type.toMediaType()))
                .apply { if (etag == null) header("If-None-Match", "*") else header("If-Match", etag) }
                .build()
        return execute(request) { DavReply(it.code, it.body.string(), it.header("ETag")) }
    }

    private fun requestTo(url: String) =
        try {
            Request.Builder().url(url)
        } catch (e: IllegalArgumentException) {
            throw SyncException(SyncProblem.Other, e.message)
        }

    /** The folder with the person's files at [address]: itself, or where OpenCloud and Nextcloud keep them. */
    fun findFiles(address: String): String {
        val base = if (address.endsWith("/")) address else "$address/"
        val user = URLEncoder.encode(username, "UTF-8").replace("+", "%20")
        // The address Nextcloud shows for calendars is a folder too, but not one that files can go in.
        val root = base.removeSuffix("remote.php/dav/")
        val places = listOf("${root}remote.php/dav/files/$user/", "${root}remote.php/webdav/", root)
        val problems = mutableListOf<SyncException>()
        for (place in places) {
            try {
                if (multistatus(send("PROPFIND", place, Dav.filesBody, "0")).responses.any { it.isCollection }) return place
            } catch (e: SyncException) {
                if (e.httpCode == 401) throw e
                problems += e
            }
        }
        throw mostTelling(problems)
    }

    private fun mostTelling(problems: List<SyncException>) =
        problems.firstOrNull { it.problem == SyncProblem.Unreachable }
            ?: problems.firstOrNull { it.problem == SyncProblem.WrongLogin }
            ?: SyncException(SyncProblem.NotCalDav)

    /** Makes a calendar holding [component] under [home]; returns its href. */
    fun makeCalendar(
        home: String,
        id: String,
        name: String,
        component: String,
        color: Int? = null,
    ): String {
        val href = Dav.resolve(if (home.endsWith("/")) home else "$home/", "$id/")
        val reply = send("MKCALENDAR", href, Dav.mkcalendarBody(name, component, color))
        if (reply.code !in 200..299) throw SyncException(SyncProblem.Other, "MKCALENDAR ${reply.code}")
        return href
    }

    fun rename(
        collection: String,
        name: String,
    ) {
        send("PROPPATCH", collection, Dav.renameBody(name))
    }

    /** Sets a calendar's colour on the server; false if it refused. */
    fun setColor(
        collection: String,
        color: Int,
    ): Boolean = send("PROPPATCH", collection, Dav.colorBody(color)).code in 200..299

    fun deleteCollection(collection: String) {
        send("DELETE", collection)
    }

    companion object {
        private const val BATCH = 50

        /** Where Nextcloud and Baïkal answer, for when the well-known address isn't set up. */
        private val USUAL_PLACES = listOf("remote.php/dav/", "dav.php/")

        val shared: OkHttpClient by lazy {
            OkHttpClient
                .Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }
    }
}
