package io.github.michaelmassoni.tessera.messages.engine

/** A reaction shown on a message: the emoji, who sent it, and the id of the text it came in. */
data class Reaction(
    val emoji: String,
    val sender: String?,
    val messageId: String,
)

/**
 * Tapbacks an iPhone sends as plain texts when it can't use iMessage or RCS ("Loved “See you at
 * seven!”"), read back into reactions on the message they quote (docs/messages.md).
 */
object Reactions {
    /** What a reaction text says: add or take away [emoji] on the message [quote], or on a picture. */
    data class Parsed(
        val emoji: String,
        /** The quoted text, or null for a reaction to "an image". */
        val quote: String?,
        val removed: Boolean = false,
    )

    private val VERBS =
        mapOf(
            "Loved" to "❤️",
            "Liked" to "👍",
            "Disliked" to "👎",
            "Laughed at" to "😂",
            "Emphasized" to "‼️",
            // British spelling, as an iPhone set to Australian or British English writes it.
            "Emphasised" to "‼️",
            "Questioned" to "❓",
        )

    private val REMOVED =
        mapOf(
            "a heart" to "❤️",
            "a like" to "👍",
            "a dislike" to "👎",
            "a laugh" to "😂",
            "an exclamation" to "‼️",
            "an exclamation mark" to "‼️",
            "a question mark" to "❓",
        )

    private const val IMAGE = "an image"

    /** The quoted text, between curly or straight double quotes, or null for "an image". */
    private fun target(rest: String): Pair<Boolean, String?>? {
        val s = rest.trim()
        if (s == IMAGE) return true to null
        if (s.length < 2) return null
        val open = s.first()
        val close = s.last()
        val quoted = (open == '“' && close == '”') || (open == '"' && close == '"')
        return if (quoted && s.length > 2) true to s.substring(1, s.length - 1) else null
    }

    fun parse(body: String): Parsed? {
        val text = body.trim()
        VERBS.forEach { (verb, emoji) ->
            if (text.startsWith("$verb ")) {
                target(text.removePrefix("$verb "))?.let { return Parsed(emoji, it.second) }
            }
        }
        if (text.startsWith("Reacted ")) {
            val rest = text.removePrefix("Reacted ")
            val to = rest.indexOf(" to ")
            if (to > 0) {
                val emoji = rest.substring(0, to)
                if (isEmoji(emoji)) target(rest.substring(to + 4))?.let { return Parsed(emoji, it.second) }
            }
        }
        if (text.startsWith("Removed ")) {
            val rest = text.removePrefix("Removed ")
            val from = rest.indexOf(" from ")
            if (from > 0) {
                val what = rest.substring(0, from)
                val emoji = REMOVED[what] ?: what.takeIf(::isEmoji)
                if (emoji != null) target(rest.substring(from + 6))?.let { return Parsed(emoji, it.second, removed = true) }
            }
        }
        return null
    }

    /** One emoji (with any modifiers and joiners): no letters, digits or spaces, and short. */
    private fun isEmoji(s: String): Boolean =
        s.isNotEmpty() && s.length <= 16 && s.codePoints().allMatch { !Character.isLetterOrDigit(it) && !Character.isWhitespace(it) } &&
            s.codePoints().anyMatch { it >= 0x2000 }

    private fun normal(s: String) = s.trim().replace(Regex("\\s+"), " ")

    /** True if [body] is the message [quote] names: the same text, or its start when cut short with "…". */
    fun matches(
        quote: String,
        body: String,
    ): Boolean {
        val q = normal(quote)
        val b = normal(body)
        if (q.isEmpty() || b.isEmpty()) return false
        if (q == b) return true
        val cut = q.removeSuffix("…").removeSuffix("...").trimEnd()
        return cut.length < q.length && cut.isNotEmpty() && b.startsWith(cut)
    }

    /**
     * [messages] with received reaction texts folded into the messages they react to. A reaction
     * that matches no earlier message stays as it is, a normal text.
     */
    fun fold(messages: List<Message>): List<Message> {
        val sorted = messages.sortedBy { it.date }
        val reactions = LinkedHashMap<String, MutableList<Reaction>>()
        val hidden = HashSet<String>()
        sorted.forEachIndexed { i, m ->
            if (m.outgoing || m.attachments.isNotEmpty()) return@forEachIndexed
            val parsed = parse(m.body) ?: return@forEachIndexed
            val target =
                (i - 1 downTo 0)
                    .asSequence()
                    .map { sorted[it] }
                    .filter { it.id !in hidden }
                    .firstOrNull { t ->
                        if (parsed.quote == null) t.attachments.any { it.isImage } else matches(parsed.quote, t.body)
                    } ?: return@forEachIndexed
            hidden += m.id
            val list = reactions.getOrPut(target.id) { mutableListOf() }
            // One reaction per person on a message: a new one replaces theirs, a removal takes it away.
            val existing = list.indexOfFirst { it.sender == m.sender && it.emoji.isNotEmpty() }
            if (parsed.removed) {
                if (existing >= 0 && list[existing].emoji == parsed.emoji) {
                    // Keep the removal text's id with the reaction, so deleting the message deletes both.
                    list[existing] = list[existing].copy(emoji = "")
                }
                list += Reaction("", m.sender, m.id)
            } else {
                if (existing >= 0) list[existing] = list[existing].copy(emoji = "")
                list += Reaction(parsed.emoji, m.sender, m.id)
            }
        }
        return sorted.filter { it.id !in hidden }.map { m ->
            reactions[m.id]?.let { m.copy(reactions = it.toList()) } ?: m
        }
    }

    /** The chip's contents: each emoji once, in the order first given, with how many gave it. */
    fun summary(reactions: List<Reaction>): List<Pair<String, Int>> =
        reactions
            .filter { it.emoji.isNotEmpty() }
            .groupingBy { it.emoji }
            .eachCount()
            .toList()
}
