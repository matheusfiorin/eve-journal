package com.echelon.eve.fly

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.IndustryJob
import com.echelon.eve.core.model.Operation
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.SkillQueueItem
import com.echelon.eve.core.model.Skills
import com.echelon.eve.fly.calendar.CalendarBook
import com.echelon.eve.fly.calendar.dayName
import com.echelon.eve.fly.calendar.eveTime
import com.echelon.eve.fly.calendar.isLive
import com.echelon.eve.fly.calendar.parseCalendar
import com.echelon.eve.fly.calendar.startsIn
import com.echelon.eve.fly.calendar.upcoming
import com.echelon.eve.fly.clones.ClonesInfo
import com.echelon.eve.fly.clones.INFOMORPH_SYNCHRONIZING
import com.echelon.eve.fly.clones.cloneJumpReadyAt
import com.echelon.eve.fly.clones.levelOf
import com.echelon.eve.fly.contracts.ContractEntry
import com.echelon.eve.fly.killmails.KillRole
import com.echelon.eve.fly.killmails.KillmailRef
import com.echelon.eve.fly.killmails.parseKillmailRefs
import com.echelon.eve.fly.mail.MailBox
import com.echelon.eve.fly.mail.parseMailBox
import com.echelon.eve.fly.orders.OrderEntry
import com.echelon.eve.fly.skills.QueueState
import com.echelon.eve.fly.widgets.levelLabel
import com.echelon.eve.fly.widgets.trainingLabel
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.RowLive
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.rememberNow
import com.echelon.eve.ui.format.ago
import com.echelon.eve.ui.format.duration
import com.echelon.eve.ui.format.iskShort
import com.echelon.eve.ui.format.plural
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.floor
import kotlin.math.max

// The Pilot tab's live rows (nav.SubScreen.live): what each row says beside its title, read only from what the app
// already holds (the flying pilot's own snapshot, the public one every pilot shares, the wing summary, names resolved so
// far). Nothing here calls the network. A row whose data has not synced, or is private and the pilot is not signed in on
// this phone, answers null and keeps its static summary. The *Row functions are pure, for PilotHubRowsTest; the *Live
// composables only read state and hand it over.

// ---- Composable readers (FlyFeature registers them as the Pilot rows' live) ----

/** The flying pilot's state as the hub sees it; it changes whenever a snapshot is read. */
@Composable
private fun hubPilot(ctx: ScreenContext): PilotState? {
    val list = LocalAppContainer.current?.pilots?.pilots?.collectAsStateWithLifecycle()?.value ?: return null
    return ctx.pilot?.let { p -> list.firstOrNull { it.pilot == p } }
}

/** An operation of the private snapshot decoded, or null when not granted, not synced or not readable. Decoded once per snapshot. */
@Composable
private fun <T> rememberOp(op: Operation?, serializer: KSerializer<T>): T? = remember(op) { op.decoded(serializer) }

private fun <T> Operation?.decoded(serializer: KSerializer<T>): T? =
    this?.takeIf { it.permission != false && it.hasValue }?.value?.let { runCatching { EchelonJson.decodeFromJsonElement(serializer, it) }.getOrNull() }

private fun Operation?.readableObject(): JsonObject? = this?.takeIf { it.permission != false }?.value as? JsonObject

@Composable
internal fun skillQueueLive(ctx: ScreenContext): RowLive {
    val state = hubPilot(ctx)
    val names = LocalAppContainer.current?.eveNames?.names?.collectAsStateWithLifecycle()?.value.orEmpty()
    val now = rememberNow(periodMillis = 60_000)
    // Own snapshot first, else the public one (as the skill queue screen and the widgets read it).
    return skillQueueRow(state?.let { it.private?.queue ?: it.public?.queue }, names, now) ?: RowLive()
}

@Composable
internal fun allSkillsLive(ctx: ScreenContext): RowLive {
    val state = hubPilot(ctx)
    return allSkillsRow(state?.let { it.private?.skills ?: it.public?.skills }) ?: RowLive()
}

