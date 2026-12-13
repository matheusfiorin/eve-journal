package com.echelon.eve.plan.crew

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.api.Problem
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.Dart
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EchelonPage
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.PageSection
import com.echelon.eve.ui.components.PilotBadge
import com.echelon.eve.ui.components.Portrait
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.components.ProgressBar
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.format.Kind
import com.echelon.eve.ui.format.format
import com.echelon.eve.ui.motion.pressScale
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.PilotColors
import com.echelon.eve.ui.theme.Press
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing
import kotlin.math.roundToInt

/**
 * The Crew screen's state. [plan] is crew.plan's answer (null until the first one); [names] names the holdings' types;
 * [status] is the line under Tonight; [problem] says why crew.plan failed and [outage] why the Worker's data is
 * missing; [pricesMissing] when ESI's prices didn't load (every holding then reads 0 ISK); [open] is the activity whose
 * sheet is up; [showAll] lists every holding instead of the first five.
 */
data class CrewUi(
    val plan: CrewPlan? = null,
    val loading: Boolean = false,
    val names: Map<Long, String> = emptyMap(),
    val me: String? = null,
    val status: String? = null,
    val problem: String? = null,
    val outage: Problem? = null,
    val pricesMissing: Boolean = false,
    val open: String? = null,
    val showAll: Boolean = false,
)

/** [go] opens a screen the adapter names (Plan this, Open training, an item); [select] opens or closes an activity's sheet. */
data class CrewActions(
    val go: (CrewDest?) -> Unit = {},
    val select: (String?) -> Unit = {},
    val showAll: () -> Unit = {},
    val retry: () -> Unit = {},
)

private const val EMPTY = "Connect a pilot to map what the wing can do. Skills, ships and assets fill the map in."

/**
 * Plan › Crew: what the wing is readiest for tonight (Tonight), every activity's readiness with a sheet of why
 * (Readiness), and the wing's net worth, holdings and pilots (What the wing owns). Stateless; CrewRoute feeds it.
 */
@Composable
fun CrewScreen(ui: CrewUi, actions: CrewActions, modifier: Modifier = Modifier, scroll: Boolean = true) {
    val plan = ui.plan
    val problem = ui.problem
    val outage = ui.outage
    EchelonPage(modifier, scroll) {
        when {
            plan == null && ui.loading -> {
                PageSection { SkeletonRows(rows = 3, height = 56.dp, label = "Reading the wing…") }
                PageSection("Readiness") { SkeletonRows(rows = 6, label = null) }
                PageSection("What the wing owns") { SkeletonRows(rows = 3, label = null) }
            }
            plan == null && problem != null -> PageSection {
                ErrorState("Crew map unavailable", problem) { SecondaryButton("Try again", actions.retry) }
            }
            plan == null || !plan.ready -> PageSection {
                if (outage != null) ErrorState(if (outage.kind == Problem.Kind.Expired) "Sign-in expired" else "Can’t reach the backend", outage.message,
                    tone = if (outage.kind == Problem.Kind.Expired) Tone.Warn else Tone.Danger) { SecondaryButton("Try again", actions.retry) }
                else EmptyState(EMPTY, title = "No pilot on the map yet", icon = EchelonIcons.Wing)
            }
            else -> {
                PageSection { Tonight(plan, ui.status, actions) }
                PageSection("Readiness") { Readiness(plan, actions) }
                PageSection("What the wing owns") { Owns(plan, ui, actions) }
            }
        }
    }
    val open = plan?.activity(ui.open)
    if (plan != null && open != null) {
        ModalBottomSheet(onDismissRequest = { actions.select(null) }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Echelon.colors.surface1) {
            ActivitySheet(open, plan, actions.go, Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter).padding(bottom = Spacing.xxl))
        }
    }
}

