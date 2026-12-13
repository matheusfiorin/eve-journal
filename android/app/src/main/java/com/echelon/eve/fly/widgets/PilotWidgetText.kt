package com.echelon.eve.fly.widgets

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.SkillQueueItem
import com.echelon.eve.fly.skills.QueueState
import com.echelon.eve.ui.format.ago
import com.echelon.eve.ui.format.duration
import com.echelon.eve.ui.format.iskShort

// What the pilot widgets on the home screen say (Evanova port, spec 3.14), worked out from plain data so
// PilotWidgetTextTest pins it. PilotWidgets.read fills [WidgetPilot] from the app's state; the providers only draw.

/** What the widgets know of one pilot. A null field is not known (not synced, not shared, or not granted). */
data class WidgetPilot(
    val pilot: Pilot,
    /** The skill queue: the pilot's own snapshot, else the public one every pilot shares; null when neither has loaded. */
    val queue: List<SkillQueueItem>? = null,
    /** Skill and type names known so far, by id. */
    val names: Map<Long, String> = emptyMap(),
    /** The wallet balance in ISK: the pilot's own snapshot, else what they share with the wing. */
    val wallet: Double? = null,
    /** True when the pilot has not granted the wallet scope (they Reconnect to fix it). */
    val walletDenied: Boolean = false,
    /** The ship's type name ("Venture") and the name the pilot gave it. */
    val shipType: String? = null,
    val shipName: String? = null,
    /** Where the pilot was last synced: the system's name, its security, and whether docked. */
    val system: String? = null,
    val sec: Double? = null,
    val docked: Boolean? = null,
    /** When the Worker last synced this pilot (epoch ms). */
    val syncedAt: Long? = null,
)

private val ROMAN = listOf("0", "I", "II", "III", "IV", "V")

fun levelLabel(level: Int): String = ROMAN.getOrElse(level) { "$level" }

/** A day in milliseconds: under it a widget counts down with a ticking clock, over it it reads "2d 4h". */
const val WIDGET_DAY = 86_400_000L

/**
 * The skill training widget: [skill] as one line ("Mechanics IV", for the summary), and split for the skill widget into
 * [name] and [level] ("level IV"). Then the time left ([countdownTo] when the end is under a day away, for a ticking
 * clock, else [left] as "2d 4h"), [detail] (the rest of the queue while training, else why nothing trains) and
 * [progress], how far the skill has come (0..1) when its start is known.
 */
data class SkillWidgetText(
    val skill: String,
    val left: String,
    val countdownTo: Long?,
    val detail: String,
    val training: Boolean,
    val name: String = skill,
    val level: String = "",
    val progress: Float? = null,
)

fun skillWidgetText(p: WidgetPilot?, now: Long): SkillWidgetText {
    if (p == null) return SkillWidgetText("No pilot flying", "", null, "Open Echelon and choose who is flying", false)
    val who = p.pilot.displayName
    val queue = p.queue ?: return SkillWidgetText("Not synced yet", "", null, "$who · open Echelon to sync", false)
    val q = QueueState.of(queue, now)
    val t = q.training
    if (t?.finish == null) {
        val why = if (q.entries.isNotEmpty()) "the queue is paused" else "add skills in EVE"
        return SkillWidgetText("Nothing training", "", null, "$who · $why", false)
    }
    val ms = t.finish - now
    val ends = q.ends
    // The skill training now is one of the entries; the rest are queued behind it.
    val queued = q.entries.size - 1
    val detail = when {
        queued <= 0 -> "last skill in the queue"
        ends != null && ends > t.finish -> "$queued queued · ends in ${duration((ends - now) / 1000.0)}"
        else -> "$queued queued"
    }
    val skillName = p.names[t.skillId]?.trim()?.takeIf { it.isNotEmpty() }
    return SkillWidgetText(
        trainingLabel(skillName, t.level), duration(ms / 1000.0), if (ms < WIDGET_DAY) t.finish else null, detail, true,
        name = skillName ?: "Training", level = "level ${levelLabel(t.level)}", progress = progressOf(t.start, t.finish, now),
    )
}

