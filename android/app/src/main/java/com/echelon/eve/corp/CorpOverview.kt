package com.echelon.eve.corp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.EveImages
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.motion.RollingNumber
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatusDot
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.TypeIcon
import com.echelon.eve.ui.format.ago
import com.echelon.eve.ui.format.duration
import com.echelon.eve.ui.format.plural
import com.echelon.eve.ui.motion.rememberHaptics
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing
import com.echelon.eve.ui.theme.formationShape
import java.util.Locale
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.echelon.eve.ui.components.EchelonPage
import com.echelon.eve.ui.components.PageSection
import com.echelon.eve.ui.format.readable
import com.echelon.eve.ui.format.secBand
import com.echelon.eve.ui.format.secLabel
import com.echelon.eve.ui.format.secText
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Layout

// The Corp overview: the console you glance at, as flat sections (Hull instrument). The corporation's mark and ticker,
// its treasury on a rolling counter, a systems check of towers and structures, every fuel tank as a dense row with a flat
// bar, and what to do about the sections a role is missing for.

/**
 * What a missing role or scope locks: the sections ([sections], in screen order) and one sentence for all of them, so
 * five sections that all need Director read as one note, not the same advice five times.
 */
data class RoleNote(val sections: List<String>, val text: String) {
    /** The sections as a phrase: "Starbases", "Starbases and Assets", "Starbases, Structures and Assets". */
    val section: String get() = if (sections.size == 1) sections[0] else sections.dropLast(1).joinToString(", ") + " and " + sections.last()
}

private val SECTION_LABELS = listOf<Pair<String, (CorpSnapshot) -> Section<*>>>(
    "Starbases" to { it.starbases }, "Structures" to { it.structures }, "Wallet" to { it.wallets }, "Division names" to { it.divisions },
    "Members" to { it.members }, "Corp jobs" to { it.jobs }, "Customs offices" to { it.customs }, "Assets" to { it.assets },
)

/** One note per cause of missing data (a role, the scope, an error): which sections it locks, which role, and who can fix it. */
fun roleNotes(snap: CorpSnapshot): List<RoleNote> {
    // (section, error, whether an older copy still shows) for every section with an error, in screen order.
    val locked = SECTION_LABELS.mapNotNull { (label, pick) -> pick(snap).let { s -> s.error?.let { Triple(label, it, s.value != null) } } }
    return locked.groupBy { it.second to it.third }.map { (key, group) ->
        val (e, stale) = key
        val many = group.size > 1
        val tail = if (stale) " Showing the last copy that could be read." else ""
        RoleNote(group.map { it.first }, when {
            e.startsWith("needs role") -> "${if (many) "need" else "needs"} the in-game role ${e.removePrefix("needs role ")}. Ask a director to give ${snap.source ?: "the pilot"} that role, or connect a pilot who has it.$tail"
            e.startsWith("needs permission") -> "${if (many) "need" else "needs"} the corporation permission. Reconnect a pilot in Settings and allow it.$tail"
            else -> "could not be read: $e.$tail"
        })
    }
}

/** What is under attack now, as "tower:<id>" and "structure:<id>"; an unread section adds nothing. */
fun CorpSnapshot.underAttack(): Set<String> =
    starbases.value.orEmpty().filter { it.isReinforced() }.map { "tower:${it.id}" }.toSet() + structures.value.orEmpty().filter { it.isReinforced() }.map { "structure:${it.id}" }

/**
 * The towers and structures the overview has already buzzed for. It lives as long as the app (screen state starts
 * empty on every visit, which is what made the overview buzz each time it opened); [add] is true only when something
 * not seen before is under attack.
 */
class UnderAttackMemory {
    private val seen = mutableSetOf<String>()
    @Synchronized fun add(keys: Set<String>): Boolean = seen.addAll(keys)
}
internal val SeenUnderAttack = UnderAttackMemory()