@Composable
internal fun clonesLive(ctx: ScreenContext): RowLive {
    val state = hubPilot(ctx)
    val now = rememberNow(periodMillis = 60_000)
    val clones = rememberOp(state?.private?.op("clones"), ClonesInfo.serializer())
    val synchronizing = (state?.private?.skills ?: state?.public?.skills).levelOf(INFOMORPH_SYNCHRONIZING)
    return clonesRow(clones, synchronizing, now) ?: RowLive()
}

@Composable
internal fun walletLive(ctx: ScreenContext): RowLive {
    val state = hubPilot(ctx)
    val wing = LocalAppContainer.current?.wing?.wing?.collectAsStateWithLifecycle()?.value.orEmpty()
    val own = state?.private?.op("wallet")?.takeIf { it.permission != false }?.value as? JsonPrimitive
    // What the pilot shares with the wing stands in when their own snapshot has no balance (as the ISK widget does).
    val balance = own?.doubleOrNull ?: ctx.pilot?.let { p -> wing.firstOrNull { it.characterId == p.id }?.wallet }
    return walletRow(balance) ?: RowLive()
}

@Composable
internal fun ordersLive(ctx: ScreenContext): RowLive =
    ordersRow(rememberOp(hubPilot(ctx)?.private?.op("orders"), ListSerializer(OrderEntry.serializer()))) ?: RowLive()

@Composable
internal fun contractsLive(ctx: ScreenContext): RowLive =
    contractsRow(rememberOp(hubPilot(ctx)?.private?.op("contracts"), ListSerializer(ContractEntry.serializer()))) ?: RowLive()

/** The jobs screen lists the whole wing's jobs, so its row counts them all: each pilot's own snapshot, else what they share. */
@Composable
internal fun jobsLive(@Suppress("UNUSED_PARAMETER") ctx: ScreenContext): RowLive {
    val c = LocalAppContainer.current ?: return RowLive()
    val pilots = c.pilots.pilots.collectAsStateWithLifecycle().value
    val wing = c.wing.wing.collectAsStateWithLifecycle().value
    val now = rememberNow(periodMillis = 60_000)
    val jobs = remember(pilots, wing) {
        val lists = Pilot.entries.mapNotNull { p -> jobsOf(pilots.firstOrNull { it.pilot == p }, wing.firstOrNull { it.characterId == p.id }) }
        if (lists.isEmpty()) null else lists.flatten()
    }
    return jobsRow(jobs, now) ?: RowLive()
}

@Composable
internal fun mailLive(ctx: ScreenContext): RowLive {
    val op = hubPilot(ctx)?.private?.op("mail")
    val box = remember(op) { op.readableObject()?.let(::parseMailBox) }
    return mailRow(box) ?: RowLive()
}

@Composable
internal fun calendarLive(ctx: ScreenContext): RowLive {
    val op = hubPilot(ctx)?.private?.op("calendar")
    val book = remember(op) { op.readableObject()?.let(::parseCalendar) }
    val now = rememberNow(periodMillis = 60_000)
    return calendarRow(book, now) ?: RowLive()
}

@Composable
internal fun killmailsLive(ctx: ScreenContext): RowLive {
    val op = hubPilot(ctx)?.private?.op("killmails")
    val refs = remember(op) { op.readableObject()?.let(::parseKillmailRefs) }
    val now = rememberNow(periodMillis = 60_000)
    return killmailsRow(refs, now) ?: RowLive()
}

// ---- What each row says (pure) ----

/**
 * Skill queue: "Training Mechanics IV" and the time left ("2d 4h"); "Training · level IV" until the skill's name is
 * known. An idle queue says so in the warn tone. Null when no queue has loaded.
 */
fun skillQueueRow(queue: List<SkillQueueItem>?, names: Map<Long, String>, now: Long): RowLive? {
    queue ?: return null
    val q = QueueState.of(queue, now)
    val t = q.training
    if (t?.finish == null) {
        val supporting = if (q.entries.isEmpty()) "Nothing training, the queue is empty" else "Queue paused · ${plural(q.entries.size, "skill")} waiting"
        return RowLive(supporting, "Idle", Tone.Warn, "Not training")
    }
    val left = t.finish - now
    val skill = names[t.skillId]?.trim()?.takeIf { it.isNotEmpty() }
    val supporting = if (skill != null) "Training $skill ${levelLabel(t.level)}" else trainingLabel(null, t.level)
    return RowLive(supporting, duration(left / 1000.0), Tone.Neutral, "${spokenDuration(left)} left")
}

