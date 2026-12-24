package io.github.michaelmassoni.tessera.core.dav.testing

import io.github.michaelmassoni.tessera.core.dav.DavClient
import io.github.michaelmassoni.tessera.core.dav.DavKind
import org.junit.Assume.assumeTrue
import java.util.UUID

/**
 * A real server, for tests with "real server" in their name. `scripts/dav-servers.sh` starts
 * them, sets DAV_TEST_SERVERS ("radicale=http://127.0.0.1:5232 nextcloud=…") and runs those tests;
 * without it they're skipped.
 */
class RealServer(
    val name: String,
    /** As a person would type it. */
    val address: String,
) {
    val client get() = DavClient(USERNAME, PASSWORD)

    /** A new calendar for [component], deleted after [block]. */
    fun withCalendar(
        component: String,
        block: (String) -> Unit,
    ) {
        val collection = client.makeCalendar(client.findHome(address), id(), "Tessera test", component)
        try {
            block(collection)
        } finally {
            client.deleteCollection(collection)
        }
    }

    /** A new address book, deleted after [block]. */
    fun withAddressBook(block: (String) -> Unit) {
        val collection = client.findHome(address, DavKind.CardDav) + id() + "/"
        val body =
            """<d:mkcol xmlns:d="DAV:" xmlns:card="urn:ietf:params:xml:ns:carddav"><d:set><d:prop>""" +
                "<d:resourcetype><d:collection/><card:addressbook/></d:resourcetype>" +
                "<d:displayname>Tessera test</d:displayname></d:prop></d:set></d:mkcol>"
        val reply = client.send("MKCOL", collection, body)
        check(reply.code == 201) { "MKCOL ${reply.code}: ${reply.body}" }
        try {
            block(collection)
        } finally {
            client.deleteCollection(collection)
        }
    }

    private fun id() = "tessera-${UUID.randomUUID()}"

    companion object {
        const val USERNAME = "tester"
        const val PASSWORD = "sesame-test"

        private val all =
            System
                .getenv("DAV_TEST_SERVERS")
                .orEmpty()
                .split(' ')
                .filter { '=' in it }
                .map { RealServer(it.substringBefore('='), it.substringAfter('=')) }

        /** Runs [block] on every server that's up (and [serves] what it needs); fails naming each one it failed on. */
        fun each(
            serves: (RealServer) -> Boolean = { true },
            block: (RealServer) -> Unit,
        ) {
            val servers = all.filter(serves)
            assumeTrue("DAV_TEST_SERVERS names no server for this", servers.isNotEmpty())
            val failures = servers.mapNotNull { s -> runCatching { block(s) }.exceptionOrNull()?.let { s.name to it } }
            if (failures.isEmpty()) return
            throw AssertionError(failures.joinToString("\n") { (name, e) -> "$name: $e" }, failures.first().second)
                .apply { failures.drop(1).forEach { addSuppressed(it.second) } }
        }

        /** Those that keep files too, not just calendars and contacts. */
        fun hasFiles(server: RealServer) = server.name == "nextcloud"
    }
}
