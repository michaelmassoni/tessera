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
)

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
