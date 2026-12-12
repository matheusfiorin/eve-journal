package com.echelon.eve.plan.crew

import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.nav.Destination
import com.echelon.eve.ui.format.Kind
import com.echelon.eve.ui.format.format
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlin.math.roundToInt

// crew.plan's answer (android/js/plan/crew.js), as the Crew screen reads it. Fields the screen does not show yet
// (milestones, the layout) are left out; EchelonJson ignores them.

/** A screen of the app as the adapter names it: "Plan"/"Fly", a key and an optional argument ("ship=17480", "605"). */
@Serializable data class CrewDest(val destination: String, val key: String, val arg: String? = null)

/** One part of an activity's score (Skills, Ships, Materials, Wallet, Right now): 0–1 and the site's note. */
@Serializable data class CrewPart(val key: String, val label: String, val value: Double = 0.0, val note: String = "")

/** What one pilot (or the wing, `pilot` "wing") brings to an activity; [finish] is when a skill in training ends. */
@Serializable data class CrewBring(val pilot: String, val kind: String, val text: String, val typeId: Long? = null, val finish: String? = null)

/** The next step that makes an activity stronger. [button] is the sheet's second button, null when [plan] is the activity's own screen. */
@Serializable data class CrewStep(val kind: String = "", val pilot: String = "", val label: String = "", val why: String = "", val typeId: Long? = null, val button: String? = null, val plan: CrewDest? = null)

/** One activity's readiness. [tier] is the word, or "" when every activity is in the same tier (the site's sameTier). */
@Serializable data class CrewActivity(
    val key: String,
    val label: String,
    val score: Int = 0,
    val word: String = "",
    val tier: String = "",
    val confidence: String = "full",
    val parts: List<CrewPart> = emptyList(),
    val why: String = "",
    val brings: List<CrewBring> = emptyList(),
    val stronger: CrewStep = CrewStep(),
    val plan: CrewDest? = null,
)

/** One of tonight's top three: [reason] is its two main contributions, else the next step. */
@Serializable data class CrewTonight(val key: String, val label: String, val score: Int = 0, val tier: String = "", val reason: String = "", val plan: CrewDest? = null)

/** The group plan: the sentence, each pilot's role nouns by key, and the flying pilot's own activity ([session]). */
@Serializable data class CrewGroupPlan(val sentence: String = "", val roles: Map<String, List<String>> = emptyMap(), val assign: Map<String, String> = emptyMap(), val session: CrewDest? = null)

/** A holding among the wing's top ten: [owner] is the pilot's name. */
@Serializable data class CrewHolding(val type: Long, val quantity: Long = 0, val value: Double = 0.0, val owner: String = "", val plan: CrewDest? = null)
@Serializable data class CrewHoldingGroup(val cat: String, val rows: List<CrewHolding> = emptyList())
/** A pilot's share of the totals; [worth] is null when neither their wallet nor their assets are known. */
@Serializable data class CrewPilotWorth(val name: String, val title: String? = null, val worth: Double? = null, val sp: Double? = null)
@Serializable data class CrewWorth(
    val total: Double? = null,
    val sp: Double? = null,
    val missing: List<String> = emptyList(),
    val groups: List<CrewHoldingGroup> = emptyList(),
    val pilots: List<CrewPilotWorth> = emptyList(),
)

/** A pilot's skill points by role (model.js pilotRoles), largest first; [share] is 0–1. */
@Serializable data class CrewRole(val role: String, val label: String, val sp: Double = 0.0, val share: Double = 0.0)
@Serializable data class CrewPilot(val key: String, val name: String, val id: Long? = null, val title: String? = null, val roles: List<CrewRole>? = null)

/** The whole answer. [ready] is false when no pilot has a skill sheet; [live] when the live picks were priced. */
@Serializable data class CrewPlan(
    val ready: Boolean = false,
    val live: Boolean = false,
    val start: String? = null,
    val partial: String? = null,
    val activities: List<CrewActivity> = emptyList(),
    val tonight: List<CrewTonight> = emptyList(),
    val plan: CrewGroupPlan? = null,
    val worth: CrewWorth = CrewWorth(),
    val pilots: List<CrewPilot> = emptyList(),
) {
    fun activity(key: String?): CrewActivity? = activities.firstOrNull { it.key == key }
    /** A pilot's character id by the adapter's key ("fiofka") or name ("Fiofka"); null for "wing" or an unknown pilot. */
    fun idOf(keyOrName: String): Long? = pilots.firstOrNull { it.key == keyOrName.lowercase() }?.id
}

/** crew.plan's JSON as the screen's model. */
fun crewPlan(json: JsonElement): CrewPlan = EchelonJson.decodeFromJsonElement(CrewPlan.serializer(), json)