/** All skills: the total skill points ("18.4M SP") and how many skills are trained, with any unallocated points. */
fun allSkillsRow(skills: Skills?): RowLive? {
    skills ?: return null
    val sp = skills.totalSp.takeIf { it > 0 } ?: return null
    val supporting = listOfNotNull(
        skills.skills.size.takeIf { it > 0 }?.let { "${plural(it, "skill")} trained" },
        skills.unallocatedSp.takeIf { it > 0 }?.let { "${iskShort(it.toDouble())} SP unallocated" },
    ).joinToString(" · ").ifEmpty { null }
    return RowLive(supporting, "${iskShort(sp.toDouble())} SP", Tone.Neutral, "${spokenCompact(sp.toDouble())} skill points")
}

/** Clones: how many jump clones, and "Jump ready" (ok) or "Jump in 5h 12m" until the cooldown ends. */
fun clonesRow(clones: ClonesInfo?, synchronizing: Int, now: Long): RowLive? {
    clones ?: return null
    val count = clones.jumpClones.size
    if (count == 0) return RowLive(supporting = "No jump clones")
    val left = cloneJumpReadyAt(clones.lastCloneJumpDate, synchronizing)?.minus(now)
    val supporting = plural(count, "jump clone")
    if (left == null || left <= 0) return RowLive(supporting, "Jump ready", Tone.Ok, "Clone jump ready")
    // Minutes rounded up, as the clones screen's cooldown line (cloneCooldownText) counts them.
    val up = (left + 59_999) / 60_000 * 60_000
    return RowLive(supporting, "Jump in ${duration(up / 1000.0)}", Tone.Neutral, "Clone jump in ${spokenDuration(up)}")
}

/** Wallet: the balance in short form ("1.2B ISK"). */
fun walletRow(balance: Double?): RowLive? {
    val b = balance?.takeIf { it.isFinite() } ?: return null
    return RowLive(value = "${iskShort(b)} ISK", spoken = "${spokenCompact(b)} ISK")
}

/** Market orders: "12 open", split into sell and buy below. ESI lists open orders only. */
fun ordersRow(orders: List<OrderEntry>?): RowLive? {
    orders ?: return null
    if (orders.isEmpty()) return RowLive(supporting = "No open orders")
    val buy = orders.count { it.isBuyOrder }
    val sell = orders.size - buy
    val supporting = listOfNotNull(sell.takeIf { it > 0 }?.let { "$it sell" }, buy.takeIf { it > 0 }?.let { "$it buy" }).joinToString(" · ")
    return RowLive(supporting, "${orders.size} open", Tone.Neutral, plural(orders.size, "open order"))
}

/** The statuses the contracts screen lists as outstanding. */
private val OUTSTANDING = setOf("outstanding", "in_progress")

/** Contracts: "2 outstanding" (as the screen's outstanding list counts them: outstanding or in progress). */
fun contractsRow(contracts: List<ContractEntry>?): RowLive? {
    contracts ?: return null
    val open = contracts.count { it.status in OUTSTANDING }
    if (open == 0) return RowLive(supporting = "No outstanding contracts")
    val couriers = contracts.count { it.status == "in_progress" }
    return RowLive(couriers.takeIf { it > 0 }?.let { "$it in progress" }, "$open outstanding", Tone.Neutral, plural(open, "outstanding contract"))
}

/**
 * Industry jobs, as jobs.js wingJobs reads them: a job is ready when ESI says so or an active job's end has passed.
 * "3 ready" in the ok tone while some wait to be delivered, else the time until the next one ends. Null with no jobs known.
 */
