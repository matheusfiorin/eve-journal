package com.echelon.eve.plan.mine

import com.echelon.eve.ui.motion.RollingNumber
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
import androidx.compose.ui.text.style.TextOverflow
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.timers.GasSleepers
import com.echelon.eve.plan.ChoiceGroup
import com.echelon.eve.plan.CollapsibleSection
import com.echelon.eve.plan.Param
import com.echelon.eve.plan.PlanEngine
import com.echelon.eve.plan.PlanDetailSheet
import com.echelon.eve.plan.PlannerScaffold
import com.echelon.eve.plan.PlannerScope
import com.echelon.eve.plan.Sys
import com.echelon.eve.plan.ToggleRow
import com.echelon.eve.plan.startLabel
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SecurityBadge
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.format.Kind
import com.echelon.eve.ui.format.compactNumber
import com.echelon.eve.ui.format.duration
import com.echelon.eve.ui.format.format
import com.echelon.eve.ui.format.plural
import com.echelon.eve.ui.format.secShown
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing
import kotlinx.serialization.Serializable

// The bridge's mine.plan answer (android/js/plan/mine.js).

@Serializable data class OreAt(val name: String, val perM3: Double, val how: String, val at: String? = null)
@Serializable
data class Belt(
    val system: Sys, val jumps: Int, val belts: Int = 0, val iskHour: Double, val kills: Int = 0, val traffic: Int = 0, val crowd: Boolean = false,
    val lowsecRoute: Boolean = false, val lowsec: Boolean = false, val ores: List<OreAt> = emptyList(),
)
@Serializable data class MineShip(val id: Long, val name: String, val current: Boolean = false, val flyable: Boolean = true, val rate: Double, val hold: Double, val needs: String? = null, val iskHour: Double? = null)
@Serializable data class MinerPlan(val name: String, val known: Boolean = false, val ship: MineShip, val start: Sys? = null, val sites: List<Belt> = emptyList(), val usesYourStart: Boolean = false)
@Serializable data class Together(val kind: String, val system: Sys? = null, val jumps: Int? = null)
@Serializable data class MineTrain(val name: String, val level: Int, val from: Int, val why: String)
@Serializable data class OreValue(val name: String, val perM3: Double, val how: String, val raw: Double, val compressed: Double, val refined: Double)
@Serializable data class LedgerSystem(val name: String, val m3: Double, val isk: Double, val days: Int)
@Serializable data class Ledger(val state: String, val m3: Double = 0.0, val isk: Double = 0.0, val days: Int = 0, val systems: List<LedgerSystem> = emptyList())
@Serializable data class Ledgers(val me: Ledger? = null, val mate: Ledger? = null)
@Serializable data class HarvestShip(val id: Long, val name: String, val rate: Double, val hold: Double)
@Serializable
data class HarvestField(
    val name: String, val perM3: Double, val perUnit: Double = 0.0, val how: String, val at: String? = null, val iskHour: Double,
    val region: String? = null, val system: Sys, val jumps: Int, val lowsec: Boolean = false,
)
/** Ice or gas: the ship that harvests it ([needs] says what to train when none does) and where each can appear. */
@Serializable data class Harvest(val ready: Boolean = false, val ship: HarvestShip? = null, val needs: String? = null, val fields: List<HarvestField> = emptyList())
@Serializable data class WhCloud(val name: String, val units: Int, val m3: Double, val perM3: Double = 0.0, val perUnit: Double = 0.0, val how: String? = null, val at: String? = null, val isk: Double = 0.0)
@Serializable data class WhTake(val m3: Double = 0.0, val isk: Double = 0.0, val seconds: Double = 0.0)
/** One wormhole gas site: its two clouds (the one to pull first leads), what fits before the Sleepers arrive, and the whole site. */
@Serializable
data class WhSite(
    val name: String, val band: String, val classes: String, val clouds: List<WhCloud> = emptyList(), val m3: Double = 0.0, val isk: Double = 0.0, val priced: Boolean = false,
    val before: WhTake = WhTake(), val iskHour: Double = 0.0, val clearSeconds: Double = 0.0, val holds: Int = 0, val sitesPerHold: Int = 1,
)
@Serializable data class WhPrice(val perUnit: Double, val units: Double = 0.0, val perM3: Double = 0.0)
@Serializable data class WhGasPrice(val name: String, val thera: WhPrice? = null, val jita: WhPrice? = null, val theraComp: WhPrice? = null, val jitaComp: WhPrice? = null)
/** The same load compressed (only a Porpoise, Orca or Rorqual compresses gas): each market's pay, the hold it takes, and [best] over raw. */
@Serializable data class WhCompressed(val thera: WhMarket = WhMarket(), val jita: WhMarket = WhMarket(), val m3: Double = 0.0, val best: Double = 0.0)
@Serializable data class WhMarket(val isk: Double = 0.0, val short: Boolean = false, val priced: Boolean = false, val missing: List<String> = emptyList())
@Serializable data class WhExit(val exit: Sys, val jumps: Int, val safeJumps: Int? = null, val lowsec: Boolean = false, val size: String? = null, val hours: Double? = null)
/** The best site's load before the Sleepers sold in Thera or hauled to Jita through the Thera exit nearest Jita (EVE-Scout). */
@Serializable
data class WhSell(
    val read: String? = null, val site: String, val m3: Double = 0.0, val thera: WhMarket = WhMarket(), val jita: WhMarket = WhMarket(), val gain: Double = 0.0,
    val pick: String? = null, val route: WhExit? = null, val routeKnown: Boolean = false, val gases: List<WhGasPrice> = emptyList(), val compressed: WhCompressed? = null,
)
@Serializable data class WhShip(val name: String, val summary: String? = null, val rate: Double, val hold: Double, val fromFit: Boolean = false, val estimated: Boolean = false)
/** Gas in wormholes: shown in J-space or when the fitted ship harvests gas. [ship] is the fit's own numbers when [WhShip.fromFit]. */
@Serializable
data class WormholeGas(val show: Boolean = false, val inWormhole: Boolean = false, val ship: WhShip? = null, val needs: String? = null, val sleepersMinutes: Double = 15.0, val sites: List<WhSite> = emptyList(), val sell: WhSell? = null)
@Serializable
data class MineResult(
    val ready: Boolean = false, val me: MinerPlan? = null, val mate: MinerPlan? = null, val together: Together? = null,
    val ships: List<MineShip> = emptyList(), val train: List<MineTrain> = emptyList(), val ores: List<OreValue> = emptyList(), val ledgers: Ledgers = Ledgers(),
    val priced: Boolean = true, val ice: Harvest = Harvest(), val gas: Harvest = Harvest(), val wormholeGas: WormholeGas = WormholeGas(),
)