/** Where a [CrewDest] opens in the app. */
data class CrewTarget(val destination: Destination, val key: String, val arg: String?)

// The Pilot tab's screens the adapter still names under Fly (the website's tabs): open them at their own route, as
// the Pilot tab's producers must (nav/Routes.kt; "Fly/<key>" stays an alias).
private val PILOT_TAB = setOf("skills", "skillbrowser", "items")

/** The app's screen for [d], or null when the adapter names a destination this app doesn't have. */
fun crewTarget(d: CrewDest?): CrewTarget? {
    if (d == null) return null
    if (d.destination == "Fly" && d.key in PILOT_TAB) return CrewTarget(Destination.Pilot, d.key, d.arg)
    val destination = Destination.entries.firstOrNull { it.name == d.destination } ?: return null
    return CrewTarget(destination, d.key, d.arg)
}

/** The line under Tonight (wing.js renderCrew's #cm-status). [metaAt] is when the market's meta was built (epoch ms). */
fun crewStatus(live: Boolean, metaAt: Long?, now: Long, marketFailed: Boolean = false): String = when {
    live -> "Readiness from live market data, ${if (metaAt != null && metaAt > 0) "${maxOf(1L, ((now - metaAt) / 60_000.0).roundToInt().toLong())} min old" else "just loaded"}"
    marketFailed -> "Readiness from skills, ships and wallets; the live picks didn’t load."
    else -> "Readiness from skills, ships and wallets; live picks load with the market."
}

/** Who the totals leave out, in the site's words (renderSummary); null when everyone counts. [me] is the flying pilot's name. */
fun missingNote(missing: List<String>, me: String?): String? = if (missing.isEmpty()) null else
    "Not counted yet: ${missing.joinToString(", ")}. Wallet and assets appear after connecting with the asset permission${if (missing.any { it != me }) " and wingmate sharing" else ""}."

/** "adds 121.8M ISK and 12,000,000 skill points"; a pilot whose worth isn't known adds skill points only. */
fun addsLine(p: CrewPilotWorth): String {
    val sp = p.sp?.let { "${format(it)} skill points" }
    val isk = p.worth?.let { format(it, Kind.Isk) }
    return when {
        isk != null && sp != null -> "adds $isk and $sp"
        isk != null -> "adds $isk"
        sp != null -> "adds $sp"
        else -> "nothing counted yet"
    }
}

/** The two largest roles with their share: "Industry 68% · Flight 20%"; empty without skill groups. */
fun rolesLegend(roles: List<CrewRole>?): String =
    roles.orEmpty().filter { it.share > 0 }.sortedByDescending { it.share }.take(2).joinToString(" · ") { "${it.label} ${(it.share * 100).roundToInt()}%" }

/** A holding's supporting line: "×200,000 · Fiofka". */
fun ownedLine(h: CrewHolding): String = "×${format(h.quantity.toDouble())} · ${h.owner}"

/** What TalkBack reads for a readiness row: "Mining, readiness 62, Ready, 4 contributors". */
fun readinessDescription(a: CrewActivity): String =
    listOf(a.label, "readiness ${a.score}", a.word, if (a.brings.size == 1) "1 contributor" else "${a.brings.size} contributors").filter { it.isNotEmpty() }.joinToString(", ")

/** The sheet's title, as the site's drawer: "Mining · 62 · Ready". */
fun sheetTitle(a: CrewActivity): String = listOf(a.label, a.score.toString(), a.word).filter { it.isNotEmpty() }.joinToString(" · ")

/** One line of "What we own": a category's header, or a holding under it. */
sealed interface OwnedLine {
    data class Header(val cat: String) : OwnedLine
    data class Item(val holding: CrewHolding) : OwnedLine
}

/** How many holdings "What we own" shows before Show all. */
const val OWNED_SHOWN = 5

/** The holdings to draw, grouped by category: the first [OWNED_SHOWN] unless [all], each group's header before its first row. */
fun ownedLines(groups: List<CrewHoldingGroup>, all: Boolean): List<OwnedLine> {
    var left = if (all) Int.MAX_VALUE else OWNED_SHOWN
    val out = mutableListOf<OwnedLine>()
    for (g in groups) {
        if (left <= 0) break
        val rows = g.rows.take(left)
        if (rows.isEmpty()) continue
        out += OwnedLine.Header(g.cat)
        rows.forEach { out += OwnedLine.Item(it) }
        left -= rows.size
    }
    return out
}

/** How many holdings the groups hold in all (for "Show all"). */
fun ownedCount(groups: List<CrewHoldingGroup>): Int = groups.sumOf { it.rows.size }
