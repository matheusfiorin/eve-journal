package com.echelon.eve.plan.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.plan.ChoiceGroup
import com.echelon.eve.plan.CollapsibleSection
import com.echelon.eve.plan.Param
import com.echelon.eve.plan.PlanDetailSheet
import com.echelon.eve.plan.PlannerScaffold
import com.echelon.eve.plan.PlannerScope
import com.echelon.eve.plan.Sys
import com.echelon.eve.plan.startLabel
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.motion.ScanSweep
import com.echelon.eve.ui.motion.rememberScanSweep
import com.echelon.eve.ui.motion.scanReveal
import com.echelon.eve.ui.motion.scanSweep
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SecurityBadge
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.format.plural
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Spacing
import kotlinx.serialization.Serializable

// The bridge's explore.rank and explore.shortcuts answers (android/js/plan/explore.js).

@Serializable
data class ExploreRow(
    val system: Sys, val jumps: Int, val traffic: Long, val kills: Double, val quiet: Double, val safe: Double,
    val deadEnd: Boolean = false, val visited: Long? = null, val pirates: String = "", val score: Int, val band: String = "hi",
)

@Serializable data class ExploreLoop(val stops: List<Sys>, val route: List<Long>, val jumps: Int, val survival: Double, val minutes: Int)
@Serializable data class Explorer(val ship: String, val race: String, val typeId: Long, val level: Int? = null)
@Serializable data class TrainStep(val key: String, val from: Int, val level: Int, val why: String, val name: String)

@Serializable
data class ExploreResult(
    val start: Sys? = null, val safe: Boolean = true, val rows: List<ExploreRow> = emptyList(), val loop: ExploreLoop? = null,
    val explorer: Explorer? = null, val train: List<TrainStep> = emptyList(), val visited: Int = 0, val trafficHours: Double = 0.0, val error: String? = null,
)

@Serializable data class Shortcut(val hub: String, val system: Sys, val jumps: Int, val size: String? = null, val hours: Double? = null, val signature: String? = null, val lowsec: Boolean = false)

/** The settings the web's Explore toolbar has. */
data class ExploreSettings(
    val from: Long = 30000142,
    val maxJumps: Int = 10,
    val bands: Set<String> = setOf("hi"),
    val tolerance: String = "normal",
    val loop: Int = 5,
)

data class ExploreUi(
    val pilot: Pilot,
    val settings: ExploreSettings,
    /** Start systems on offer: the pilot's location first, then the trade hubs. */
    val starts: List<Pair<Long, String>>,
    val result: ExploreResult? = null,
    val loading: Boolean = false,
    val problem: String? = null,
    val shortcuts: List<Shortcut>? = null,
    val shortcutsProblem: String? = null,
    val regionName: (Long) -> String = { "" },
    /** Which row is open (system id). */
    val open: Long? = null,
    /** "Autopilot set: 9 waypoints" and the like. */
    val sent: String? = null,
)

class ExploreActions(
    val settings: (ExploreSettings) -> Unit = {},
    val open: (Long?) -> Unit = {},
    val mark: (Long) -> Unit = {},
    val sendLoop: () -> Unit = {},
    val sendTo: (Long) -> Unit = {},
    val retry: () -> Unit = {},
    /** Sends tonight's loop to the wingmate through the wing room. */
    val share: () -> Unit = {},
)

private val ROMAN = listOf("0", "I", "II", "III", "IV", "V")

private val BANDS = listOf("hi" to "High-sec", "low" to "Low-sec", "null" to "Null-sec")

/** The Space pill: the bands picked, in their usual order ("High-sec + low-sec"), or "No space". */
internal fun bandsLabel(bands: Set<String>): String {
    val picked = BANDS.filter { it.first in bands }.map { it.second }
    return if (picked.isEmpty()) "No space" else picked.first() + picked.drop(1).joinToString("") { " + ${it.lowercase()}" }
}

/**
 * Explore as a planner: where from, how far and which space on the bar (risk and loop length in Adjust), then
 * tonight's loop, the systems to scan, and the explorer and wormhole shortcuts folded away. A system's details open
 * in a sheet.
 */