data class MineSettings(val from: Long = 30000142, val maxJumps: Int = 5, val lowsec: Boolean = false, val ship: Long? = null)

data class MineUi(
    val pilot: Pilot, val settings: MineSettings, val starts: List<Pair<Long, String>>, val result: MineResult? = null, val problem: String? = null,
    val open: Long? = null, val canSend: Boolean = false, val sent: String? = null,
)

/** [sleeper] starts a Sleeper timer of the planner's length (minutes) for a wormhole gas site, carrying the gas to pull first ("Fullerite-C320"), or none when unpriced. */
class MineActions(val settings: (MineSettings) -> Unit = {}, val open: (Long?) -> Unit = {}, val sendTo: (Long) -> Unit = {}, val retry: () -> Unit = {}, val sleeper: (String?, Double) -> Unit = { _, _ -> })

private val ROMAN = listOf("0", "I", "II", "III", "IV", "V")
private val SHIPS = listOf(32880L to "Venture", 17480L to "Procurer", 17478L to "Retriever", 17476L to "Covetor")
private fun short(isk: Double) = compactNumber(isk)

/** The Ship pill and chip: the ship chosen, or "Current ship" (the one the pilot flies, the planner's default). */
private fun shipLabel(id: Long?): String = SHIPS.firstOrNull { it.first == id }?.second ?: "Current ship"

