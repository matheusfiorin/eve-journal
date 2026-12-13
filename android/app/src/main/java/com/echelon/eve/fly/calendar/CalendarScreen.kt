package com.echelon.eve.fly.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.FlyPage
import com.echelon.eve.fly.mail.parseMailBody
import com.echelon.eve.fly.mail.styled
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.Countdown
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.EveImages
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.components.StatusDot
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.color
import com.echelon.eve.ui.components.rememberNow
import com.echelon.eve.ui.format.formatDateTime
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing

/** The response's tone: accepted reads ok, tentative amber, declined red, no reply neutral. */
private val EventResponse.tone: Tone get() = when (this) {
    EventResponse.Accepted -> Tone.Ok
    EventResponse.Tentative -> Tone.Warn
    EventResponse.Declined -> Tone.Danger
    EventResponse.NotResponded -> Tone.Neutral
}

/**
 * Fly › Calendar: the events still to come in order, grouped by EVE day, with a live countdown to the next one and the
 * pilot's answer on each. A tap opens the event.
 */
@Composable
fun CalendarScreen(
    pilot: Pilot?,
    ui: CalendarUi,
    onOpen: (CalendarEvent) -> Unit,
    modifier: Modifier = Modifier,
    now: Long? = null,
) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    val book = ui.book
    val c = Echelon.colors
    val t = rememberNow(now, periodMillis = 30_000)
    when {
        ui.loading -> SkeletonRows(rows = 5, label = "Loading ${pilot.displayName}'s calendar…")
        book == null -> ErrorState("Calendar unavailable", ui.note ?: "No calendar synced yet.", tone = Tone.Warn)
        else -> {
            val events = remember(book, t) { upcoming(book, t) }
            if (ui.note != null) Text(ui.note, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            if (events.isEmpty()) {
                EmptyState("Nothing on ${pilot.displayName}'s EVE calendar from now on.", title = "No upcoming events", icon = EchelonIcons.Calendar)
                return@FlyPage
            }
            NextEvent(events.first(), t, now, onOpen)
            val counts = remember(events) { countsOf(events) }
            StatRow(Modifier) {
                StatTile("Upcoming", counts.upcoming.toDouble(), Modifier.weight(1f))
                StatTile("Accepted", counts.accepted.toDouble(), Modifier.weight(1f), tone = if (counts.accepted > 0) Tone.Ok else Tone.Neutral)
                StatTile("No reply", counts.unanswered.toDouble(), Modifier.weight(1f), tone = if (counts.unanswered > 0) Tone.Warn else Tone.Neutral)
            }
            if (book.pending) Text("Some event details are still on their way; they arrive with the next sync.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            val days = remember(events, t) { groupByDay(events, t) }
            days.forEach { day ->
                SectionHeader(day.name, subtitle = if (day.events.size == 1) "1 event" else "${day.events.size} events")
                EchelonCard(padding = false) {
                    day.events.forEachIndexed { i, e ->
                        if (i > 0) Hairline()
                        EventRow(e, t, onClick = { onOpen(e) })
                    }
                }
            }
            Text("Times are EVE time (UTC). Answer invitations in EVE.", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
        }
    }
}

/** The soonest event: its title, when, and a rolling countdown to its start (or "Under way" while it runs). */
@Composable
private fun NextEvent(e: CalendarEvent, t: Long, now: Long?, onOpen: (CalendarEvent) -> Unit) {
    val c = Echelon.colors
    EchelonCard(tone = if (e.important) Tone.Warn else Tone.Accent, onClick = { onOpen(e) }, onClickLabel = "Open the event") {
        Text(if (e.isLive(t)) "Under way" else "Next event", style = Echelon.type.label, color = c.textMuted)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(e.title.ifBlank { "(untitled event)" }, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${dayName(java.time.Instant.ofEpochMilli(e.startMillis).atZone(java.time.ZoneOffset.UTC).toLocalDate(), t)} · ${eveTime(e.startMillis)}", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Tag(e.response.label, tone = e.response.tone)
                    if (e.important) Tag("Important", tone = Tone.Warn)
                }
            }
            Countdown(e.startMillis, now = now, doneLabel = if (e.isLive(t)) "Now" else "Started", warnUnderMillis = 15 * 60_000L, celebrate = false)
        }
    }
}