@Composable
fun ExploreScreen(ui: ExploreUi, now: Long, actions: ExploreActions, canSend: Boolean, modifier: Modifier = Modifier, scroll: Boolean = true) {
    val s = ui.settings
    val r = ui.result
    val home = ui.starts.firstOrNull()?.first ?: s.from
    // The ranking resolves like a probe scan when the first results arrive; a changed setting doesn't replay it.
    val sweep = rememberScanSweep(r?.let { true })
    val openRow = r?.rows?.firstOrNull { it.system.id == ui.open }
    // Captured, so the null check smart-casts inside the item lambdas.
    val problem = ui.problem
    PlannerScaffold(
        params = listOf(
            Param("From", startLabel(ui.starts, s.from), changed = s.from != home),
            Param("Within", "${s.maxJumps} jumps", changed = s.maxJumps != ExploreSettings().maxJumps),
            Param("Space", bandsLabel(s.bands), changed = s.bands != ExploreSettings().bands),
        ),
        modifier = modifier,
        scroll = scroll,
        adjustTitle = "Explore settings",
        adjustChanged = listOf(s.tolerance != ExploreSettings().tolerance, s.loop != ExploreSettings().loop).count { it },
        onReset = { actions.settings(ExploreSettings(from = home)) },
        busy = ui.loading,
        adjust = { ExploreControls(ui, actions) },
        sheets = { if (r != null && openRow != null) SystemDetail(openRow, ui, now, actions, canSend) },
    ) {
        when {
            s.bands.isEmpty() -> item("state") {
                EmptyState("High-sec is the safe place to start.", title = "Pick at least one security band", icon = EchelonIcons.Search,
                    action = { SecondaryButton("Use high-sec", { actions.settings(s.copy(bands = setOf("hi"))) }) })
            }
            problem != null -> item("state") { ErrorState("Couldn’t rank systems", problem, action = { SecondaryButton("Try again", actions.retry) }) }
            r == null -> item("state") { SkeletonRows(rows = 5, label = "Reading traffic across New Eden…") }
            else -> results(ui, r, now, actions, canSend, sweep)
        }
    }
}

/** The settings the web's Explore toolbar has: where from, how far, which space, how careful, how many stops. */
@Composable
internal fun ExploreControls(ui: ExploreUi, actions: ExploreActions) {
    val s = ui.settings
    ChoiceGroup("From") { ui.starts.forEach { (id, label) -> ChoiceChip(label, selected = id == s.from, onClick = { actions.settings(s.copy(from = id)) }) } }
    ChoiceGroup("Within") { listOf(5, 10, 15, 20).forEach { j -> ChoiceChip("$j jumps", selected = j == s.maxJumps, onClick = { actions.settings(s.copy(maxJumps = j)) }) } }
    ChoiceGroup("Space") {
        BANDS.forEach { (k, label) ->
            ChoiceChip(label, selected = k in s.bands, onClick = { actions.settings(s.copy(bands = if (k in s.bands) s.bands - k else s.bands + k)) }, role = Role.Checkbox)
        }
    }
    ChoiceGroup("Risk") {
        listOf("careful" to "Careful", "normal" to "Normal", "bold" to "Bold").forEach { (k, label) -> ChoiceChip(label, selected = k == s.tolerance, onClick = { actions.settings(s.copy(tolerance = k)) }) }
    }
    ChoiceGroup("Loop stops") { listOf(3, 5, 8).forEach { n -> ChoiceChip("$n systems", selected = n == s.loop, onClick = { actions.settings(s.copy(loop = n)) }) } }
}