/**
 * Mine as a planner: where from, how far and which ship on the bar (low-sec in Adjust), then the best belt, the belts
 * in order, and ships, ore values, the ledger and the wingmate's spots folded away. A belt's details open in a sheet.
 */
@Composable
fun MineScreen(ui: MineUi, actions: MineActions, modifier: Modifier = Modifier, scroll: Boolean = true) {
    val s = ui.settings
    val r = ui.result
    val home = ui.starts.firstOrNull()?.first ?: s.from
    val me = r?.me
    val openBelt = me?.sites?.firstOrNull { it.system.id == ui.open }
    // Captured, so the null check smart-casts inside the item lambdas.
    val problem = ui.problem
    PlannerScaffold(
        params = listOf(
            Param("From", startLabel(ui.starts, s.from), changed = s.from != home),
            Param("Within", if (s.maxJumps == 0) "Here" else "${s.maxJumps} jumps", changed = s.maxJumps != MineSettings().maxJumps),
            Param("Ship", shipLabel(s.ship), changed = s.ship != null),
        ),
        modifier = modifier,
        scroll = scroll,
        adjustTitle = "Mining settings",
        adjustChanged = if (s.lowsec) 1 else 0,
        onReset = { actions.settings(MineSettings(from = home)) },
        adjust = { MineControls(ui, actions) },
        sheets = { if (me != null && openBelt != null) BeltDetail(openBelt, me, ui, actions) },
    ) {
        when {
            problem != null -> item("state") { ErrorState("Couldn’t rank belts", problem, action = { SecondaryButton("Try again", actions.retry) }) }
            r == null -> item("state") { SkeletonRows(rows = 5, label = "Pricing ore…") }
            !r.ready || me == null -> item("state") { EmptyState("The hourly pipeline prices ore on its next run.", title = "No ore prices yet", icon = EchelonIcons.Search) }
            else -> results(ui, r, me, actions)
        }
    }
}

@Composable
private fun MineControls(ui: MineUi, actions: MineActions) {
    val s = ui.settings
    ChoiceGroup("From") { ui.starts.forEach { (id, label) -> ChoiceChip(label, selected = id == s.from, onClick = { actions.settings(s.copy(from = id)) }) } }
    ChoiceGroup("Within") { listOf(0, 2, 5, 10).forEach { j -> ChoiceChip(if (j == 0) "Here" else "$j jumps", selected = j == s.maxJumps, onClick = { actions.settings(s.copy(maxJumps = j)) }) } }
    ChoiceGroup("Ship") {
        ChoiceChip(shipLabel(null), selected = s.ship == null, onClick = { actions.settings(s.copy(ship = null)) })
        SHIPS.forEach { (id, n) -> ChoiceChip(n, selected = s.ship == id, onClick = { actions.settings(s.copy(ship = id)) }) }
    }
    ToggleRow("Include low-sec", s.lowsec, { actions.settings(s.copy(lowsec = it)) }, supporting = "Richer ore, no CONCORD")
}

