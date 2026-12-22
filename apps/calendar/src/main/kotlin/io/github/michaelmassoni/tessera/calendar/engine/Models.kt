package io.github.michaelmassoni.tessera.calendar.engine

/** A calendar from CalendarContract.Calendars. [color] is the account's ARGB colour. */
data class CalendarInfo(
    val id: Long,
    val name: String,
    val accountName: String,
    val accountType: String,
    val color: Int,
    val visible: Boolean,
    val writable: Boolean,
    /** The person's own email addresses in it, in lower case: which guest they are. */
    val addresses: Set<String> = emptySet(),
    /** Whether the server passes answers on to the organiser; null when it isn't known (another app syncs it). */
    val sendsAnswers: Boolean? = null,
    /** A server's own calendar of the contacts' birthdays (Nextcloud makes one). */
    val birthdays: Boolean = false,
)

/** An answer to an invitation, with its value in CalendarContract.Attendees.ATTENDEE_STATUS. */
enum class Answer(
    val status: Int,
) {
    Yes(1),
    Maybe(4),
    No(2),
}

/** Someone invited to an event, or its organiser. */
data class Guest(
    val email: String,
    val name: String = "",
    val organizer: Boolean = false,
    val optional: Boolean = false,
    /** Null until they've answered. */
    val answer: Answer? = null,
)

/** The guests of an event, the organiser first, then by name. */
data class Guests(
    val list: List<Guest> = emptyList(),
    /** Which of them is the person, if any. */
    val me: Guest? = null,
) {
    /** The organiser doesn't answer their own invitation. */
    val canAnswer: Boolean get() = me != null && !me.organizer

    companion object {
        /** From the provider's [rows], where an organiser who also takes part is there twice. */
        fun of(
            rows: List<AttendeeRow>,
            addresses: Set<String>,
        ): Guests {
            val list =
                rows
                    // Rooms and equipment aren't guests.
                    .filter { it.type != 3 && it.email.isNotBlank() }
                    .groupBy { it.email.lowercase() }
                    .map { (_, same) ->
                        val invited = same.firstOrNull { !it.organizer } ?: same.first()
                        Guest(
                            email = invited.email,
                            name = same.firstNotNullOfOrNull { r -> r.name.ifBlank { null } }.orEmpty(),
                            organizer = same.any { it.organizer },
                            optional = invited.type == 2,
                            answer = Answer.entries.firstOrNull { it.status == invited.status },
                        )
                    }.sortedWith(compareBy<Guest> { !it.organizer }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name.ifBlank { it.email } })
            // Only the organiser: nobody else is invited.
            if (list.all { it.organizer }) return Guests()
            return Guests(list, list.firstOrNull { it.email.lowercase() in addresses })
        }
    }
}

/**
 * The calendars the editor offers: writable ones that are shown (ticked in the app), plus [current],
 * the event's own calendar, even when hidden. With none shown, every writable calendar, so a new
 * event always has somewhere to go.
 */
fun editorCalendars(
    all: List<CalendarInfo>,
    current: Long?,
): List<CalendarInfo> {
    val writable = all.filter { it.writable }
    return writable.filter { it.visible || it.id == current }.ifEmpty { writable }
}

/**
 * The calendar a new event starts in, from the editor's [choices]: [preferred] (the Default calendar
 * setting) while it can still take events, else the first shown one, else the first.
 */
fun newEventCalendar(
    choices: List<CalendarInfo>,
    preferred: Long?,
): CalendarInfo? = choices.firstOrNull { it.id == preferred } ?: choices.firstOrNull { it.visible } ?: choices.firstOrNull()

/**
 * One occurrence of an event (CalendarContract.Instances). [begin] and [end] are epoch ms. For
 * all-day events they are UTC midnights, as the provider stores them.
 */
data class Instance(
    val eventId: Long,
    val begin: Long,
    val end: Long,
    val title: String,
    val allDay: Boolean,
    val color: Int,
    val calendarId: Long,
    val location: String = "",
    val rrule: String? = null,
)

/** The fields the editor edits. Times are epoch ms; [allDay] events use UTC midnights. */
data class EventDraft(
    val id: Long? = null,
    val calendarId: Long = 0,
    val title: String = "",
    val allDay: Boolean = false,
    val start: Long = 0,
    val end: Long = 0,
    val timeZone: String = "UTC",
    val location: String = "",
    val description: String = "",
    val rrule: String? = null,
    /** Occurrences left out of a repeating event (EXDATE: comma-separated UTC stamps). */
    val exdate: String? = null,
    /** Minutes before the start. */
    val reminders: List<Int> = emptyList(),
)