private fun PlannerScope.results(ui: ExploreUi, r: ExploreResult, now: Long, actions: ExploreActions, canSend: Boolean, sweep: ScanSweep) {
    val start = r.start?.name ?: "you"
    item("verdict") { Verdict(ui, r, actions, canSend) }
    item("scan-header") {
        SectionHeader("Where to scan", subtitle = buildString {
            append("${plural(r.rows.size, "system")} within ${ui.settings.maxJumps} jumps of $start")
            if (r.visited > 0) append(" · ${plural(r.visited, "recent visit")} pushed down")
        })
    }
    if (r.rows.isEmpty()) item("scan") {
        EmptyState("Widen the range or add a security band.", title = "No systems match", icon = EchelonIcons.Search,
            action = if (ui.settings.maxJumps < 20) ({ SecondaryButton("Search 20 jumps", { actions.settings(ui.settings.copy(maxJumps = 20)) }) }) else null)
    }
    else item("scan") {
        // Each system appears as the scan beam passes it.
        EchelonCard(Modifier.scanSweep(sweep), padding = false) {
            r.rows.forEachIndexed { i, row ->
                Column(Modifier.scanReveal(sweep, ScanSweep.listAt(i, r.rows.size))) {
                    if (i > 0) Hairline()
                    SystemRow(row, ui, now, open = ui.open == row.system.id, actions)
                }
            }
        }
    }
    item("note") {
        Text("The loop takes the best systems in the order with the fewest jumps, back to $start: about 1 min a jump and ~12 min scanning a system. " +
            "EVE doesn’t publish signature counts, so quiet means least travelled: fewer ships through a system means fewer explorers clearing its sites. Traffic covers ${trafficSpan(r.trafficHours)}.",
            style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted)
    }
    r.explorer?.let { e -> item("explorer") { CollapsibleSection("Your explorer") { ExplorerCard(e, r.train) } } }
    item("shortcuts") { CollapsibleSection("Wormhole shortcuts", count = ui.shortcuts?.size) { Shortcuts(ui) } }
}