private fun PlannerScope.results(ui: MineUi, r: MineResult, me: MinerPlan, actions: MineActions) {
    // In J-space, or flying a gas fit, wormhole gas comes first: belts are for another day.
    if (r.wormholeGas.show) {
        item("wh-gas") { WormholeGasCard(r.wormholeGas, me.name, actions) }
        ui.sent?.let { sent -> item("sent") { Text(sent, style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted) } }
    }
    item("verdict") { Verdict(ui, r, me) }
    item("belts-header") { SectionHeader("Belts for ${me.name}", count = me.sites.size.takeIf { it > 0 }) }
    if (me.sites.isEmpty() && !r.priced) item("belts") {
        EmptyState("The trade hubs have no buy orders loaded, so ore can’t be valued. They come back with the next market update.", title = "No ore prices right now", icon = EchelonIcons.Search)
    }
    else if (me.sites.isEmpty() && GasSleepers.isJSpace(ui.settings.from)) item("belts") {
        // Belts are reached by stargate, and a wormhole has none: offer a known-space start instead of an empty search.
        EmptyState("Belts are reached through stargates, and a wormhole has none. Pick a known-space start to rank belts.", title = "No belts from a wormhole", icon = EchelonIcons.Search,
            action = { SecondaryButton("From Jita", { actions.settings(ui.settings.copy(from = PlanEngine.HUBS.first().first)) }) })
    }
    else if (me.sites.isEmpty()) item("belts") {
        EmptyState("Widen the range or include low-sec.", title = "No ${if (ui.settings.lowsec) "" else "high-sec "}belts with known ore within ${ui.settings.maxJumps} jumps", icon = EchelonIcons.Search,
            action = if (ui.settings.maxJumps < 10) ({ SecondaryButton("Search 10 jumps", { actions.settings(ui.settings.copy(maxJumps = 10)) }) }) else null)
    }
    else item("belts") {
        val c = Echelon.colors
        EchelonCard(padding = false) {
            me.sites.forEachIndexed { i, b ->
                if (i > 0) Hairline()
                val open = ui.open == b.system.id
                ListRow(
                    title = b.system.name,
                    supporting = "${if (b.jumps > 0) plural(b.jumps, "jump") else "you are here"} · ${b.ores.firstOrNull()?.name ?: ""} · ${if (b.kills > 0) "${b.kills} killed last hour" else "no kills"}",
                    meta = listOfNotNull(if (b.lowsec) "Low-sec" else null, if (b.lowsecRoute) "Low-sec route" else null, if (b.crowd) "Busy" else null).joinToString(" · ").ifEmpty { null },
                    leading = { SecurityBadge(b.system.sec) },
                    trailing = { IskHour(b.iskHour, c.ok) },
                    onClick = { actions.open(if (open) null else b.system.id) },
                )
            }
        }
    }
    // The answer to a tap sits under what was tapped: the gas card's timer, or a belt's autopilot.
    if (!r.wormholeGas.show) ui.sent?.let { sent -> item("sent") { Text(sent, style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted) } }
    val best = me.sites.firstOrNull()
    item("ships") {
        CollapsibleSection("Compare ships", count = r.ships.size) {
            val c = Echelon.colors
            Text("Two Miner I/II on the Venture, two Strip Miner I on barges, with ${me.name}’s skills${best?.let { "; ISK/h at ${it.system.name}" } ?: ""}", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            EchelonCard(padding = false) {
                r.ships.forEachIndexed { i, sh ->
                    if (i > 0) Hairline()
                    ListRow(sh.name + if (sh.current) " · current" else "", supporting = "${Math.round(sh.rate)} m³/min · ${"%,d".format(Math.round(sh.hold))} m³ hold",
                        meta = sh.needs?.let { "Train $it" }, trailing = { Text(sh.iskHour?.let { short(it) } ?: "—", style = Echelon.type.num, color = if (sh.flyable) c.text else c.textFaint) })
                }
            }
            if (r.train.isNotEmpty()) EchelonCard {
                Text("Train next", style = Echelon.type.label, color = c.textMuted)
                r.train.forEach { t -> KeyValueRow("${t.name} ${ROMAN.getOrElse(t.level) { "${t.level}" }}", if (t.from > 0) "from ${ROMAN.getOrElse(t.from) { "${t.from}" }}" else "new"); Text(t.why, style = MaterialTheme.typography.bodySmall, color = c.textFaint) }
            }
        }
    }
    item("ores") {
        CollapsibleSection("What ore is worth", count = r.ores.size) {
            val c = Echelon.colors
            Text("ISK per m³ after sales tax, into the best hub buy order", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            EchelonCard(padding = false) {
                r.ores.forEachIndexed { i, o ->
                    if (i > 0) Hairline()
                    ListRow(o.name, supporting = "Raw ${format(o.raw, Kind.Isk)} · compressed ${format(o.compressed, Kind.Isk)} · minerals ${format(o.refined, Kind.Isk)} per unit",
                        trailing = { Column(horizontalAlignment = Alignment.End) { RollingNumber(o.perM3, kind = Kind.Isk, style = Echelon.type.num, color = c.text); Text(o.how, style = Echelon.type.label, color = c.textMuted) } }, supportingLines = 2)
                }
            }
        }
    }
    item("harvest") {
        CollapsibleSection("Ice and gas") {
            Text("Ice fields are anomalies in some systems only; gas clouds are signatures to probe. Each shows the region where it can appear and its nearest system.", style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted)
            HarvestCard("Ice", r.ice, me.name, ui.settings)
            HarvestCard("Gas", r.gas, me.name, ui.settings)
        }
    }
    item("ledger") {
        CollapsibleSection("Last 30 days") {
            EchelonCard {
                LedgerBlock(me.name, r.ledgers.me)
                r.mate?.let { Hairline(Modifier.padding(vertical = Spacing.sm)); LedgerBlock(it.name, r.ledgers.mate) }
            }
        }
    }
    r.mate?.let { m ->
        item("mate") {
            CollapsibleSection("${m.name}’s best spots", count = m.sites.size) {
                val c = Echelon.colors
                Text("${m.ship.name} · from ${m.start?.name ?: "?"}${if (m.usesYourStart) " (their location isn’t shared, so this uses yours)" else ""}", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                EchelonCard(padding = m.sites.isEmpty()) {
                    if (m.sites.isEmpty()) Text("No belts in range.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    m.sites.forEachIndexed { i, b ->
                        if (i > 0) Hairline()
                        ListRow(b.system.name, supporting = "${if (b.jumps > 0) plural(b.jumps, "jump") else "here"} · ${b.ores.firstOrNull()?.name ?: ""}${if (b.kills > 0) " · ${b.kills} killed last hour" else ""}",
                            leading = { SecurityBadge(b.system.sec) }, trailing = { IskHour(b.iskHour, c.text) })
                    }
                }
            }
        }
    }
}

@Composable
private fun HarvestCard(label: String, h: Harvest, pilot: String, s: MineSettings) {
    val c = Echelon.colors
    val muted: @Composable (String) -> Unit = { text -> Text(text, style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
    EchelonCard(padding = h.ship == null || h.fields.isEmpty()) {
        val ship = h.ship
        when {
            !h.ready -> { Text(label, style = Echelon.type.label, color = c.textMuted); muted("The pipeline lists ${label.lowercase()} on its next run.") }
            ship == null -> { Text(label, style = Echelon.type.label, color = c.textMuted); muted("$pilot needs ${h.needs} first.") }
            h.fields.isEmpty() -> {
                Text("$label · ${ship.name}", style = Echelon.type.label, color = c.textMuted)
                muted(if (GasSleepers.isJSpace(s.from)) "None from a wormhole: pick a known-space start to place these." else "None with hub prices within ${plural(s.maxJumps, "jump")}${if (s.lowsec) "" else " of high-sec"}.")
            }
            else -> {
                ListRow("$label · ${ship.name}", supporting = "${Math.round(ship.rate)} m³/min · ${"%,d".format(Math.round(ship.hold))} m³ hold")
                h.fields.forEach { f ->
                    Hairline()
                    ListRow(f.name, supporting = listOfNotNull(f.region, "${f.system.name}, ${if (f.jumps > 0) plural(f.jumps, "jump") else "here"}", "best ${f.how}").joinToString(" · "),
                        meta = if (f.lowsec) "Low-sec" else null, leading = { SecurityBadge(f.system.sec) },
                        trailing = { Text(short(f.iskHour), style = Echelon.type.num, color = c.ok) }, supportingLines = 2)
                }
            }
        }
    }
}

/** "Fullerite-C320" → "C320". */
private fun gasShort(name: String) = name.removePrefix("Fullerite-")

/**
 * Wormhole gas for the pilot's ship: the sites ranked by what fits in the hold before the Sleepers arrive, the cloud to
 * pull first, and a tap on a site starts the Sleeper timer with that gas. The three best show; the rest fold away.
 */
@Composable
private fun WormholeGasCard(w: WormholeGas, pilot: String, actions: MineActions) {
    val c = Echelon.colors
    val ship = w.ship
    val minutes = Math.round(w.sleepersMinutes)
    // One lazy item holds the panel and the site lists, so they stack in a column of their own.
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        PrimaryPanel(Modifier.fillMaxWidth(), compact = true) {
            Text("Wormhole gas", style = Echelon.type.overline, color = c.textMuted)
            if (ship == null) { Text("$pilot needs ${w.needs ?: "Gas Cloud Harvesting I"} first.", style = MaterialTheme.typography.bodyMedium, color = c.textMuted); return@PrimaryPanel }
            Text(listOfNotNull(ship.name, ship.summary).joinToString(" · "), style = Echelon.type.screenTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${Math.round(ship.rate)} m³/min · ${"%,d".format(Math.round(ship.hold))} m³ hold", style = Echelon.type.num, color = c.text)
            when {
                !ship.fromFit -> Text("Estimated: no gas fit has synced for $pilot, so this uses the best gas ship they can fly.", style = MaterialTheme.typography.bodySmall, color = c.warn)
                ship.estimated -> Text("Estimated: no gas scoop shows in $pilot's synced fit for the ${ship.name}, so this assumes ${ship.summary ?: "gas scoops"}.", style = MaterialTheme.typography.bodySmall, color = c.warn)
            }
            Text("Sleepers arrive about $minutes minutes after you land. Tap the site you warp to and the Sleeper timer starts with its gas.",
                style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            if (w.sites.isNotEmpty() && w.sites.none { it.priced }) Text("No hub buy orders for Fullerites right now, so sites are not valued.", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
        }
        val row: @Composable (WhSite) -> Unit = { site ->
            // Unpriced, the clouds are in m³ order only, so no cloud is named as the one to pull first.
            val lead = site.clouds.firstOrNull()?.takeIf { site.priced }
            ListRow(site.name.removeSuffix(" Reservoir"),
                supporting = listOfNotNull(lead?.let { "Pull ${gasShort(it.name)} first" }, "${"%,d".format(Math.round(site.before.m3))} m³ before Sleepers",
                    if (site.sitesPerHold > 1) "${site.sitesPerHold} sites per hold" else plural(site.holds, "hold") + " to clear").joinToString(" · "),
                meta = site.classes,
                trailing = { Column(horizontalAlignment = Alignment.End) { Text(if (site.priced) short(site.before.isk) else "—", style = Echelon.type.num, color = if (site.priced) c.ok else c.textFaint); Text("ISK", style = Echelon.type.label, color = c.textMuted) } },
                onClick = { actions.sleeper(lead?.name, w.sleepersMinutes) }, supportingLines = 2)
        }
        val (top, rest) = w.sites.take(3) to w.sites.drop(3)
        if (top.isNotEmpty()) EchelonCard(padding = false) { top.forEachIndexed { i, site -> if (i > 0) Hairline(); row(site) } }
        w.sell?.takeIf { it.thera.priced || it.jita.priced || it.compressed != null }?.let { SellGas(it) }
        if (rest.isNotEmpty()) CollapsibleSection("Other gas sites", count = rest.size) { EchelonCard(padding = false) { rest.forEachIndexed { i, site -> if (i > 0) Hairline(); row(site) } } }
    }
}

/** Thera's market against Jita's for the best site's load, and the haul from Thera to Jita. */
@Composable
private fun SellGas(s: WhSell) {
    val c = Echelon.colors
    EchelonCard {
        Text("Sell in Thera or Jita", style = Echelon.type.overline, color = c.textMuted)
        Text(when (s.pick) {
            "jita" -> if (s.thera.priced) "Haul to Jita for ${short(s.gain)} ISK more" else "Haul to Jita"
            "thera" -> if (s.jita.priced && s.gain > 0) "Sell in Thera: no exit to Jita is open" else "Sell in Thera"
            else -> "Thera or Jita"
        }, style = Echelon.type.screenTitle, color = c.text)
        val market: @Composable (String, WhMarket) -> Unit = { name, m ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.bodyMedium, color = c.text)
                    if (!m.priced) Text("No buy orders", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
                    else {
                        if (m.missing.isNotEmpty()) Text("No buyer for ${m.missing.joinToString(", ") { gasShort(it) }}", style = MaterialTheme.typography.bodySmall, color = c.warn)
                        if (m.short) Text("Its buy orders take only part of the load", style = MaterialTheme.typography.bodySmall, color = c.warn)
                    }
                }
                Text(if (m.priced) short(m.isk) else "—", style = Echelon.type.num, color = if (m.priced) c.ok else c.textFaint)
            }
        }
        market("Thera", s.thera)
        market("Jita", s.jita)
        s.compressed?.let { k ->
            Hairline()
            Text("Compressed", style = Echelon.type.overline, color = c.textMuted)
            market("Thera", k.thera)
            market("Jita", k.jita)
            Text("The load takes ${"%,d".format(Math.round(k.m3))} m³ compressed instead of ${"%,d".format(Math.round(s.m3))} m³" +
                (if (k.best > 0) ", and the better buyer pays ${short(k.best)} ISK more than raw" else "") +
                ". Only a Porpoise, Orca or Rorqual with a gas compressor compresses gas.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        val route = s.route
        Text(when {
            route != null -> "Nearest Thera exit to Jita: ${route.exit.name} (${String.format(java.util.Locale.US, "%.1f", secShown(route.exit.sec))}), ${plural(route.jumps, "jump")}${if (route.lowsec) " through low-sec" + (route.safeJumps?.let { " (${plural(it, "jump")} in high-sec)" } ?: "") else ""}" +
                listOfNotNull(route.size?.let { "$it ships" }, route.hours?.let { "${Math.round(it)} h left" }).joinToString("") { " · $it" }
            s.routeKnown -> "EVE-Scout shows no Thera exit to known space right now."
            else -> "EVE-Scout did not answer, so the haul to Jita is not known."
        }, style = MaterialTheme.typography.bodySmall, color = if (route?.lowsec == true) c.warn else c.textMuted)
        Text("For the ${"%,d".format(Math.round(s.m3))} m³ you pull at ${s.site.removeSuffix(" Reservoir")} before the Sleepers, sold into each market's buy orders after sales tax.",
            style = MaterialTheme.typography.bodySmall, color = c.textFaint)
    }
}

/** A belt's ISK per hour: the figure, its unit under it. */
@Composable
private fun IskHour(isk: Double, color: androidx.compose.ui.graphics.Color) {
    Column(horizontalAlignment = Alignment.End) {
        Text(short(isk), style = Echelon.type.num, color = color)
        Text("ISK/h", style = Echelon.type.label, color = Echelon.colors.textMuted)
    }
}

/** The best belt for the pilot, the ship it assumes, and where the wingmate does best. */
@Composable
private fun Verdict(ui: MineUi, r: MineResult, me: MinerPlan) {
    val c = Echelon.colors
    val best = me.sites.firstOrNull()
    PrimaryPanel(Modifier.fillMaxWidth(), compact = true) {
        Text("Best belt", style = Echelon.type.overline, color = c.textMuted)
        if (best == null) Text(if (GasSleepers.isJSpace(ui.settings.from)) "No belts from a wormhole: there are no stargates to them." else "No belts in range with these settings.", style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecurityBadge(best.system.sec)
            Text(best.system.name, Modifier.weight(1f), style = Echelon.type.screenTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Column(horizontalAlignment = Alignment.End) {
                Text(short(best.iskHour), style = Echelon.type.numStrip, color = c.ok)
                Text("ISK/h", style = Echelon.type.label, color = c.textMuted)
            }
        }
        best?.let { b ->
            Text(listOfNotNull(if (b.jumps > 0) plural(b.jumps, "jump") else "you are here", b.ores.firstOrNull()?.name, if (b.kills > 0) "${b.kills} killed last hour" else "no kills").joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        Text("${me.ship.name}${if (me.ship.current) " (current ship)" else if (!me.ship.flyable) " (not trained yet)" else ""} · ${Math.round(me.ship.rate)} m³/min · ${"%,d".format(Math.round(me.ship.hold))} m³ hold",
            style = Echelon.type.num, color = c.text)
        if (!me.known) Text("Connect ${me.name} to use real skills, ship and location.", style = MaterialTheme.typography.bodySmall, color = c.warn)
        r.together?.let { t ->
            val mate = r.mate?.name ?: ui.pilot.wingmate.displayName
            Text(when (t.kind) {
                "same" -> "You and $mate both do best at ${t.system?.name}. Mine together and share one hauler trip."
                "apart" -> "$mate does best at ${t.system?.name}${t.jumps?.let { if (it == 0) " (right here)" else " (${plural(it, "jump")} from you)" } ?: ""}."
                else -> "$mate has no belts in range right now."
            }, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        Text("Ranked by ISK per hour at the belt, lowered by recent kills, heavy traffic and travel over a 2-hour session.", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
    }
}

/** A belt's ores, risk and route. */
@Composable
private fun BeltDetail(b: Belt, me: MinerPlan, ui: MineUi, actions: MineActions) {
    val c = Echelon.colors
    PlanDetailSheet(b.system.name, onDismiss = { actions.open(null) },
        subtitle = "${if (b.jumps > 0) plural(b.jumps, "jump") else "You are here"} · ${short(b.iskHour)} ISK/h") {
        b.ores.firstOrNull()?.let { o -> Text("Mine ${o.name}: ${format(o.perM3, Kind.Isk)}/m³, best sold ${o.how}${o.at?.let { " at $it" } ?: if (o.how == "reprocessed") " as minerals" else ""}.", style = MaterialTheme.typography.bodyMedium, color = c.text) }
        KeyValueRow("Hold fills in", duration(me.ship.hold / (me.ship.rate / 60)))
        KeyValueRow("Belts", plural(b.belts, "belt"))
        KeyValueRow("Last hour", if (b.kills > 0) plural(b.kills, "ship") + " killed" else "No kills")
        KeyValueRow("Traffic", "${"%,d".format(b.traffic)} jumps/h${if (b.crowd) " · busy, belts may be stripped" else ""}")
        b.ores.forEach { o -> KeyValueRow(o.name, "${format(o.perM3, Kind.Isk)}/m³ · ${o.how}") }
        if (ui.canSend && b.jumps > 0) LinkButton("Set autopilot here", { actions.sendTo(b.system.id) })
    }
}

@Composable
private fun LedgerBlock(name: String, l: Ledger?) {
    val c = Echelon.colors
    Text(name, style = MaterialTheme.typography.titleSmall, color = c.text)
    when (l?.state) {
        "ok" -> {
            KeyValueRow("Mined", "${"%,d".format(Math.round(l.m3))} m³ · ${plural(l.days, "day")} in the last 30")
            KeyValueRow("Worth today", format(l.isk, Kind.Isk))
            KeyValueRow("Per mining day", format(l.isk / maxOf(1, l.days), Kind.Isk))
            l.systems.forEach { s -> Text("${s.name}: ${"%,d".format(Math.round(s.m3))} m³ over ${plural(s.days, "day")} · ${format(s.isk, Kind.Isk)}", style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
        }
        "no-permission" -> Text("Permission not granted. Reconnect in Settings to allow the mining ledger.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        "none" -> Text("No mining in the last 30 days.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        else -> Text("Not shared yet.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    }
}
