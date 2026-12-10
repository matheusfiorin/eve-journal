package com.echelon.eve.fly.alerts

import com.echelon.eve.fly.calendar.CalendarBook
import com.echelon.eve.fly.calendar.CalendarEvent
import com.echelon.eve.fly.calendar.EventResponse
import com.echelon.eve.fly.calendar.dayName
import com.echelon.eve.fly.calendar.eveTime
import com.echelon.eve.fly.calendar.startsIn
import com.echelon.eve.fly.mail.MailBox
import com.echelon.eve.fly.mail.MailHeader
import java.time.Instant
import java.time.ZoneOffset

// The pilot's own inbox alerts, without Android: what is new in the mail the Worker read into the pilot's private
// snapshot, and the calendar events that start soon. PilotAlertWork.kt runs it every hour with each connected pilot's own session, so a pilot's alerts only ever
// reach the phone that pilot signed in on: nothing here goes through the wing, and the wingmate's phone never reads it.

/** One switch in Settings › Pilot alerts, with its Android notification channel. */
enum class InboxAlertKind(val id: String, val label: String, val summary: String, val channel: String) {
    Mail("mail", "New EVE mail", "A mail arrives in your EVE inbox", PilotAlerts.CHANNEL_MAIL),
    Calendar("calendar", "Calendar events", "An event you have not declined starts within 24 hours", PilotAlerts.CHANNEL_CALENDAR),
}

/**
 * One pilot's private data as the job read it, with that pilot's own session. [mail], [calendar] or [planets] is null when it could
 * not be read this time (no permission, an error, not synced yet): nothing fires for it and its memory is kept.
 */
data class PilotInbox(val pilotId: Long, val pilotName: String, val mail: MailBox? = null, val calendar: CalendarBook? = null, val planets: List<AlertPlanet>? = null)

/**
 * One notification. [key] is unique per thing told (it is also the notification's tag), [lines] are the extra lines of
 * an expanded notification, and [route] is the sub-screen a tap opens, in the Pilot tab ("Pilot/mail/<id>",
 * "Pilot/calendar/<id>"; the "Fly/…" routes of notifications already posted still resolve, as aliases).
 */
data class InboxAlert(
    val kind: InboxAlertKind,
    val key: String,
    val pilotId: Long,
    val title: String,
    val body: String,
    val route: String,
    val lines: List<String> = emptyList(),
)

/**
 * What the job remembers between runs. [mailSeen] is the newest mail id already looked at, per pilot: EVE's mail ids only
 * grow, so a mail above it is new. A pilot missing from it has not been looked at yet: the first look takes the inbox as
 * it is and tells nothing, so switching alerts on (or a new phone) is never a flood of old mail.
 * [told] holds the events already told ("event:<pilot>:<event>:<start>"); an event leaves it once it no longer starts
 * within the window, and a moved event is a new key, so it is told again.
 */
data class InboxMemory(val mailSeen: Map<Long, Long> = emptyMap(), val told: Set<String> = emptySet())

data class InboxRun(val alerts: List<InboxAlert>, val memory: InboxMemory)

/** Names for the notification text; a sender without a name reads "someone". */
fun interface InboxNames {
    fun name(id: Long): String?
}

/** A mail older than this is never told, whatever the memory says (a phone that was off for a week stays quiet). */
const val MAIL_WINDOW_MS = 3L * 24 * 3600 * 1000
/** Lines in an expanded notification about several mails. */
const val MAIL_LINES = 5
/** How far ahead an event is told. */
const val EVENT_WINDOW_MS = 24L * 3600 * 1000

/** The mails worth telling in [box] for [pilotId] above [seen]: unread, not sent by the pilot, and recent. Newest first. */
fun freshMails(box: MailBox, pilotId: Long, seen: Long, now: Long): List<MailHeader> = box.mails
    .filter { it.id > seen && !it.read && it.from != pilotId }
    .filter { m -> mailTime(m)?.let { now - it <= MAIL_WINDOW_MS } ?: true }
    .sortedByDescending { it.id }

/** The events in [book] worth telling at [now]: not deleted, not declined, starting within [EVENT_WINDOW_MS]. Soonest first. */
fun soonEvents(book: CalendarBook, now: Long): List<CalendarEvent> = book.events
    .filter { !it.gone && it.response != EventResponse.Declined && it.startMillis > now && it.startMillis - now <= EVENT_WINDOW_MS }
    .sortedBy { it.startMillis }

fun eventKey(pilotId: Long, e: CalendarEvent) = "event:$pilotId:${e.id}:${e.startMillis}"

