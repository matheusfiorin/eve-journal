package com.echelon.eve.fly.calendar

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// The EVE calendar without Android: the Worker's value (operations.calendar.value, worker/pilotdata.js stepCalendar),
// the events still to come in order, grouped by EVE day (UTC, as the game's clock), and how far away each one is.

/** The pilot's answer to an invitation, as ESI names it. */
enum class EventResponse(val key: String, val label: String) {
    Accepted("accepted", "Accepted"),
    Tentative("tentative", "Tentative"),
    Declined("declined", "Declined"),
    NotResponded("not_responded", "No reply");

    companion object {
        fun of(key: String?): EventResponse = entries.firstOrNull { it.key == key } ?: NotResponded
    }
}

/** Who put the event on the calendar: CCP (eve_server), a character, corporation, alliance or faction. */
data class EventOwner(val id: Long, val name: String, val kind: String)

/** The detail ESI gives per event: how long it runs (minutes), who owns it and its text (EVE's markup, untrusted). */
data class EventDetail(val durationMinutes: Int? = null, val owner: EventOwner? = null, val text: String = "")

/**
 * One event. [startMillis] is the start in epoch ms. [detail] is null until the Worker has read it; [gone] means EVE no
 * longer finds the event (it was deleted after the list was read).
 */
data class CalendarEvent(
    val id: Long,
    val date: String,
    val startMillis: Long,
    val title: String,
    val response: EventResponse,
    val important: Boolean = false,
    val detail: EventDetail? = null,
    val gone: Boolean = false,
) {
    /** When it ends: start plus duration, or the start when the duration is unknown. */
    val endMillis: Long get() = startMillis + (detail?.durationMinutes ?: 0) * 60_000L
}

/** What the Worker kept: the next events (soonest first) and whether some details are still to be read. */
data class CalendarBook(val events: List<CalendarEvent>, val pending: Boolean = false)

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true
private fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

private fun parseDetail(o: JsonObject): EventDetail {
    val owner = (o["owner"] as? JsonObject)?.let { w -> w.long("id")?.let { EventOwner(it, w.text("name").orEmpty(), w.text("type") ?: "character") } }
    return EventDetail(o.int("duration")?.takeIf { it >= 0 }, owner, o.text("text").orEmpty())
}

/** The Worker's calendar value; an event without an id or a readable date is skipped. Soonest first. */
fun parseCalendar(value: JsonObject): CalendarBook {
    val events = value["events"].objects().mapNotNull { o ->
        val date = o.text("date") ?: return@mapNotNull null
        val start = runCatching { Instant.parse(date).toEpochMilli() }.getOrNull() ?: return@mapNotNull null
        val raw = o["detail"]
        CalendarEvent(
            id = o.long("id") ?: return@mapNotNull null,
            date = date,
            startMillis = start,
            title = o.text("title").orEmpty(),
            response = EventResponse.of(o.text("response")),
            important = o.flag("important"),
            detail = (raw as? JsonObject)?.let(::parseDetail),
            gone = (raw as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == false,
        )
    }.sortedWith(compareBy<CalendarEvent> { it.startMillis }.thenBy { it.id })
    return CalendarBook(events, value.flag("pending"))
}

/** The events that have not ended yet, soonest first: one under way stays until its duration is over. */
fun upcoming(book: CalendarBook, now: Long): List<CalendarEvent> = book.events.filter { maxOf(it.endMillis, it.startMillis) >= now }

/** Whether the event is running at [now]. */
fun CalendarEvent.isLive(now: Long): Boolean = now in startMillis until maxOf(endMillis, startMillis + 1)

/** One day of the list (EVE time, UTC). [key] is the ISO date, stable across syncs. */
data class EventDay(val key: String, val name: String, val events: List<CalendarEvent>)

private val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)
private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/** "Today", "Tomorrow", or "Sun 20 Dec", for the EVE day [date] seen at [now]. */
fun dayName(date: LocalDate, now: Long): String {
    val today = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate()
    return when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> date.format(DAY_FMT)
    }
}

/** The events grouped by EVE day, in order. An event under way since yesterday sits under its own start day. */
fun groupByDay(events: List<CalendarEvent>, now: Long): List<EventDay> =
    events.groupBy { Instant.ofEpochMilli(it.startMillis).atZone(ZoneOffset.UTC).toLocalDate() }
        .toSortedMap().map { (day, list) -> EventDay(day.toString(), dayName(day, now), list) }

/** "19:00" EVE time. */
fun eveTime(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).format(TIME_FMT)

/** "1h 30m", "45 min", "2d 4h"; null for no duration. */
fun formatMinutes(minutes: Int?): String? {
    if (minutes == null || minutes <= 0) return null
    val h = minutes / 60; val d = h / 24
    return when {
        d > 0 -> "${d}d" + if (h % 24 != 0) " ${h % 24}h" else ""
        h > 0 -> "${h}h" + if (minutes % 60 != 0) " ${minutes % 60}m" else ""
        else -> "$minutes min"
    }
}

/** How far the event is from [now]: "in 2h 10m", "in 3d 4h", "Now" while it runs, "Ended" after. */
fun startsIn(e: CalendarEvent, now: Long): String {
    if (e.isLive(now)) return "Now"
    val ms = e.startMillis - now
    if (ms < 0) return "Ended"
    val m = (ms + 59_999) / 60_000
    return "in " + (formatMinutes(m.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) ?: "1 min")
}

/** How the owner reads: CCP for the server's own events, else the owner's name or kind and id. */
fun ownerName(o: EventOwner): String = when {
    o.kind == "eve_server" -> o.name.ifBlank { "CCP" }
    o.name.isNotBlank() -> o.name
    else -> "${o.kind.replaceFirstChar { it.uppercase() }} ${o.id}"
}

/** The counts over the list: events to come, those accepted, and those still waiting for a reply. */
data class CalendarCounts(val upcoming: Int, val accepted: Int, val unanswered: Int)

fun countsOf(events: List<CalendarEvent>): CalendarCounts =
    CalendarCounts(events.size, events.count { it.response == EventResponse.Accepted }, events.count { it.response == EventResponse.NotResponded })
