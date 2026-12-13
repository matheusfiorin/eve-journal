package com.echelon.eve.plan.planets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.echelon.eve.corp.deepLinkFocus
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EchelonPage
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.PageSection
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.components.ProgressBar
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SecurityBadge
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.rememberNow
import com.echelon.eve.ui.format.duration
import com.echelon.eve.ui.format.formatDate
import com.echelon.eve.ui.format.plural
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Spacing
import java.text.NumberFormat
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToLong

// Plan › Planets (ui/screens/planets.js): a summary, a search and an "attention" filter, then one section per pilot. A
// colony is one row that opens to its extractors, storage and the time it was last viewed in game; rows that need
// attention start open. Stateless: PlanetsRoute feeds it, the screenshot tests pass fixed state.

/** System names and security (the market's gate map) and type names (ESI), as the screen shows them. */
data class PlanetsNames(val systems: Map<Long, Pair<String, Double>> = emptyMap(), val types: Map<Long, String> = emptyMap()) {
    fun system(id: Long?) = id?.let { systems[it]?.first ?: types[it] } ?: "Unknown system"
    fun sec(id: Long?) = id?.let { systems[it]?.second }
    fun type(id: Long) = types[id] ?: "Type $id"
}

/** What the screen shows: [data] null while loading, or with [problem] when it could not be built. */
data class PlanetsUi(
    val data: PlanetsData? = null,
    val problem: String? = null,
    val query: String = "",
    val attentionOnly: Boolean = false,
    /** Rows the pilot opened or closed; the rest follow [startsOpen]. */
    val toggled: Map<Long, Boolean> = emptyMap(),
    /** The colony a deep link names (Plan/planets/<id>): it starts open, scrolls into view and lights up. */
    val focus: Long? = null,
)

class PlanetsActions(
    val query: (String) -> Unit = {},
    val attention: (Boolean) -> Unit = {},
    val toggle: (Long, Boolean) -> Unit = { _, _ -> },
    val retry: () -> Unit = {},
)

/**
 * An extractor's state at [now]: the bridge works it out when the screen loads, but the clock keeps going, so one that
 * runs out (or comes within a day) while the screen is open moves on without waiting for the next sync.
 */
fun Extractor.stateAt(now: Long): ExtractorState = when {
    end == null -> state
    end <= now -> ExtractorState.Expired
    end - now <= EXTRACTOR_SOON_MS -> ExtractorState.Soon
    else -> ExtractorState.Ok
}

/** The colony's most urgent extractor state at [now], null without extractors (as colonies.js worst). */
fun Colony.worstAt(now: Long): ExtractorState? = if (ext.isEmpty()) worst else ext.map { it.stateAt(now) }.minByOrNull { it.ordinal }

/** An extractor stopped or stopping within a day: the colony needs a visit. */
fun Colony.needsAttention(now: Long) = worstAt(now).let { it == ExtractorState.Expired || it == ExtractorState.Soon }

/** A colony that needs attention, or the one a deep link names, starts open. */
fun startsOpen(c: Colony, focus: Long?, now: Long) = c.needsAttention(now) || c.id == focus

/** The summary at [now] (PlanetsData.summary, with the clock moved on). */
fun PlanetsData.summaryAt(now: Long) = all.map { it.worstAt(now) }.let { w -> PlanetsSummary(w.size, w.count { it == ExtractorState.Expired }, w.count { it == ExtractorState.Soon }) }

/** The web's search: planet type, system and extractor products, case-insensitive; [attentionOnly] keeps expired and expiring. */
fun filterColonies(colonies: List<Colony>, query: String, attentionOnly: Boolean, names: PlanetsNames, now: Long): List<Colony> {
    val q = query.trim().lowercase()
    return colonies.filter { c ->
        (!attentionOnly || c.needsAttention(now)) &&
            (q.isEmpty() || "${c.name} ${names.system(c.system)} ${c.ext.joinToString(" ") { names.type(it.product) }}".lowercase().contains(q))
    }
}

private fun count(n: Number) = NumberFormat.getNumberInstance(Locale.US).format(n)