private fun mailTime(m: MailHeader): Long? = runCatching { Instant.parse(m.time).toEpochMilli() }.getOrNull()

/**
 * Works out what to tell for these pilots. A switched-off kind tells nothing and leaves its memory as it was (switching
 * it on again starts over, see [PilotAlertPrefs.setEnabled]). [names] gives the senders' names.
 */
fun evaluateInboxAlerts(
    inboxes: List<PilotInbox>,
    enabled: Set<InboxAlertKind>,
    memory: InboxMemory,
    now: Long,
    names: InboxNames = InboxNames { null },
): InboxRun {
    val alerts = mutableListOf<InboxAlert>()
    val seen = memory.mailSeen.toMutableMap()
    val several = inboxes.size > 1
    if (InboxAlertKind.Mail in enabled) for (inbox in inboxes) {
        val box = inbox.mail ?: continue
        val newest = box.mails.maxOfOrNull { it.id } ?: 0L
        val before = memory.mailSeen[inbox.pilotId]
        seen[inbox.pilotId] = maxOf(newest, before ?: 0L)
        if (before == null) continue // the first look takes the inbox as it is
        val fresh = freshMails(box, inbox.pilotId, before, now)
        if (fresh.isNotEmpty()) alerts += mailAlert(inbox, fresh, several, names)
    }
    var told = memory.told
    if (InboxAlertKind.Calendar in enabled) for (inbox in inboxes) {
        val book = inbox.calendar ?: continue
        val soon = soonEvents(book, now)
        val keys = soon.map { eventKey(inbox.pilotId, it) }
        soon.zip(keys).filter { (_, k) -> k !in memory.told }.forEach { (e, k) -> alerts += eventAlert(inbox, e, k, several, now) }
        // This pilot's told events are now exactly the ones still ahead in the window; other pilots' stay as they were.
        told = told.filterNot { it.startsWith("event:${inbox.pilotId}:") }.toSet() + keys
    }
    return InboxRun(alerts, InboxMemory(seen, told))
}

/** "Fleet op in 5h 10m", "Today at 19:00 EVE", and whether it is important or still waits for an answer. */
private fun eventAlert(inbox: PilotInbox, e: CalendarEvent, key: String, several: Boolean, now: Long): InboxAlert {
    val who = if (several) "${inbox.pilotName}: " else ""
    val day = dayName(Instant.ofEpochMilli(e.startMillis).atZone(ZoneOffset.UTC).toLocalDate(), now)
    val notes = listOfNotNull("Important".takeIf { e.important }, "No reply yet".takeIf { e.response == EventResponse.NotResponded })
    val body = (listOf("$day at ${eveTime(e.startMillis)} EVE") + notes).joinToString(" · ")
    return InboxAlert(InboxAlertKind.Calendar, key, inbox.pilotId, "$who${e.title.ifBlank { "An event" }} ${startsIn(e, now)}", body, "Pilot/calendar/${e.id}")
}

private fun sender(m: MailHeader, names: InboxNames) = m.from?.let { names.name(it) } ?: "someone"
private fun subject(m: MailHeader) = m.subject.ifBlank { "(no subject)" }

/** One mail: who sent it and its subject. Several: how many, from whom, and a line per mail. */
private fun mailAlert(inbox: PilotInbox, fresh: List<MailHeader>, several: Boolean, names: InboxNames): InboxAlert {
    val who = if (several) "${inbox.pilotName}: " else ""
    val newest = fresh.first()
    if (fresh.size == 1) return InboxAlert(InboxAlertKind.Mail, "mail:${inbox.pilotId}:${newest.id}", inbox.pilotId,
        "${who}New mail from ${sender(newest, names)}", subject(newest), "Pilot/mail/${newest.id}")
    val senders = fresh.map { sender(it, names) }.distinct()
    val from = when (senders.size) {
        1 -> "From ${senders[0]}"
        2 -> "From ${senders[0]} and ${senders[1]}"
        else -> "From ${senders[0]}, ${senders[1]} and others"
    }
    val lines = fresh.take(MAIL_LINES).map { "${sender(it, names)}: ${subject(it)}" } + listOfNotNull((fresh.size - MAIL_LINES).takeIf { it > 0 }?.let { "and $it more" })
    return InboxAlert(InboxAlertKind.Mail, "mail:${inbox.pilotId}:${newest.id}", inbox.pilotId, "$who${fresh.size} new EVE mails", from, "Pilot/mail", lines)
}