/** Towers and structures counted by health; null when the section was never read (a missing role). */
fun CorpSnapshot.towerHealth(): HealthCount? = starbases.value?.map { it.health() }?.tally()
fun CorpSnapshot.structureHealth(): HealthCount? = structures.value?.map { it.health() }?.tally()
fun CorpSnapshot.walletTotal(): Double? = wallets.value?.sumOf { it.balance }

private fun iskDigits(v: Double) = String.format(Locale.US, "%,.0f", v)

/** The treasury as an odometer: the shared [RollingNumber] (counts up as the screen appears, rolls on a change). */
@Composable
fun WalletOdometer(value: Double, modifier: Modifier = Modifier, compact: Boolean = false) {
    val c = Echelon.colors
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = "${iskDigits(value)} ISK" }, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        RollingNumber(value, style = Echelon.type.numLarge.copy(color = c.text, fontSize = androidx.compose.ui.unit.TextUnit(if (compact) 14f else 26f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(if (compact) 18f else 30f, androidx.compose.ui.unit.TextUnitType.Sp)), text = ::iskDigits)
        Text("ISK", style = Echelon.type.overline, color = c.textMuted, modifier = Modifier.padding(bottom = 4.dp))
    }
}

/** The corporation's logo on a square frame with a 1 dp hairline; the ticker shows until (and without) the image. */
@Composable
fun CorpMark(corporationId: Long, ticker: String, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 56.dp) {
    val c = Echelon.colors
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(Radii.control)
    Box(modifier.size(size).clip(shape).background(c.surfaceSunk).border(1.dp, c.line, shape), contentAlignment = Alignment.Center) {
        Text(ticker.take(3).ifBlank { "C" }, style = Echelon.type.overline, color = c.textFaint)
        if (corporationId > 0) AsyncImage(EveImages.corpLogo(corporationId, size), null, Modifier.matchParentSize().padding(3.dp), contentScale = ContentScale.Fit)
    }
}

private fun corpTitle(snap: CorpSnapshot, info: CorpInfo?) = info?.name ?: "Corporation ${snap.corporationId}"

/** The frame the overview and its card share: skeleton while loading, the empty and error states, then the snapshot. */
@Composable
internal fun CorpFrame(load: Load<CorpSnapshot>, onRetry: () -> Unit, content: @Composable (CorpSnapshot) -> Unit) {
    when (load) {
        Load.Loading -> SkeletonRows(rows = 4, label = "Reading the corporation…")
        is Load.Failed -> if (load.missing) EmptyState(load.message, title = "No corporation data yet", icon = EchelonIcons.Corp)
            else ErrorState("Couldn’t read the corporation", load.message, action = { SecondaryButton("Try again", onRetry) })
        is Load.Ready -> content(load.value)
    }
}

// ── The full overview ──

/**
 * The console, as flat sections (no panel, no card around a list): a compact header (mark, name, ticker and members)
 * over the treasury, the main figure, with the data's age and source pilot; the systems check (towers, structures) and
 * the fuel bay (every tower and structure, reinforced first) as 56 dp rows between hairlines, each with its state as a
 * shape and a word; the way into the refuel planner; and what a missing role blocks, as quiet rows. [open] takes a
 * Corp sub-screen key and an optional item id.
 */
