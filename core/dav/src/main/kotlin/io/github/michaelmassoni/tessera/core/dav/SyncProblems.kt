package io.github.michaelmassoni.tessera.core.dav

/** Nothing more can be done until the server is reachable or the login is right: stop the sync. */
val SyncException.stopsSync get() = problem == SyncProblem.Unreachable || problem == SyncProblem.WrongLogin

val DavReply.isSuccess get() = code in 200..299

/** A DELETE's reply: the resource isn't on the server any more. */
val DavReply.isDeleted get() = isSuccess || code == 404 || code == 410

/**
 * What the server refused during a sync. One bad item or collection doesn't hold up the others: it's
 * noted here, the sync goes on, and [report] throws the first problem at the end. A problem that
 * stops everything ([stopsSync]) is thrown at once.
 */
class SyncProblems {
    private var first: SyncException? = null

    fun add(e: SyncException) {
        if (e.stopsSync) throw e
        if (first == null) first = e
    }

    fun refused(
        method: String,
        reply: DavReply,
    ) = add(SyncException(SyncProblem.Other, "$method ${reply.code}", reply.code))

    /** Runs [block], noting its problem unless that stops the sync. */
    inline fun carryOn(block: () -> Unit) =
        try {
            block()
        } catch (e: SyncException) {
            add(e)
        }

    fun report() {
        first?.let { throw it }
    }
}