// Section A: the main panel. The top three, the group plan with each pilot's role, and one button for the flying pilot.
@Composable
private fun Tonight(plan: CrewPlan, status: String?, actions: CrewActions) {
    val c = Echelon.colors
    PrimaryPanel(Modifier.fillMaxWidth()) {
        Text("Tonight we’re best at", style = Echelon.type.screenTitle, color = c.text)
        Column {
            plan.tonight.forEachIndexed { i, t ->
                if (i > 0) Hairline()
                TonightRow(t) { actions.go(t.plan) }
            }
        }
        plan.plan?.let { group ->
            Hairline()
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text("Group plan", style = Echelon.type.label, color = c.textFaint)
                Text(group.sentence, style = MaterialTheme.typography.bodyMedium, color = c.text)
            }
            val badges = plan.pilots.mapNotNull { p -> group.roles[p.key]?.takeIf { it.isNotEmpty() }?.let { p to it.joinToString(", ") } }
            // Wraps on a narrow phone: two pilots with roles don't fit one line.
            if (badges.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(Layout.itemGap), verticalArrangement = Arrangement.spacedBy(Layout.itemGap)) {
                badges.forEach { (p, roles) -> PilotBadge("${p.name} · $roles", PilotColors.of(p.name)) }
            }
            group.session?.let { s -> PrimaryButton("Plan this session", { actions.go(s) }, Modifier.fillMaxWidth()) }
        }
    }
    if (status != null) Text(status, style = Echelon.type.label, color = c.textFaint)
}

@Composable
private fun TonightRow(t: CrewTonight, onPlan: () -> Unit) {
    val c = Echelon.colors
    Row(Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).padding(vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(t.label, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1)
                Text(t.score.toString(), style = Echelon.type.num, color = c.text, maxLines = 1)
                if (t.tier.isNotEmpty()) Text(t.tier, style = Echelon.type.label, color = c.textMuted, maxLines = 1)
            }
            Text(t.reason, Modifier.padding(top = Spacing.xxs), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (t.plan != null) LinkButton("Plan this", onPlan)
    }
}

// Section B: one 56 dp row per activity, best first. A tap opens the activity's sheet.
@Composable
private fun Readiness(plan: CrewPlan, actions: CrewActions) {
    val c = Echelon.colors
    plan.partial?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
    val tiers = plan.activities.any { it.tier.isNotEmpty() }
    EchelonCard(padding = false) {
        plan.activities.forEachIndexed { i, a ->
            if (i > 0) Hairline()
            ReadinessRow(a, tiers) { actions.select(a.key) }
        }
    }
}

@Composable
private fun ReadinessRow(a: CrewActivity, tiers: Boolean, onClick: () -> Unit) {
    val c = Echelon.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine)
            .pressScale(interaction, Press.scale)
            .clickable(interaction, ripple(color = c.text), onClickLabel = "Show why", role = Role.Button, onClick = onClick)
            .semantics { contentDescription = readinessDescription(a) }
            .padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically,
    ) {
        // The row reads as one line (readinessDescription); its pieces stay silent.
        Row(Modifier.weight(1f).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            // The tier sits under the label, not in a column of its own, so the meter keeps its width on a 360dp phone.
            Column(Modifier.width(104.dp)) {
                Text(a.label, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (tiers) Text(a.tier, style = Echelon.type.label, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ProgressBar(a.score / 100f, Modifier.weight(1f), height = Dimens.gauge)
            Text(a.score.toString(), Modifier.width(28.dp), style = Echelon.type.num, color = c.text, maxLines = 1, textAlign = TextAlign.End)
        }
        Icon(EchelonIcons.Chevron, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint)
    }
}

/**
 * An activity's sheet (the site's drawer): why, the parts with their meters, what each pilot brings, the next step,
 * then "Plan this" and, when the next step is on another screen, "Open training" or "Go there".
 */
@Composable
fun ActivitySheet(a: CrewActivity, plan: CrewPlan, go: (CrewDest?) -> Unit, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(sheetTitle(a), style = Echelon.type.screenTitle, color = c.text)
        Text(a.why, style = MaterialTheme.typography.bodyMedium, color = c.text)
        if (a.confidence == "partial") plan.partial?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
        if (a.parts.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) { a.parts.forEach { PartMeter(it) } }
        Text("What each of you brings", style = MaterialTheme.typography.titleSmall, color = c.text)
        if (a.brings.isEmpty()) Text("Nothing yet. Every skill and hull you add shows up here.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        else Column { a.brings.forEach { BringRow(it, plan.idOf(it.pilot)) } }
        Text("Make it stronger", style = MaterialTheme.typography.titleSmall, color = c.text)
        Text(buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(a.stronger.label) }
            if (a.stronger.why.isNotEmpty()) append(". ${a.stronger.why}")
        }, style = MaterialTheme.typography.bodyMedium, color = c.text)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val next = a.stronger.plan
            val button = a.stronger.button
            if (button != null && next != null) SecondaryButton(button, { go(next) }, Modifier.weight(1f))
            if (a.plan != null) PrimaryButton("Plan this", { go(a.plan) }, Modifier.weight(1f))
        }
    }
}