@Composable
fun CorpOverviewScreen(
    load: Load<CorpSnapshot>, info: CorpInfo?, names: CorpNames, now: Long, onRetry: () -> Unit, open: (String, String?) -> Unit,
    modifier: Modifier = Modifier, scroll: Boolean = true,
) = EchelonPage(modifier, scroll) {
    CorpFrame(load, onRetry) { snap ->
        val c = Echelon.colors
        val towers = snap.towerHealth(); val structures = snap.structureHealth()
        val haptics = rememberHaptics()
        val attacked = remember(snap) { snap.underAttack() }
        val inspecting = LocalInspectionMode.current
        // Buzz for news only: a tower or structure newly under attack, not every visit while one stays reinforced.
        LaunchedEffect(attacked) { if (!inspecting && SeenUnderAttack.add(attacked)) haptics.reject() }

        PageSection {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                CorpMark(snap.corporationId, info?.ticker.orEmpty(), size = 48.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                    Text(corpTitle(snap, info), Modifier.semantics { heading() }, style = Echelon.type.screenTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(info?.ticker?.takeIf { it.isNotBlank() }?.let { "[$it]" }, plural(snap.memberCount, "member")).joinToString(" · "),
                        style = Echelon.type.bodyDense, color = c.textMuted, maxLines = 1)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text("Treasury, all divisions", style = Echelon.type.overline, color = c.textMuted)
                snap.walletTotal()?.let { WalletOdometer(it) } ?: Text("Needs the Accountant role", style = MaterialTheme.typography.bodyMedium, color = c.textFaint)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusDot(if (snap.partial) Tone.Warn else Tone.Ok, live = !snap.partial)
                    Text("Synced ${ago(snap.updatedAt, now)}${snap.source?.let { " · read by $it" } ?: ""}${if (snap.partial) " · still filling in" else ""}", style = Echelon.type.label, color = c.textFaint)
                }
            }
        }

        PageSection("Systems check") {
            FlatRows {
                SystemsRow("Towers", towers, "No towers") { open("starbases", null) }
                Hairline()
                SystemsRow("Structures", structures, "No structures") { open("structures", null) }
            }
        }

        val bay = fuelBay(snap, names)
        if (bay.isNotEmpty()) PageSection("Fuel bay", trailing = "Fuel left") {
            FlatRows {
                bay.forEachIndexed { i, row ->
                    if (i > 0) Hairline()
                    // Keyed by item: a new reading that reorders the bay keeps each bar's level and pulse with its row.
                    key(row.id, row.tower) { FuelRow(row, names) { open(if (row.tower) "starbases" else "structures", row.id.toString()) } }
                }
            }
            Text("The notch on a bar marks low fuel.", style = Echelon.type.label, color = c.textFaint)
            PrimaryButton("Plan a refuel", { open("refuel", null) }, Modifier.fillMaxWidth())
        }

        val notes = roleNotes(snap)
        if (notes.isNotEmpty()) PageSection("Locked sections") {
            FlatRows {
                notes.forEachIndexed { i, n ->
                    if (i > 0) Hairline()
                    LockedRow(n)
                }
            }
        }
    }
}

/** Rows flush between hairlines, one above the first and one under the last (the rows bring their own padding). */
@Composable
private fun FlatRows(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) { Hairline(); content(); Hairline() }
}

/** "1 reinforced · 1 low · 2 OK", worst first; [none] when there are none, "Locked" when the section can't be read. */
internal fun healthBreakdown(count: HealthCount?, none: String): String = when {
    count == null -> "Locked: needs a role"
    count.total == 0 -> none
    else -> listOf(Health.Reinforced, Health.Low, Health.Ok).filter { count.of(it) > 0 }.joinToString(" · ") { "${count.of(it)} ${if (it == Health.Ok) "OK" else it.word().lowercase()}" }
}

/**
 * The systems check's row for towers or structures: the count and what state they are in, the worst state as a shape
 * and a word, a hairline edge in its colour; a tap opens the list. Read aloud as the ring was ("Towers: 2 ok, 1 low").
 */
@Composable
private fun SystemsRow(label: String, count: HealthCount?, none: String, onClick: () -> Unit) {
    val c = Echelon.colors
    val worst = count?.takeIf { it.total > 0 }?.let { attentionHealth(it, null) }
    val spoken = count?.let { k -> listOf(Health.Ok, Health.Low, Health.Reinforced).filter { k.of(it) > 0 }.joinToString(", ") { "${k.of(it)} ${it.name.lowercase()}" }.ifBlank { "none" } } ?: "locked"
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).stateEdge(worst)
            .clickable(onClickLabel = "Open $label", role = Role.Button, onClick = onClick)
            .padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(Modifier.weight(1f).clearAndSetSemantics { contentDescription = "$label: $spoken" }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1)
                Text(healthBreakdown(count, none), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            worst?.let { StateMark(it) }
            Text(count?.total?.toString() ?: "–", style = Echelon.type.numStrip, color = if (count == null) c.textFaint else c.text, maxLines = 1)
        }
        Icon(EchelonIcons.Chevron, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint)
    }
}