/** "just now" under 90 seconds, else "5h 20m ago" (the web's ago()). */
fun planetsAgo(at: Long, now: Long): String = ((now - at) / 1000.0).coerceAtLeast(0.0).let { s -> if (s < 90) "just now" else "${duration(s)} ago" }

/** An extractor's state in words and its tone, as the web's tags read. */
fun extractorWord(x: Extractor, now: Long): Pair<String, Tone> = when {
    x.end == null -> "No expiry known" to Tone.Neutral
    x.end <= now -> "Expired ${planetsAgo(x.end, now)}" to Tone.Danger
    x.stateAt(now) == ExtractorState.Soon -> "Expires in ${duration((x.end - now) / 1000.0)}" to Tone.Warn
    else -> "Expires in ${duration((x.end - now) / 1000.0)}" to Tone.Neutral
}

/** "9 pins · 2 factories · 4 links", or "Details still loading" before the Worker has read the pins. */
fun colonyFacts(c: Colony): String = if (c.pending) "Details still loading" else listOfNotNull(
    plural(c.pinCount ?: 0, "pin"),
    c.factories.takeIf { it > 0 }?.let { plural(it, "factory", "factories") },
    c.links?.let { plural(it, "link") },
).joinToString(" · ")

@Composable
fun PlanetsScreen(state: PlanetsUi, names: PlanetsNames, actions: PlanetsActions, modifier: Modifier = Modifier, scroll: Boolean = true, now: Long? = null) {
    val t = rememberNow(now, periodMillis = 60_000)
    val data = state.data
    EchelonPage(modifier, scroll) {
        when {
            data == null && state.problem != null -> PageSection {
                ErrorState("Planets did not load", state.problem, action = { SecondaryButton("Retry", actions.retry) })
            }
            data == null -> PageSection { SkeletonRows(rows = 5, label = "Loading colonies…") }
            else -> {
                state.problem?.let { p -> PageSection { ErrorState("Planets did not refresh", p, tone = Tone.Warn, action = { SecondaryButton("Retry", actions.retry) }) } }
                Summary(data.summaryAt(t))
                if (data.all.isNotEmpty()) Controls(state, actions)
                data.pilots.forEach { p -> PilotSection(p, state, names, actions, t) }
            }
        }
    }
}

@Composable
private fun Summary(s: PlanetsSummary) = PageSection {
    PrimaryPanel {
        StatRow {
            StatTile("Colonies", s.colonies.toDouble(), Modifier.weight(1f))
            StatTile("Expired", s.expired.toDouble(), Modifier.weight(1f), note = "an extractor stopped".takeIf { s.expired > 0 }, tone = if (s.expired > 0) Tone.Danger else Tone.Neutral)
            StatTile("Within 24 h", s.soon.toDouble(), Modifier.weight(1f), note = "an extractor stops".takeIf { s.soon > 0 }, tone = if (s.soon > 0) Tone.Warn else Tone.Neutral)
        }
        Text("EVE updates a colony only when you view it in game, so these figures are as of your last visit. Open the colony there to refresh them.",
            style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted)
    }
}

@Composable
private fun Controls(state: PlanetsUi, actions: PlanetsActions) = PageSection {
    val c = Echelon.colors
    OutlinedTextField(state.query, actions.query, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Find a planet, system or product") },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text))
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        ChoiceChip("All", selected = !state.attentionOnly, onClick = { actions.attention(false) })
        ChoiceChip("Needs attention", selected = state.attentionOnly, onClick = { actions.attention(true) })
    }
}