/** One part of the score: its name and percentage, a thin meter, and the site's note under it. */
@Composable
private fun PartMeter(p: CrewPart) {
    val c = Echelon.colors
    val pct = (p.value.coerceIn(0.0, 1.0) * 100).roundToInt()
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1)
            Text("$pct%", style = Echelon.type.numSmall, color = c.textMuted, maxLines = 1)
        }
        ProgressBar(p.value.toFloat(), height = Dimens.gauge)
        if (p.note.isNotEmpty()) Text(p.note, style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Who brings it (their portrait, or the wing's dart) and what. */
@Composable
private fun BringRow(b: CrewBring, id: Long?) {
    val c = Echelon.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Who(id)
        Text(b.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Who(id: Long?) {
    if (id != null) Portrait(id, PilotColors.of(id), size = 24.dp)
    else Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { Dart(Echelon.colors.textMuted, Modifier.size(10.dp)) }
}

// Section C: the two totals, who isn't counted, the top holdings by category (five, then Show all) and each pilot.
@Composable
private fun Owns(plan: CrewPlan, ui: CrewUi, actions: CrewActions) {
    val c = Echelon.colors
    val w = plan.worth
    StatRow(Modifier.fillMaxWidth()) {
        StatTile("Combined net worth", w.total, Modifier.weight(1f), kind = Kind.Isk)
        StatTile("Combined skill points", w.sp, Modifier.weight(1f))
    }
    missingNote(w.missing, ui.me)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
    if (ui.pricesMissing) Text("Asset values appear once ESI’s prices load.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    val lines = ownedLines(w.groups, ui.showAll)
    if (lines.isEmpty()) Text("Nothing valued yet.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    else EchelonCard(padding = false) {
        lines.forEachIndexed { i, line ->
            when (line) {
                is OwnedLine.Header -> {
                    if (i > 0) Hairline()
                    Text(line.cat, Modifier.padding(start = Layout.rowPaddingH, end = Layout.rowPaddingH, top = Spacing.sm, bottom = Spacing.xxs), style = Echelon.type.label, color = c.textFaint)
                }
                is OwnedLine.Item -> {
                    val h = line.holding
                    if (lines.getOrNull(i - 1) is OwnedLine.Item) Hairline()
                    val owner = plan.idOf(h.owner)
                    ListRow(ui.names[h.type] ?: "#${h.type}", supporting = ownedLine(h), leading = { Who(owner) },
                        trailing = { Text(format(h.value, Kind.Isk), style = Echelon.type.num, color = c.text, maxLines = 1) },
                        onClick = h.plan?.let { p -> { actions.go(p) } })
                }
            }
        }
    }
    val count = ownedCount(w.groups)
    if (count > OWNED_SHOWN) LinkButton(if (ui.showAll) "Show fewer" else "Show all $count", actions.showAll)
    if (w.pilots.isNotEmpty()) EchelonCard(padding = false) {
        w.pilots.forEachIndexed { i, p ->
            if (i > 0) Hairline()
            PilotRow(p, plan.pilots.firstOrNull { it.name == p.name })
        }
    }
}

/** A pilot's name and title, what they add to the totals, and their skill points split by role. */
@Composable
private fun PilotRow(w: CrewPilotWorth, p: CrewPilot?) {
    val c = Echelon.colors
    Column(Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Who(p?.id)
            Text(w.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1)
            Tag(w.title ?: p?.title ?: "Unranked")
        }
        Text(addsLine(w), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        val roles = p?.roles.orEmpty().filter { it.share > 0 }.sortedByDescending { it.share }
        if (roles.isNotEmpty()) {
            val legend = rolesLegend(roles)
            val shades = listOf(c.accent, c.textMuted, c.textFaint, c.tick, c.lineStrong, c.line)
            Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(Radii.control)).semantics { contentDescription = "Skill points by role: $legend" }) {
                roles.forEachIndexed { i, r -> Box(Modifier.weight(r.share.toFloat()).fillMaxHeight().background(shades.getOrElse(i) { c.line })) }
            }
            Text(legend, style = Echelon.type.label, color = c.textFaint)
        }
    }
}