@Composable
private fun EventRow(e: CalendarEvent, t: Long, onClick: () -> Unit) {
    val supporting = listOfNotNull(
        formatMinutes(e.detail?.durationMinutes),
        e.detail?.owner?.let(::ownerName),
        "Important".takeIf { e.important },
    ).joinToString(" · ").ifBlank { null }
    ListRow(
        title = e.title.ifBlank { "(untitled event)" },
        supporting = supporting,
        meta = startsIn(e, t),
        leading = { TimeTile(e, t) },
        trailing = { Tag(e.response.label, tone = e.response.tone) },
        onClick = onClick,
    )
}

/** The start in EVE time, framed in amber for an important event, with a live dot while it runs. */
@Composable
private fun TimeTile(e: CalendarEvent, t: Long) {
    val c = Echelon.colors
    val shape = RoundedCornerShape(Radii.control)
    val ring = if (e.important) Tone.Warn.color() else c.line
    Box(
        Modifier.widthIn(min = 52.dp).clip(shape).background(c.surfaceSunk).border(1.dp, ring, shape)
            .semantics { contentDescription = "Starts ${eveTime(e.startMillis)} EVE time" },
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(eveTime(e.startMillis), style = Echelon.type.num, color = c.text)
            if (e.isLive(t)) StatusDot(Tone.Ok, live = true)
        }
    }
}

/** One event: when it runs, who owns it, the pilot's answer and its text (from the mail reader's whitelist, never HTML). */
@Composable
fun CalendarEventScreen(e: CalendarEvent, modifier: Modifier = Modifier, now: Long? = null) = FlyPage(modifier) {
    val c = Echelon.colors
    val t = rememberNow(now, periodMillis = 30_000)
    val d = e.detail
    EchelonCard(tone = if (e.important) Tone.Warn else Tone.Neutral) {
        Text(e.title.ifBlank { "(untitled event)" }, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Tag(e.response.label, tone = e.response.tone)
            if (e.important) Tag("Important", tone = Tone.Warn)
            if (e.isLive(t)) Tag("Now", tone = Tone.Ok)
        }
        KeyValueRow("Starts", formatDateTime(e.date))
        formatMinutes(d?.durationMinutes)?.let {
            KeyValueRow("Duration", it)
            KeyValueRow("Ends", formatDateTime(java.time.Instant.ofEpochMilli(e.endMillis).toString()))
        }
        d?.owner?.let { o ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                OwnerImage(o)
                Column(Modifier.weight(1f)) {
                    Text(ownerName(o), style = MaterialTheme.typography.bodyMedium, color = c.text)
                    Text(ownerKind(o), style = Echelon.type.label, color = c.textFaint)
                }
            }
        }
    }
    if (e.startMillis > t) EchelonCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Starts ${startsIn(e, t)}", style = MaterialTheme.typography.bodyMedium, color = c.textMuted, modifier = Modifier.weight(1f))
            Countdown(e.startMillis, now = now, doneLabel = "Started", warnUnderMillis = 15 * 60_000L, celebrate = false)
        }
    }
    when {
        e.gone -> ErrorState("Event not found", "EVE no longer has this event; it was probably deleted after the calendar was read.", tone = Tone.Warn)
        d == null -> EmptyState("The details of this event arrive with the next sync.", title = "Details on their way", icon = EchelonIcons.Calendar)
        else -> EchelonCard {
            val body = remember(d.text) { parseMailBody(d.text) }
            if (body.text.isBlank()) Text("This event has no description.", style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
            else SelectionContainer { Text(styled(body), style = MaterialTheme.typography.bodyMedium, color = c.text) }
        }
    }
    Text("Times are EVE time (UTC). Answer the invitation in EVE.", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
}

private fun ownerKind(o: EventOwner): String = when (o.kind) {
    "eve_server" -> "EVE event"
    "character" -> "Character"
    "corporation" -> "Corporation"
    "alliance" -> "Alliance"
    "faction" -> "Faction"
    else -> o.kind
}

/** A portrait for a character, a logo for a corporation or alliance; CCP and factions get a plain tile with an initial. */
@Composable
private fun OwnerImage(o: EventOwner) {
    val shape = RoundedCornerShape(Radii.control)
    val size = 36.dp
    val c = Echelon.colors
    val url = when (o.kind) {
        "character" -> EveImages.portrait(o.id, size)
        "corporation" -> EveImages.corpLogo(o.id, size)
        "alliance" -> EveImages.allianceLogo(o.id, size)
        else -> null
    }
    val frame = Modifier.size(size).clip(shape).background(c.surfaceSunk)
    if (url == null) Box(frame, contentAlignment = Alignment.Center) { Text(ownerName(o).take(1), style = MaterialTheme.typography.labelLarge, color = c.textMuted) }
    else AsyncImage(url, contentDescription = null, modifier = frame, contentScale = ContentScale.Crop)
}