/** The scale of the widgets' 2dp progress lines (android:max in their layouts). */
const val WIDGET_PROGRESS_MAX = 1000

/** How far [now] is from [start] to [end], 0..1; null when the span is unknown or empty. */
fun progressOf(start: Long?, end: Long?, now: Long): Float? {
    if (start == null || end == null || end <= start) return null
    return ((now - start).toDouble() / (end - start)).coerceIn(0.0, 1.0).toFloat()
}

/**
 * The skill line: "Mechanics IV". Until the skill's name is known (no network yet, ESI down) it says what is happening
 * instead of showing the type id: "Training · level IV".
 */
fun trainingLabel(skill: String?, level: Int): String =
    skill?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it ${levelLabel(level)}" } ?: "Training · level ${levelLabel(level)}"

/** When the skill widget's text next changes by itself: the switch to a ticking clock, or the end of the skill. */
fun skillWidgetNextChange(p: WidgetPilot?, now: Long): Long? {
    val finish = p?.queue?.let { QueueState.of(it, now).training?.finish } ?: return null
    return listOf(finish - WIDGET_DAY, finish).firstOrNull { it > now }
}

/**
 * The ISK widget: the balance in short form ("1.3B") and its [unit] (empty when there is no figure), whose wallet it
 * is ([who]), and [detail] under it: when it was last synced, or why there is no figure.
 */
data class IskWidgetText(val amount: String, val unit: String, val who: String, val detail: String)

fun iskWidgetText(p: WidgetPilot?, now: Long): IskWidgetText {
    if (p == null) return IskWidgetText("—", "", "No pilot flying", "Open Echelon and choose who is flying")
    val who = p.pilot.displayName
    return when {
        p.wallet != null -> IskWidgetText(iskShort(p.wallet), "ISK", who, p.syncedAt?.let { "updated ${ago(it, now)}" } ?: "")
        p.walletDenied -> IskWidgetText("—", "", who, "wallet not shared")
        else -> IskWidgetText("—", "", who, "not synced yet")
    }
}

/**
 * The pilot summary widget: name and when it was synced, then the values of its four rows (each row says what it is, so
 * the values carry no label): [place] with the system's [sec] shown apart as EVE's coloured block, [ship], the skill
 * line (as the skill widget) and [isk].
 */
data class SummaryWidgetText(val name: String, val synced: String, val skill: SkillWidgetText, val isk: String, val ship: String, val place: String, val sec: Double? = null)

fun summaryWidgetText(p: WidgetPilot?, now: Long): SummaryWidgetText {
    val skill = skillWidgetText(p, now)
    if (p == null) return SummaryWidgetText("No pilot flying", "", skill, "", "", "Open Echelon and choose who is flying")
    val isk = p.wallet?.let { "${iskShort(it)} ISK" } ?: if (p.walletDenied) "Not shared" else "Not synced yet"
    val place = placeValue(p.system, p.docked)
    return SummaryWidgetText(
        p.pilot.displayName, p.syncedAt?.let { "synced ${ago(it, now)}" } ?: "", skill, isk,
        shipValue(p.shipType, p.shipName) ?: "Not shared", place ?: "Not shared", p.sec?.takeIf { place != null },
    )
}

/**
 * The ship row's value: "Venture “Gas runner”", the type alone when the pilot never renamed it ("Venture"), the name
 * alone until the type's name is known ("“gisso”"); null when neither is known.
 */
fun shipValue(type: String?, name: String?): String? {
    val t = type?.trim()?.takeIf { it.isNotEmpty() }
    val named = name?.trim()?.takeIf { it.isNotEmpty() && it != t }?.let { "“$it”" }
    return listOfNotNull(t, named).joinToString(" ").ifEmpty { null }
}

/** The location row's value beside the security block: "Gicodel · Docked", "Tama · In space"; null when not known. */
fun placeValue(system: String?, docked: Boolean?): String? {
    system ?: return null
    return listOfNotNull(system, docked?.let { if (it) "Docked" else "In space" }).joinToString(" · ")
}
