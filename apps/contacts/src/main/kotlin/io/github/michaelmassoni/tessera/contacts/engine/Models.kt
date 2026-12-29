package io.github.michaelmassoni.tessera.contacts.engine

/** The account a raw contact is stored in. Both null means the device ("Phone") account. */
data class AccountRef(
    val name: String?,
    val type: String?,
) {
    val isDevice: Boolean get() = name == null && type == null

    companion object {
        val Device = AccountRef(null, null)
    }
}

/** One row of the contact list: enough to show, sort and search it. */
data class ContactSummary(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val starred: Boolean = false,
    val photoUri: String? = null,
    val phones: List<String> = emptyList(),
    val emails: List<String> = emptyList(),
    val accounts: Set<AccountRef> = emptySet(),
)

/** A typed value such as a phone number. [type] is the ContactsContract TYPE constant; [label] is used when it is TYPE_CUSTOM. */
data class Labeled(
    val value: String,
    val type: Int,
    val label: String? = null,
    /** The data row's id, or null for a value added in the editor. */
    val id: Long? = null,
    /** Rows holding the same value in the person's other copies of the contact: an edit changes them too. */
    val twins: List<Long> = emptyList(),
)

/**
 * The editable fields of a contact. Single-valued fields carry the id of the row they came
 * from, so an edit updates that row instead of adding another.
 */
data class ContactForm(
    val givenName: String = "",
    val familyName: String = "",
    val nameId: Long? = null,
    val phones: List<Labeled> = emptyList(),
    val emails: List<Labeled> = emptyList(),
    val addresses: List<Labeled> = emptyList(),
    val company: String = "",
    val companyId: Long? = null,
    /** ISO date ("1990-04-23") or "--04-23" without a year, as stored by ContactsContract. */
    val birthday: String = "",
    val birthdayId: Long? = null,
    val note: String = "",
    val noteId: Long? = null,
) {
    val isEmpty: Boolean
        get() =
            givenName.isBlank() && familyName.isBlank() && company.isBlank() &&
                phones.all { it.value.isBlank() } && emails.all { it.value.isBlank() }

    /**
     * This contact with what another app sent to add to it: numbers and emails it doesn't have yet,
     * and the company and note where it has none. Its name stays.
     */
    fun adding(extra: ContactForm): ContactForm {
        fun List<Labeled>.plusNew(
            more: List<Labeled>,
            key: (String) -> String,
        ): List<Labeled> {
            val have = map { key(it.value) }.toSet()
            return this + more.filter { key(it.value) !in have }
        }
        return copy(
            phones = phones.plusNew(extra.phones, RawChoice::phoneKey),
            emails = emails.plusNew(extra.emails, RawChoice::emailKey),
            company = company.ifBlank { extra.company },
            note = note.ifBlank { extra.note },
        )
    }
}

/** Everything the detail screen shows. */
data class ContactDetail(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val starred: Boolean,
    val photoUri: String?,
    val phones: List<Labeled>,
    val emails: List<Labeled>,
    val addresses: List<Labeled>,
    val events: List<Labeled>,
    val websites: List<String>,
    val company: String,
    val title: String,
    val note: String,
    val accounts: Set<AccountRef>,
    /** The raw contact new rows and the photo go to (the first of the person's own). */
    val rawContactId: Long,
    val form: ContactForm,
) {
    /** Numbers and emails shown here but not in [form]: another app's (Signal, WhatsApp), changed only there. */
    val fromApps: List<String>
        get() {
            val phoneKeys = form.phones.map { RawChoice.phoneKey(it.value) }.toSet()
            val emailKeys = form.emails.map { RawChoice.emailKey(it.value) }.toSet()
            return phones.map { it.value }.filter { RawChoice.phoneKey(it) !in phoneKeys } +
                emails.map { it.value }.filter { RawChoice.emailKey(it) !in emailKeys }
        }
}