/** One gauge in the fuel bay: a tower (hours of 30 days) or a structure (days of 30). */
data class FuelRowData(val id: Long, val tower: Boolean, val type: Long, val title: String, val system: Long, val health: Health, val fraction: Float?, val readout: String, val mark: Float)

/** Every tower and structure with a reading, reinforced first, then the least fuel. */
fun fuelBay(snap: CorpSnapshot, names: CorpNames): List<FuelRowData> {
    val towers = snap.starbases.value.orEmpty().map { t ->
        val left = t.fuelHoursLeft
        // The gauge still shows the bay of a reinforced or offline tower (its hours from the blocks it holds).
        FuelRowData(t.id, true, t.type, names.type(t.type), t.system, t.health(), (left ?: t.fuelHours)?.let { (it / Thresholds.TOWER_GAUGE_HOURS).toFloat() },
            when { t.state == "reinforced" -> "Reinforced"; t.state != "online" -> "Offline"; left == null -> "Not read"; else -> duration(left * 3600) }, (Thresholds.TOWER_HOURS / Thresholds.TOWER_GAUGE_HOURS).toFloat())
    }
    val structures = snap.structures.value.orEmpty().map { s ->
        val left = s.fuelDaysLeft
        FuelRowData(s.id, false, s.type, s.name ?: names.type(s.type), s.system, s.health(), left?.let { (it / Thresholds.STRUCTURE_GAUGE_DAYS).toFloat() },
            when { s.isVulnerable() -> stateWord(s.state); s.isReinforced() -> "Reinforced"; left == null -> "No fuel"; left <= 0 -> "Out of fuel"; else -> duration(left * 86400) }, (Thresholds.STRUCTURE_DAYS / Thresholds.STRUCTURE_GAUGE_DAYS).toFloat())
    }
    return (towers + structures).sortedWith(compareBy({ it.health != Health.Reinforced }, { it.health != Health.Low }, { it.fraction ?: Float.MAX_VALUE }))
}

/**
 * A fuel bay row, 56 dp: the type's icon, the name and where it is (the security figure in EVE's colour), the state as
 * a shape and a word, the time left in tabular figures, and under them a flat bar with the alert line's notch. A low row
 * has an amber edge; a reinforced one a red edge and wash that breathe (still with reduced motion).
 */
@Composable
private fun FuelRow(row: FuelRowData, names: CorpNames, onClick: () -> Unit) {
    val c = Echelon.colors
    val stateColor = if (row.health == Health.Ok) c.textFaint else row.health.color()
    val sec = names.sec(row.system)
    val system = names.system(row.system)
    // The state's word beside the time left; a readout that is itself a state ("Reinforced", "Offline") stands alone.
    val marked = row.readout.firstOrNull()?.isDigit() == true || (row.health != Health.Ok && row.readout != row.health.word())
    // Read aloud once, as one sentence: the icon, the name, the place, the state, the time left and the bar say it in parts.
    val spoken = buildList {
        add(row.title)
        names.type(row.type).takeIf { it != row.title }?.let { add(it) }
        add(if (sec != null) "$system, security ${secLabel(sec)}, ${secBand(sec).label}" else system)
        if (marked) add(row.health.word())
        add(row.readout)
    }.joinToString(", ")
    val place = buildAnnotatedString {
        withStyle(SpanStyle(color = c.text, fontWeight = FontWeight.SemiBold)) { append(row.title) }
        withStyle(SpanStyle(color = c.textMuted)) { append(" · ") }
        if (sec != null) withStyle(SpanStyle(color = readable(secText(sec), c.surface3), fontFeatureSettings = "tnum")) { append(secLabel(sec)); append(" ") }
        withStyle(SpanStyle(color = c.textMuted)) { append(system) }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).stateEdge(row.health, pulse = true)
            .clickable(onClickLabel = "Open ${row.title}", role = Role.Button, onClick = onClick)
            .padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        TypeIcon(row.type, size = Dimens.navTile, name = names.types[row.type])
        Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(place, Modifier.weight(1f), style = Echelon.type.bodyDense, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (marked) StateMark(row.health)
                Text(row.readout, style = Echelon.type.num, color = if (row.health == Health.Ok) c.text else stateColor, maxLines = 1)
            }
            FuelBar(row.fraction ?: 0f, stateColor, mark = row.mark)
        }
    }
}

