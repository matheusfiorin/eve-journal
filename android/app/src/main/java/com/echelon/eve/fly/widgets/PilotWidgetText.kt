package com.echelon.eve.fly.widgets

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.SkillQueueItem
import com.echelon.eve.fly.skills.QueueState
import com.echelon.eve.ui.format.ago
import com.echelon.eve.ui.format.duration
import com.echelon.eve.ui.format.iskShort
import com.echelon.eve.ui.format.secLabel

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
 * The skill training widget: [skill] on the first line, then the time left ([countdownTo] when the end is under a day
 * away, for a ticking clock, else [left] as "2d 4h") and [detail] (whose queue and how long all of it runs).
 */
data class SkillWidgetText(val skill: String, val left: String, val countdownTo: Long?, val detail: String, val training: Boolean)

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
    val name = trainingLabel(p.names[t.skillId], t.level)
    val ms = t.finish - now
    val ends = q.ends
    val detail = if (ends != null && ends > t.finish) "$who · queue ends in ${duration((ends - now) / 1000.0)}" else "$who · last skill in the queue"
    return SkillWidgetText(name, duration(ms / 1000.0), if (ms < WIDGET_DAY) t.finish else null, detail, true)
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

/** The ISK widget: the balance in short form ("1.3B"), the unit, and whose wallet it is (or why there is none). */
data class IskWidgetText(val amount: String, val detail: String)

fun iskWidgetText(p: WidgetPilot?): IskWidgetText {
    if (p == null) return IskWidgetText("—", "No pilot flying")
    val who = p.pilot.displayName
    return when {
        p.wallet != null -> IskWidgetText(iskShort(p.wallet), "ISK · $who")
        p.walletDenied -> IskWidgetText("—", "$who · wallet not shared")
        else -> IskWidgetText("—", "$who · not synced yet")
    }
}

/** The pilot summary widget: name, the skill line (as the skill widget), the ISK, the ship and where the pilot is. */
data class SummaryWidgetText(val name: String, val synced: String, val skill: SkillWidgetText, val isk: String, val ship: String, val place: String)

fun summaryWidgetText(p: WidgetPilot?, now: Long): SummaryWidgetText {
    val skill = skillWidgetText(p, now)
    if (p == null) return SummaryWidgetText("No pilot flying", "", skill, "", "Open Echelon and choose who is flying", "")
    val isk = p.wallet?.let { "${iskShort(it)} ISK" } ?: if (p.walletDenied) "Wallet not shared" else "ISK not synced yet"
    return SummaryWidgetText(p.pilot.displayName, p.syncedAt?.let { "synced ${ago(it, now)}" } ?: "", skill, isk, shipLabel(p.shipType, p.shipName), placeLabel(p.system, p.sec, p.docked))
}

/**
 * The ship line, labelled so a bare custom name doesn't read as noise: "Ship: Venture “Gas runner”", the type alone when
 * the pilot never renamed it ("Ship: Venture"), the name alone until the type's name is known ("Ship: “gisso”").
 */
fun shipLabel(type: String?, name: String?): String {
    val t = type?.trim()?.takeIf { it.isNotEmpty() }
    val named = name?.trim()?.takeIf { it.isNotEmpty() && it != t }?.let { "“$it”" }
    return listOfNotNull(t, named).joinToString(" ").ifEmpty { null }?.let { "Ship: $it" } ?: "Ship not shared"
}

/** Where the pilot is, as the cockpit says it, short: "Gicodel (0.9) · Docked", "Tama (0.3) · In space". */
fun placeLabel(system: String?, sec: Double?, docked: Boolean?): String {
    system ?: return "Location not shared"
    return listOfNotNull(sec?.let { "$system (${secLabel(it)})" } ?: system, docked?.let { if (it) "Docked" else "In space" }).joinToString(" · ")
}