fun jobsRow(jobs: List<IndustryJob>?, now: Long): RowLive? {
    jobs ?: return null
    val listed = jobs.filter { it.status == "active" || it.status == "ready" || it.status == "paused" }
    val ends = listed.associateWith { j -> runCatching { Instant.parse(j.endDate).toEpochMilli() }.getOrNull() }
    val ready = listed.count { it.status == "ready" || (it.status == "active" && ends[it]?.let { e -> e <= now } == true) }
    val running = listed.filter { it.status == "active" && ends[it]?.let { e -> e <= now } != true }
    val paused = listed.count { it.status == "paused" }
    val supporting = listOfNotNull(
        running.size.takeIf { it > 0 }?.let { "$it running" },
        paused.takeIf { it > 0 }?.let { "$it paused" },
    ).joinToString(" · ").ifEmpty { null }
    val next = running.mapNotNull { ends[it] }.minOrNull()
    return when {
        listed.isEmpty() -> RowLive(supporting = "No jobs running")
        ready > 0 -> RowLive(supporting, "$ready ready", Tone.Ok, "${plural(ready, "job")} ready to deliver")
        next != null -> RowLive(supporting, duration((next - now) / 1000.0), Tone.Neutral, "Next job done in ${spokenDuration(next - now)}")
        else -> RowLive(supporting)
    }
}

/** EVE Mail: "4 unread" in the info tone (accent is kept for what is selected), over the headers the Worker kept (as the mail screen counts them). */
fun mailRow(box: MailBox?): RowLive? {
    box ?: return null
    val unread = box.mails.count { !it.read }
    if (unread == 0) return RowLive(supporting = "No unread mail")
    return RowLive(null, "$unread unread", Tone.Info, plural(unread, "unread mail"))
}

/**
 * Calendar: the next event that has not ended, in EVE time as the calendar screen shows it ("Tomorrow 19:00 · Fleet"),
 * and how soon it starts ("in 2h 10m"), "Now" in the ok tone while it runs (as the calendar screen tags it).
 */
fun calendarRow(book: CalendarBook?, now: Long): RowLive? {
    book ?: return null
    val next = upcoming(book, now).firstOrNull { !it.gone } ?: return RowLive(supporting = "No upcoming events")
    val day = dayName(Instant.ofEpochMilli(next.startMillis).atZone(ZoneOffset.UTC).toLocalDate(), now)
    val supporting = "$day ${eveTime(next.startMillis)} · ${next.title.ifBlank { "Event" }}"
    if (next.isLive(now)) return RowLive(supporting, "Now", Tone.Ok, "Happening now")
    // startsIn rounds up to the minute; say the same minute aloud.
    val left = (next.startMillis - now + 59_999) / 60_000 * 60_000
    return RowLive(supporting, startsIn(next, now), Tone.Neutral, "Starts in ${spokenDuration(left)}")
}

/** Killmails: when the newest kill or loss happened ("Last loss 2d ago"). No value: the screen holds the figures. */
fun killmailsRow(refs: List<KillmailRef>?, now: Long): RowLive? {
    refs ?: return null
    val latest = refs.mapNotNull { r -> runCatching { Instant.parse(r.time).toEpochMilli() }.getOrNull()?.let { r to it } }.maxByOrNull { it.second }
        ?: return RowLive(supporting = "No kills or losses yet")
    val (ref, at) = latest
    return RowLive(supporting = "Last ${if (ref.role == KillRole.Loss) "loss" else "kill"} ${ago(at, now)}")
}

// ---- How a value reads aloud ----

/** [duration]'s figure in words for TalkBack: "2 days 4 hours", "5 hours 20 minutes", "40 minutes"; never under a minute. */
fun spokenDuration(millis: Long): String {
    val m = max(1L, floor(millis / 60_000.0 + 0.5).toLong()); val h = m / 60; val d = h / 24
    return when {
        d > 0 -> plural(d.toInt(), "day") + if (h % 24 != 0L) " ${plural((h % 24).toInt(), "hour")}" else ""
        h > 0 -> plural(h.toInt(), "hour") + if (m % 60 != 0L) " ${plural((m % 60).toInt(), "minute")}" else ""
        else -> plural(m.toInt(), "minute")
    }
}

/** [iskShort]'s figure in words: "1.2 billion", "205.4 million", "750 thousand", "999". */
fun spokenCompact(value: Double): String {
    val short = iskShort(value)
    val word = when (short.lastOrNull()) { 'k' -> "thousand"; 'M' -> "million"; 'B' -> "billion"; 'T' -> "trillion"; else -> return short }
    return "${short.dropLast(1)} $word"
}
