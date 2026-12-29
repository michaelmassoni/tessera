package io.github.michaelmassoni.tessera.contacts.engine

/**
 * A contact can be made of several raw contacts: the person's own (the device, a CardDAV or
 * Google account) and copies other apps add (Signal, WhatsApp, Telegram), which those apps
 * overwrite. The rules for showing and editing such a contact. Pure, so it's unit tested.
 */
object RawChoice {
    /**
     * The raw contacts whose rows can be edited: every one in the person's own accounts (whose
     * sync adapter uploads changes, or the device), else just the first. New rows go to the first.
     * [appTypes] are the account types whose sync adapter only mirrors (doesn't upload changes).
     */
    fun editable(
        raws: Map<Long, AccountRef>,
        appTypes: Set<String>,
    ): List<Long> =
        raws
            .filterValues { it.isDevice || it.type !in appTypes }
            .keys
            .toList()
            .ifEmpty { raws.keys.take(1) }

    /**
     * The rows to edit: those of the [editable] raw contacts, each value once as in [distinct],
     * carrying the rows that repeat it as [Labeled.twins] so an edit or removal covers them all.
     */
    fun editRows(
        values: List<Labeled>,
        rawOf: (Labeled) -> Long?,
        editable: List<Long>,
        key: (String) -> String,
    ): List<Labeled> {
        val own = values.filter { rawOf(it) in editable }
        return distinct(own, rawOf, editable.firstOrNull(), key).map { shown ->
            shown.copy(twins = own.filter { it.id != shown.id && key(it.value) == key(shown.value) }.mapNotNull { it.id })
        }
    }

    /**
     * Each value once (the same number written differently, the same email in another case),
     * the row from [preferredRaw] kept when there's a choice, otherwise the first; in the original order.
     */
    fun distinct(
        values: List<Labeled>,
        rawOf: (Labeled) -> Long?,
        preferredRaw: Long?,
        key: (String) -> String,
    ): List<Labeled> {
        val chosen = LinkedHashMap<String, Labeled>()
        for (v in values) {
            val k = key(v.value)
            val kept = chosen[k]
            if (kept == null || (rawOf(kept) != preferredRaw && rawOf(v) == preferredRaw)) chosen[k] = v
        }
        val keep = chosen.values.toSet()
        return values.filter { it in keep }
    }

    /** Phone numbers match on their last nine digits (national and international forms). */
    fun phoneKey(number: String): String = number.filter(Char::isDigit).takeLast(9).ifEmpty { number.trim() }

    fun emailKey(address: String): String = address.trim().lowercase()

    fun addressKey(address: String): String = address.trim().lowercase()
}