@Composable
private fun PilotSection(p: PilotColonies, state: PlanetsUi, names: PlanetsNames, actions: PlanetsActions, now: Long) {
    val shown = filterColonies(p.colonies, state.query, state.attentionOnly, names, now)
    PageSection("${p.pilot.displayName}’s colonies", count = p.colonies.size.takeIf { it > 0 }) {
        when {
            p.colonies.isEmpty() -> EchelonCard(Modifier.fillMaxWidth(), tone = if (p.note?.contains("Reconnect") == true) Tone.Warn else Tone.Neutral) {
                Text(p.note ?: "No colonies found.", style = MaterialTheme.typography.bodyMedium, color = Echelon.colors.textMuted)
            }
            shown.isEmpty() -> Text("No colonies match this filter.", style = MaterialTheme.typography.bodyMedium, color = Echelon.colors.textMuted)
            else -> EchelonCard(padding = false) {
                shown.forEachIndexed { i, colony ->
                    if (i > 0) Hairline()
                    val open = state.toggled[colony.id] ?: startsOpen(colony, state.focus, now)
                    ColonyRow(colony, open, colony.id == state.focus, names, now) { actions.toggle(colony.id, !open) }
                }
            }
        }
    }
}

@Composable
private fun ColonyRow(colony: Colony, open: Boolean, focused: Boolean, names: PlanetsNames, now: Long, onToggle: () -> Unit) {
    val c = Echelon.colors
    val (badge, tone) = when (colony.worstAt(now)) {
        ExtractorState.Expired -> "Extractor expired" to Tone.Danger
        ExtractorState.Soon -> "Expires within a day" to Tone.Warn
        ExtractorState.Ok -> "Running" to Tone.Ok
        else -> null to Tone.Neutral
    }
    val where = listOfNotNull(names.system(colony.system), colony.level?.let { "Level $it" }).joinToString(" · ")
    val sec = names.sec(colony.system)
    val leading: (@Composable () -> Unit)? = if (sec != null) { { SecurityBadge(sec) } } else null
    val trailing: (@Composable RowScope.() -> Unit)? = if (badge != null) { { Tag(badge, tone = tone) } } else null
    Column(Modifier.deepLinkFocus(focused)) {
        ListRow(
            "${colony.name.ifBlank { "Unknown" }} planet",
            Modifier.semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
            supporting = "$where\n${colonyFacts(colony)}",
            meta = if (colony.hasRates) "About ${count(colony.perHour.roundToLong())} units an hour now" else null,
            leading = leading,
            trailing = trailing,
            onClick = onToggle,
            supportingLines = 2,
        )
        if (open) Column(Modifier.fillMaxWidth().padding(start = Layout.rowPaddingH, end = Layout.rowPaddingH, bottom = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (colony.ext.isEmpty() && !colony.pending) Text("No extractors.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            colony.ext.forEach { x -> ExtractorLine(x, names, now) }
            colony.storage?.let { StorageLine(it) }
            Text(colony.updated?.let { u -> "Last updated in game ${planetsAgo(u, now)}" + if (now - u > 86_400_000L) " (${formatDate(Instant.ofEpochMilli(u).toString())})" else "" } ?: "Last update unknown",
                style = Echelon.type.label, color = c.textFaint)
        }
    }
}

@Composable
private fun ExtractorLine(x: Extractor, names: PlanetsNames, now: Long) {
    val c = Echelon.colors
    val (word, tone) = extractorWord(x, now)
    val rate = x.perHour?.takeIf { it > 0 }?.let { "${count(it.roundToLong())} an hour" } ?: "rate unknown"
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Column(Modifier.weight(1f)) {
            Text(names.type(x.product), style = MaterialTheme.typography.bodyMedium, color = c.text)
            Text("${plural(x.heads, "head")} · $rate", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        Tag(word, tone = tone)
    }
}

@Composable
private fun StorageLine(s: ColonyStorage) {
    val c = Echelon.colors
    val fill = s.fill
    if (fill == null || s.held == null) {
        Text("Storage holds up to ${count(s.cap.roundToLong())} m³.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        return
    }
    val pct = Math.round(fill * 100)
    Column(Modifier.clearAndSetSemantics { contentDescription = "Storage $pct% full, ${count(s.held.roundToLong())} of ${count(s.cap.roundToLong())} cubic metres" },
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        ProgressBar(fill.toFloat().coerceIn(0f, 1f), Modifier.fillMaxWidth(), color = if (fill >= .9) c.warn else c.accent)
        Text("Storage $pct% full (${count(s.held.roundToLong())} of ${count(s.cap.roundToLong())} m³)", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    }
}
