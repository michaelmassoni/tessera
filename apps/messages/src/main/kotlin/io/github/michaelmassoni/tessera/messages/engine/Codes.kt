package io.github.michaelmassoni.tessera.messages.engine

/**
 * One-time codes in received texts ("Your verification code is 482913"), offered to copy from the
 * notification and the bubble (docs/messages.md).
 */
object Codes {
    /** Words that say a text carries a code. English for now, like the reactions. */
    private val KEYWORD =
        Regex(
            "\\b(code|codes|otp|pin|passcode|password|verification|verify|security|one[- ]time|2fa|login|log in|sign[- ]in|authenticat\\w*|confirm\\w*)\\b",
            RegexOption.IGNORE_CASE,
        )

    /**
     * A candidate: 4 to 10 digits, digits and capitals with at least one digit, digits split once
     * by a space or hyphen ("123 456", "123-456"), or a letter prefix ("G-123456", copied as the digits).
     */
    private val CANDIDATE =
        Regex(
            // Not inside a word, an amount, a time, a date or a longer number ("1800 123 456").
            "(?<![\\w$€£¥.,:/+-])(?<!\\d )(?:[A-Z]{1,3}-)?(\\d{3,5}[ -]\\d{3,5}|(?=[A-Z0-9]*\\d)[A-Z0-9]{4,10})(?![\\w%:/-]|[.,]\\d| \\d)",
        )

    /** The code in [body], ready to paste (no spaces or hyphens), or null when it doesn't read as one. */
    fun find(body: String): String? {
        val keywords = KEYWORD.findAll(body).map { it.range }.toList()
        if (keywords.isEmpty()) return null
        return CANDIDATE
            .findAll(body)
            .map { m -> m.groups[1]!! }
            .mapNotNull { g ->
                val code = g.value.replace(" ", "").replace("-", "")
                if (code.length !in 4..10) return@mapNotNull null
                // Nearest keyword, by characters between them; a year ("since 2026") only if nothing is closer.
                val year = code.length == 4 && code.all(Char::isDigit) && code.toInt() in 1900..2100
                val distance =
                    (if (year) YEAR_PENALTY else 0) +
                        keywords.minOf { k ->
                            when {
                                g.range.first > k.last -> g.range.first - k.last
                                k.first > g.range.last -> k.first - g.range.last
                                else -> 0
                            }
                        }
                code to distance
            }.filter { it.second <= MAX_DISTANCE }
            .minByOrNull { it.second }
            ?.first
    }

    private const val MAX_DISTANCE = 60
    private const val YEAR_PENALTY = 40
}
