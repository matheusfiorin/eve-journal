package com.echelon.eve.fly.alerts

import com.echelon.eve.fly.mail.MailBox
import com.echelon.eve.fly.mail.MailHeader
import java.time.Instant

// The pilot's own inbox alerts, without Android: what is new in the mail the Worker read into the pilot's private
// snapshot. PilotAlertWork.kt runs it every hour with each connected pilot's own session, so a pilot's alerts only ever
// reach the phone that pilot signed in on: nothing here goes through the wing, and the wingmate's phone never reads it.

/** One switch in Settings › Pilot alerts, with its Android notification channel. */
enum class InboxAlertKind(val id: String, val label: String, val summary: String, val channel: String) {
    Mail("mail", "New EVE mail", "A mail arrives in your EVE inbox", PilotAlerts.CHANNEL_MAIL),
}

/**
 * One pilot's private data as the job read it, with that pilot's own session. [mail] is null when the mail could not be
 * read this time (no permission, an error, not synced yet): nothing fires for it and its memory is kept.
 */
data class PilotInbox(val pilotId: Long, val pilotName: String, val mail: MailBox? = null)

/**
 * One notification. [key] is unique per thing told (it is also the notification's tag), [lines] are the extra lines of
 * an expanded notification, and [route] is the sub-screen a tap opens ("Fly/mail/<id>").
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
 */
data class InboxMemory(val mailSeen: Map<Long, Long> = emptyMap())

data class InboxRun(val alerts: List<InboxAlert>, val memory: InboxMemory)

/** Names for the notification text; a sender without a name reads "someone". */
fun interface InboxNames {
    fun name(id: Long): String?
}

/** A mail older than this is never told, whatever the memory says (a phone that was off for a week stays quiet). */
const val MAIL_WINDOW_MS = 3L * 24 * 3600 * 1000
/** Lines in an expanded notification about several mails. */
const val MAIL_LINES = 5

/** The mails worth telling in [box] for [pilotId] above [seen]: unread, not sent by the pilot, and recent. Newest first. */
fun freshMails(box: MailBox, pilotId: Long, seen: Long, now: Long): List<MailHeader> = box.mails
    .filter { it.id > seen && !it.read && it.from != pilotId }
    .filter { m -> mailTime(m)?.let { now - it <= MAIL_WINDOW_MS } ?: true }
    .sortedByDescending { it.id }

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
    return InboxRun(alerts, InboxMemory(seen))
}

private fun sender(m: MailHeader, names: InboxNames) = m.from?.let { names.name(it) } ?: "someone"
private fun subject(m: MailHeader) = m.subject.ifBlank { "(no subject)" }

/** One mail: who sent it and its subject. Several: how many, from whom, and a line per mail. */
private fun mailAlert(inbox: PilotInbox, fresh: List<MailHeader>, several: Boolean, names: InboxNames): InboxAlert {
    val who = if (several) "${inbox.pilotName}: " else ""
    val newest = fresh.first()
    if (fresh.size == 1) return InboxAlert(InboxAlertKind.Mail, "mail:${inbox.pilotId}:${newest.id}", inbox.pilotId,
        "${who}New mail from ${sender(newest, names)}", subject(newest), "Fly/mail/${newest.id}")
    val senders = fresh.map { sender(it, names) }.distinct()
    val from = when (senders.size) {
        1 -> "From ${senders[0]}"
        2 -> "From ${senders[0]} and ${senders[1]}"
        else -> "From ${senders[0]}, ${senders[1]} and others"
    }
    val lines = fresh.take(MAIL_LINES).map { "${sender(it, names)}: ${subject(it)}" } + listOfNotNull((fresh.size - MAIL_LINES).takeIf { it > 0 }?.let { "and $it more" })
    return InboxAlert(InboxAlertKind.Mail, "mail:${inbox.pilotId}:${newest.id}", inbox.pilotId, "$who${fresh.size} new EVE mails", from, "Fly/mail", lines)
}