/** Tonight's loop: the stops in order, its size and risk, and the two things to do with it. */
@Composable
private fun Verdict(ui: ExploreUi, r: ExploreResult, actions: ExploreActions, canSend: Boolean) {
    val c = Echelon.colors
    val loop = r.loop
    PrimaryPanel(Modifier.fillMaxWidth(), compact = true) {
        Text("Tonight’s loop", style = Echelon.type.overline, color = c.textMuted)
        if (loop == null) Text("Nothing to loop through with these settings. Widen the range or add a security band.", style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
        else {
            Text(loop.stops.joinToString(" → ") { it.name }, style = Echelon.type.screenTitle, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${plural(loop.stops.size, "system")} · ${plural(loop.jumps, "jump")} · ~${loop.minutes} min", style = Echelon.type.num, color = c.text)
            val (word, tone) = riskWord(loop.survival)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Tag(word, tone = tone)
                Text("Arrive safely ${pct(loop.survival)}", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            }
            if (canSend) Row(Modifier.fillMaxWidth().padding(top = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Layout.itemGap)) {
                PrimaryButton("Send to autopilot", actions.sendLoop, Modifier.weight(1f))
                SecondaryButton("Share", actions.share)
            }
            else SecondaryButton("Share with ${ui.pilot.wingmate.displayName}", actions.share, Modifier.fillMaxWidth().padding(top = Spacing.xs))
            ui.sent?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
        }
    }
}

@Composable
private fun ExplorerCard(e: Explorer, train: List<TrainStep>) {
    val c = Echelon.colors
    EchelonCard {
        Text(e.ship, style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(when (e.level) { null -> "Connect to match your skills"; 0 -> "Train ${e.race} Frigate I to fly it"; else -> "${e.race} Frigate ${ROMAN.getOrElse(e.level) { "${e.level}" }}" },
            style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        Text("Fit a Core Probe Launcher, a Relic Analyzer and a Data Analyzer; add a Scan Rangefinding Array if CPU allows.", style = MaterialTheme.typography.bodySmall, color = c.textMuted, modifier = Modifier.padding(top = Spacing.xs))
        if (train.isNotEmpty()) {
            Text("Train next", style = Echelon.type.label, color = c.textMuted, modifier = Modifier.padding(top = Spacing.sm))
            train.forEach { t ->
                KeyValueRow("${t.name} ${ROMAN.getOrElse(t.level) { "${t.level}" }}", if (t.from > 0) "from ${ROMAN.getOrElse(t.from) { "${t.from}" }}" else "new")
                Text(t.why, style = MaterialTheme.typography.bodySmall, color = c.textFaint)
            }
        }
    }
}

/** Wormhole shortcuts (EVE-Scout). */
@Composable
private fun Shortcuts(ui: ExploreUi) {
    val c = Echelon.colors
    Text("Live Thera and Turnur connections from EVE-Scout", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    EchelonCard(padding = ui.shortcuts.isNullOrEmpty()) {
        val list = ui.shortcuts
        when {
            ui.shortcutsProblem != null -> Text("EVE-Scout unavailable: ${ui.shortcutsProblem}", style = MaterialTheme.typography.bodySmall, color = c.warn)
            list == null -> Text("Asking EVE-Scout…", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            list.isEmpty() -> Text("No Thera or Turnur connection within 15 jumps right now.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            else -> list.forEachIndexed { i, sc ->
                if (i > 0) Hairline()
                Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SecurityBadge(sc.system.sec)
                    Column(Modifier.weight(1f)) {
                        Text("${sc.system.name} → ${sc.hub}", style = MaterialTheme.typography.titleSmall, color = c.text)
                        Text(listOfNotNull(plural(sc.jumps, "jump"), if (sc.lowsec) "through low-sec" else null, sc.size?.let { "$it ships" }, sc.hours?.let { "${it.toInt()} h left" }, sc.signature?.let { "sig $it" }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = if (sc.lowsec) c.warn else c.textMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemRow(row: ExploreRow, ui: ExploreUi, now: Long, open: Boolean, actions: ExploreActions) {
    val c = Echelon.colors
    ListRow(
        title = row.system.name,
        supporting = "${ui.regionName(row.system.region)} · ${if (row.jumps > 0) plural(row.jumps, "jump") else "here"} · ${"%,d".format(row.traffic)} jumps a day",
        meta = listOfNotNull(if (row.deadEnd) "Dead end" else null, row.visited?.let { "Visited ${agoShort(it, now)}" }, if (row.kills >= 1) plural(Math.round(row.kills).toInt(), "kill") else null).joinToString(" · ").ifEmpty { null },
        leading = { SecurityBadge(row.system.sec) },
        trailing = { Text("${row.score}", style = Echelon.type.num, color = if (row.score >= 50) c.ok else c.text) },
        onClick = { actions.open(if (open) null else row.system.id) },
    )
}

/** A system's details: rats, kills, how quiet and safe it is, and what to do there. */
@Composable
private fun SystemDetail(row: ExploreRow, ui: ExploreUi, now: Long, actions: ExploreActions, canSend: Boolean) {
    PlanDetailSheet(row.system.name, onDismiss = { actions.open(null) },
        subtitle = listOfNotNull(ui.regionName(row.system.region).ifEmpty { null }, if (row.jumps > 0) plural(row.jumps, "jump") else "here", "score ${row.score}",
            row.visited?.let { "visited ${agoShort(it, now)}" }).joinToString(" · ")) {
        KeyValueRow("Rats", row.pirates)
        KeyValueRow("Ship kills (~24 h)", if (row.kills >= 0.5) "${Math.round(row.kills)}" else "none")
        KeyValueRow("Quiet", pct(row.quiet, 0))
        KeyValueRow("Safe", pct(row.safe, 0))
        KeyValueRow("Traffic", "${"%,d".format(row.traffic)} jumps a day")
        if (row.deadEnd) KeyValueRow("Dead end", "One gate in and out")
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            LinkButton(if (row.visited != null) "Scanned again" else "Mark scanned", { actions.mark(row.system.id) })
            if (canSend && row.jumps > 0) LinkButton("Set autopilot here", { actions.sendTo(row.system.id) }, tone = Tone.Neutral)
        }
    }
}

internal fun riskWord(survival: Double): Pair<String, Tone> = when {
    survival >= 0.99 -> "Quiet" to Tone.Ok
    survival >= 0.95 -> "Some traffic" to Tone.Warn
    else -> "Hot" to Tone.Danger
}

internal fun pct(x: Double, decimals: Int = 1): String = if (decimals == 0) "${Math.round(x * 100)}%" else "${Math.round(x * 1000) / 10.0}%"

internal fun trafficSpan(hours: Double): String = when { hours >= 24 -> "the last day"; hours >= 1 -> "${Math.round(hours)} hours of history"; else -> "the last hour (history is still building)" }

internal fun agoShort(at: Long, now: Long): String { val h = (now - at) / 3_600_000.0; return if (h < 1) "under an hour ago" else if (h < 48) "${Math.round(h)} h ago" else "${Math.round(h / 24)} days ago" }