/** A section a missing role or scope locks: quiet, a lock, the section's name and what would open it. */
@Composable
private fun LockedRow(note: RoleNote) {
    val c = Echelon.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).semantics(mergeDescendants = true) {}.padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(EchelonIcons.Lock, null, Modifier.padding(top = 2.dp).size(Dimens.iconSmall), tint = c.textFaint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(note.section, style = MaterialTheme.typography.titleSmall, color = c.text)
            Text(note.text.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
    }
}


// ── The hub card ──

/**
 * The overview in miniature (mark, ticker, members, treasury, two small rings and a sentence saying what needs
 * attention); tapping it should open the full overview. It was the Corp hub's top card: the Corp tab now opens on the
 * full console (its home, CorpFeature), so nothing in the app shows it today; kept for a hub or widget that wants it.
 */
@Composable
fun CorpOverviewCard(load: Load<CorpSnapshot>, info: CorpInfo?, now: Long, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    EchelonCard(modifier.fillMaxWidth(), onClick = onOpen, shape = formationShape(Radii.cut, Radii.panel), onClickLabel = "Open the corporation overview") {
        when (load) {
            Load.Loading -> SkeletonRows(rows = 2, label = "Reading the corporation…")
            is Load.Failed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                CorpMark(0, "")
                Column(Modifier.weight(1f)) {
                    Text("Corporation overview", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(load.message, style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            is Load.Ready -> {
                val snap = load.value
                val towers = snap.towerHealth(); val structures = snap.structureHealth()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    CorpMark(snap.corporationId, info?.ticker.orEmpty(), size = 48.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(corpTitle(snap, info), style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${info?.ticker?.takeIf { it.isNotBlank() }?.let { "[$it] · " } ?: ""}${plural(snap.memberCount, "member")}", style = Echelon.type.label, color = c.textMuted)
                        snap.walletTotal()?.let { WalletOdometer(it, compact = true) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        HealthRing(towers ?: HealthCount(), "Towers", size = 60.dp, stroke = 6.dp)
                        HealthRing(structures ?: HealthCount(), "Structures", size = 60.dp, stroke = 6.dp, delayMillis = 160)
                    }
                }
                val worst = attentionHealth(towers, structures)
                Text(attentionLine(snap, towers, structures, now), style = Echelon.type.label, color = if (worst == Health.Ok) c.textMuted else worst.color())
            }
        }
    }
}

/** The worst health among the counts: its colour is the summary line's (the same as the rings and the screens). */
fun attentionHealth(towers: HealthCount?, structures: HealthCount?) = when {
    (towers?.reinforced ?: 0) + (structures?.reinforced ?: 0) > 0 -> Health.Reinforced
    (towers?.low ?: 0) + (structures?.low ?: 0) > 0 -> Health.Low
    else -> Health.Ok
}

/** One sentence: what needs attention, or that all is well, and how old the reading is. */
fun attentionLine(snap: CorpSnapshot, towers: HealthCount?, structures: HealthCount?, now: Long): String {
    val parts = buildList {
        val r = (towers?.reinforced ?: 0) + (structures?.reinforced ?: 0); if (r > 0) add("$r reinforced")
        val l = (towers?.low ?: 0) + (structures?.low ?: 0); if (l > 0) add("$l low on fuel")
    }
    val head = if (parts.isEmpty()) (if (towers == null && structures == null) "Structures need a role to read" else "All towers and structures healthy") else parts.joinToString(" · ")
    return "$head · ${ago(snap.updatedAt, now)}"
}
