package com.echelon.eve.plan.trade

import com.echelon.eve.ui.motion.RollingNumber
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.echelon.eve.plan.ChoiceGroup
import com.echelon.eve.plan.CollapsibleSection
import com.echelon.eve.plan.Fact
import com.echelon.eve.plan.Param
import com.echelon.eve.plan.PlanDetailSheet
import com.echelon.eve.plan.PlannerScaffold
import com.echelon.eve.plan.PlannerScope
import com.echelon.eve.plan.SortPill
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
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.format.IskKeyboard
import com.echelon.eve.ui.format.Kind
import com.echelon.eve.ui.format.compactNumber
import com.echelon.eve.ui.format.format
import com.echelon.eve.ui.format.parseIsk
import com.echelon.eve.ui.format.plural
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Spacing
import kotlinx.serialization.Serializable

// The bridge's trade.plan answer (android/js/plan/trade.js).

@Serializable data class Place(val loc: Long, val station: String, val system: Long? = null, val systemName: String? = null, val price: Double = 0.0)
@Serializable
data class Haul(val type: Long, val name: String? = null, val from: Place, val to: Place, val units: Long, val m3: Double, val invest: Double, val profit: Double, val perJump: Double,
    val toA: Int, val ab: Int, val whole: Boolean = false)
@Serializable
data class Spread(val type: Long, val name: String? = null, val at: Place, val buy: Double, val sell: Double, val margin: Double, val volume: Double, val capital: Double, val daily: Double, val jumps: Int? = null)
@Serializable
data class BuildMargin(val type: Long, val name: String? = null, val at: Place, val materials: Double, val job: Double, val revenue: Double, val profit: Double, val margin: Double, val daily: Double, val jumps: Int? = null)
@Serializable data class Fees(val salesTax: Double, val brokerFee: Double, val known: Boolean = false, val brokerLevel: Int = 0, val cargo: Double = 5000.0, val budget: Double? = null)
@Serializable data class HubFee(val hub: String, val fee: Double, val applied: Boolean = false, val faction: Double? = null, val corp: Double? = null)
@Serializable
data class TradeResult(
    val ready: Boolean = false, val hauls: List<Haul> = emptyList(), val spreads: List<Spread> = emptyList(), val builds: List<BuildMargin> = emptyList(),
    val tooDear: Int = 0, val index: Double = 0.0, val recipesError: String? = null, val fees: Fees? = null, val brokers: List<HubFee> = emptyList(),
    val needOwners: List<Long> = emptyList(), val items: Int = 0,
)

@Serializable
data class OrderRow(val state: String, val by: Double? = null, val scope: String? = null, val order: Long, val type: Long, val name: String? = null, val buy: Boolean = false,
    val price: Double, val remain: Long, val total: Long, val loc: Long, val place: String? = null, val daysLeft: Int = 0)
@Serializable data class HistoryRow(val type: Long, val name: String? = null, val buy: Boolean = false, val price: Double, val traded: Long, val total: Long, val issued: String = "", val outcome: String)
@Serializable data class HistorySummary(val filled: Int = 0, val expired: Int = 0, val cancelled: Int = 0, val sold: Double = 0.0, val bought: Double = 0.0)
@Serializable data class OrderHistory(val summary: HistorySummary = HistorySummary(), val rows: List<HistoryRow> = emptyList())
@Serializable data class OrdersView(val live: List<OrderRow> = emptyList(), val history: OrderHistory? = null)
/** "My orders": the view, or why there is none (not connected here, no permission, not synced). [error] is a sync problem shown above the last copy. */
data class OrdersState(val view: OrdersView? = null, val note: String? = null, val error: String? = null)

data class TradeSettings(val from: Long = 30000142, val maxJumps: Int = 5, val cargo: String = "", val budget: String = "", val list: String = "haul", val sort: String = "")

data class TradeUi(
    val pilotName: String, val settings: TradeSettings, val starts: List<Pair<Long, String>>, val result: TradeResult? = null, val problem: String? = null,
    val open: String? = null, val canSend: Boolean = false, val sent: String? = null, val names: Map<Long, String> = emptyMap(), val regions: Int = 0,
    val orders: OrdersState? = null,
)

class TradeActions(val settings: (TradeSettings) -> Unit = {}, val open: (String?) -> Unit = {}, val send: (List<Long>) -> Unit = {}, val retry: () -> Unit = {})

private val LISTS = listOf("haul" to "Haul & flip", "spread" to "Station spreads", "build" to "Build")
private val SORTS = mapOf(
    "haul" to listOf("" to "Profit per jump", "profit" to "Total profit", "invest" to "Lowest investment", "jumps" to "Fewest jumps"),
    "spread" to listOf("" to "Best first", "margin" to "Highest margin", "daily" to "Most per day", "jumps" to "Fewest jumps"),
    "build" to listOf("" to "Best first", "profit" to "Profit per run", "margin" to "Highest margin", "materials" to "Cheapest materials"),
)
private fun short(v: Double) = compactNumber(v)
private fun pct(x: Double, d: Int = 1) = "%.${d}f%%".format(java.util.Locale.US, x * 100)
private fun jumpsText(j: Int?) = when (j) { null -> "—"; 0 -> "here"; else -> "$j j" }

/** The rows of the chosen list, sorted the web's way (TRADE_SORTS). */
internal fun sortedHauls(list: List<Haul>, sort: String) = when (sort) { "profit" -> list.sortedByDescending { it.profit }; "invest" -> list.sortedBy { it.invest }; "jumps" -> list.sortedBy { it.toA + it.ab }; else -> list }
internal fun sortedSpreads(list: List<Spread>, sort: String) = when (sort) { "margin" -> list.sortedByDescending { it.margin }; "daily" -> list.sortedByDescending { it.daily }; "jumps" -> list.sortedBy { it.jumps ?: 999 }; else -> list }
internal fun sortedBuilds(list: List<BuildMargin>, sort: String) = when (sort) { "profit" -> list.sortedByDescending { it.profit }; "margin" -> list.sortedByDescending { it.margin }; "materials" -> list.sortedBy { it.materials }; else -> list }

/** Which row is open, by what the row is (item and stations) rather than where it sits, so sorting or a new scan keeps it. */
internal val Haul.key get() = "haul:$type:${from.loc}:${to.loc}"
internal val Spread.key get() = "spread:$type:${at.loc}"
internal val BuildMargin.key get() = "build:$type:${at.loc}"
/** Whether a row with [key] is still in the answer; an open row that is gone is closed. */
internal fun TradeResult.hasRow(key: String) = hauls.any { it.key == key } || spreads.any { it.key == key } || builds.any { it.key == key }

private val WITHIN = listOf(0 to "This system", 5 to "5 jumps", 10 to "10 jumps", 99 to "Any distance")

/** An item's name: the answer's, then the names cache, then its type id. */
private fun TradeUi.nameOf(type: Long, n: String?): String = n ?: names[type] ?: "Type $type"

/**
 * Trade as a planner: where from, how far to buy, cargo and budget on the bar, then the best haul, the chosen list
 * with its sort on the list's header, and the fee notes and the pilot's orders folded away. A row's details open in
 * a sheet.
 */
@Composable
fun TradeScreen(ui: TradeUi, actions: TradeActions, modifier: Modifier = Modifier, scroll: Boolean = true) {
    val s = ui.settings
    val r = ui.result
    val home = ui.starts.firstOrNull()?.first ?: s.from
    val budget = parseIsk(s.budget)
    val cargo = s.cargo.replace(",", "").toDoubleOrNull()
    // Captured, so the null check smart-casts inside the item lambdas.
    val problem = ui.problem
    PlannerScaffold(
        params = listOf(
            Param("From", startLabel(ui.starts, s.from), changed = s.from != home),
            Param("Buy within", WITHIN.firstOrNull { it.first == s.maxJumps }?.second ?: "${s.maxJumps} jumps", changed = s.maxJumps != TradeSettings().maxJumps),
            Param("Cargo", cargo?.let { "${"%,d".format(Math.round(it))} m³" } ?: "No cargo set"),
            Param("Budget", budget?.let { "${short(it.toDouble())} ISK" } ?: "Any budget"),
        ),
        modifier = modifier,
        scroll = scroll,
        adjustTitle = "Trade settings",
        onReset = { actions.settings(s.copy(from = home, maxJumps = TradeSettings().maxJumps)) },
        adjust = { TradeControls(ui, actions) },
        sheets = { if (r != null) OpenDetail(ui, r, actions) },
    ) {
        when {
            problem != null -> item("state") { ErrorState("Couldn’t scan the market", problem, action = { SecondaryButton("Try again", actions.retry) }) }
            r == null -> item("state") { SkeletonRows(rows = 5, label = "Scanning stations…") }
            !r.ready -> item("state") { EmptyState("The hourly pipeline stores its first scan on its next run.", title = "No market data yet", icon = EchelonIcons.Swap) }
            else -> results(ui, r, actions)
        }
    }
}

@Composable
private fun TradeControls(ui: TradeUi, actions: TradeActions) {
    val c = Echelon.colors
    val s = ui.settings
    ChoiceGroup("From") { ui.starts.forEach { (id, label) -> ChoiceChip(label, selected = id == s.from, onClick = { actions.settings(s.copy(from = id)) }) } }
    ChoiceGroup("Buy within") { WITHIN.forEach { (j, l) -> ChoiceChip(l, selected = j == s.maxJumps, onClick = { actions.settings(s.copy(maxJumps = j)) }) } }
    val colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text)
    OutlinedTextField(s.cargo, { actions.settings(s.copy(cargo = it)) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Cargo (m³)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next), colors = colors)
    OutlinedTextField(s.budget, { actions.settings(s.copy(budget = it)) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Budget (ISK)") },
        supportingText = parseIsk(s.budget)?.let { { Text(format(it.toDouble(), Kind.Isk)) } }, keyboardOptions = IskKeyboard, colors = colors)
}

private fun PlannerScope.results(ui: TradeUi, r: TradeResult, actions: TradeActions) {
    val s = ui.settings
    val counts = mapOf("haul" to r.hauls.size, "spread" to r.spreads.size, "build" to r.builds.size)
    item("verdict") { Verdict(ui, r, actions) }
    item("lists") {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            LISTS.forEach { (k, l) -> ChoiceChip("$l · ${counts[k]}", selected = s.list == k, onClick = { actions.settings(s.copy(list = k, sort = "")); actions.open(null) }, role = Role.Tab) }
        }
    }
    item("list-header") {
        SectionHeader((LISTS.firstOrNull { it.first == s.list } ?: LISTS.last()).second, count = counts[s.list],
            action = { SortPill(SORTS.getValue(s.list), s.sort, { actions.settings(s.copy(sort = it)) }) })
    }
    when (s.list) {
        "haul" -> {
            val list = sortedHauls(r.hauls, s.sort)
            if (list.isEmpty()) item("list") {
                EmptyState("Widen the buy range or raise the budget.", title = "No profitable hauls within ${s.maxJumps} jumps for this cargo", icon = EchelonIcons.Swap,
                    action = { SecondaryButton("Search any distance", { actions.settings(s.copy(maxJumps = 99)) }) })
            }
            else item("list") {
                val c = Echelon.colors
                EchelonCard(padding = false) {
                    list.forEachIndexed { i, h ->
                        if (i > 0) Hairline()
                        ListRow(ui.nameOf(h.type, h.name), supporting = "${h.from.systemName} ${jumpsText(h.toA)} → ${h.to.systemName} +${h.ab} j · ${"%,d".format(h.units)} units",
                            meta = "Invest ${short(h.invest)} · +${short(h.profit)}${if (h.whole) " · whole budget" else ""}",
                            trailing = { Column(horizontalAlignment = Alignment.End) { Text(short(h.perJump), style = Echelon.type.num, color = c.ok); Text("ISK/jump", style = Echelon.type.label, color = c.textMuted) } },
                            onClick = { actions.open(if (ui.open == h.key) null else h.key) })
                    }
                }
            }
        }
        "spread" -> {
            val list = sortedSpreads(r.spreads, s.sort)
            if (list.isEmpty()) item("list") { EmptyState("Try another starting hub or a bigger budget.", title = "No station spreads beat fees within ${s.maxJumps} jumps", icon = EchelonIcons.Swap) }
            else item("list") {
                val c = Echelon.colors
                EchelonCard(padding = false) {
                    list.forEachIndexed { i, t ->
                        if (i > 0) Hairline()
                        ListRow(ui.nameOf(t.type, t.name), supporting = "${t.at.systemName} ${jumpsText(t.jumps)} · ${short(t.buy)} → ${short(t.sell)} · ${pct(t.margin)} margin",
                            trailing = { Column(horizontalAlignment = Alignment.End) { Text("~${short(t.daily)}", style = Echelon.type.num, color = c.ok); Text("per day", style = Echelon.type.label, color = c.textMuted) } },
                            onClick = { actions.open(if (ui.open == t.key) null else t.key) })
                    }
                }
            }
        }
        else -> {
            val list = sortedBuilds(r.builds, s.sort)
            val recipesError = r.recipesError
            when {
                recipesError != null -> item("list") { ErrorState("Manufacturing data is missing", recipesError, tone = Tone.Warn) }
                list.isEmpty() -> item("list") { EmptyState("It appears after the next hourly scan.", title = "No manufacturing data yet", icon = EchelonIcons.Swap) }
                else -> item("list") {
                    val c = Echelon.colors
                    EchelonCard(padding = false) {
                        list.forEachIndexed { i, b ->
                            if (i > 0) Hairline()
                            ListRow(ui.nameOf(b.type, b.name), supporting = "${pct(b.margin)} margin · sells at ${b.at.systemName}${b.jumps?.let { " ${jumpsText(it)}" } ?: ""}",
                                meta = "Materials ${short(b.materials)} · job ${short(b.job)}",
                                trailing = { Column(horizontalAlignment = Alignment.End) { Text("${if (b.profit > 0) "+" else ""}${short(b.profit)}", style = Echelon.type.num, color = if (b.profit > 0) c.ok else c.danger); Text("per run", style = Echelon.type.label, color = c.textMuted) } },
                                onClick = { actions.open(if (ui.open == b.key) null else b.key) })
                        }
                    }
                }
            }
        }
    }
    item("how") { CollapsibleSection("How this is calculated") { HowItWorks(ui, r) } }
    ui.orders?.let { o -> item("orders") { CollapsibleSection("My orders", count = o.view?.live?.size) { MyOrders(ui.pilotName, o) { t, n -> ui.nameOf(t, n) } } } }
}

/** The best haul for this cargo and budget, and what to do with it. */
@Composable
private fun Verdict(ui: TradeUi, r: TradeResult, actions: TradeActions) {
    val c = Echelon.colors
    val best = r.hauls.firstOrNull()
    PrimaryPanel(Modifier.fillMaxWidth(), compact = true) {
        Text("Best haul", style = Echelon.type.overline, color = c.textMuted)
        if (best == null) Text("No haul pays for this cargo and budget right now.", style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
        else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(ui.nameOf(best.type, best.name), Modifier.weight(1f), style = Echelon.type.screenTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Column(horizontalAlignment = Alignment.End) {
                    Text("+${short(best.perJump)}", style = Echelon.type.numStrip, color = c.ok)
                    Text("ISK/jump", style = Echelon.type.label, color = c.textMuted)
                }
            }
            Text("${best.from.systemName} to ${best.to.systemName}, ${plural(best.toA + best.ab, "jump")} in all · +${short(best.profit)} on ${short(best.invest)}",
                style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            Row(Modifier.fillMaxWidth().padding(top = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Layout.itemGap)) {
                if (ui.canSend) PrimaryButton("Set autopilot", { actions.send(listOfNotNull(best.from.system?.takeIf { best.toA > 0 }, best.to.system)) }, Modifier.weight(1f))
                SecondaryButton("Details", { actions.open(best.key) }, if (ui.canSend) Modifier else Modifier.weight(1f))
            }
        }
        ui.sent?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
    }
}

/** What each list assumes, the fees, and the broker fee at each hub. */
@Composable
private fun HowItWorks(ui: TradeUi, r: TradeResult) {
    val c = Echelon.colors
    val f = r.fees
    Text(when (ui.settings.list) {
        "haul" -> "Buy from a sell order, fly, sell into a buy order. Ranked by profit per jump."
        "spread" -> "Buy at the top bid, relist at the lowest ask. About 5% of daily volume, within your budget."
        else -> "One run with an ME 0 blueprint you own, at ${pct(r.index, 2)} system index + fees." + if (r.tooDear > 0) " ${r.tooDear} more profitable ${if (r.tooDear == 1) "build needs" else "builds need"} a bigger budget." else ""
    }, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    f?.let { Text("Sales tax ${pct(it.salesTax, 2)} · broker fee ${pct(it.brokerFee, 2)} before standings · ${if (it.known) "from ${ui.pilotName}’s skills" else "base rates (connect for your skills)"}", style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
    if (r.brokers.isNotEmpty()) {
        Text("Broker fee by hub: less 0.03% per point of faction standing and 0.02% per point of corporation standing, never below 1%.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        EchelonCard(padding = false) {
            r.brokers.forEachIndexed { i, h ->
                if (i > 0) Hairline()
                ListRow(h.hub, supporting = if (h.applied) "standing ${"%.1f".format(h.faction ?: 0.0)} with the faction, ${"%.1f".format(h.corp ?: 0.0)} with the corporation" else "standings not applied",
                    trailing = { Text(pct(h.fee, 2), style = Echelon.type.num, color = c.text) }, supportingLines = 2)
            }
        }
    }
}

/** The open row's details, whichever list it is in. */
@Composable
private fun OpenDetail(ui: TradeUi, r: TradeResult, actions: TradeActions) {
    val key = ui.open ?: return
    val c = Echelon.colors
    val close = { actions.open(null) }
    val h = r.hauls.firstOrNull { it.key == key }
    val t = r.spreads.firstOrNull { it.key == key }
    val b = r.builds.firstOrNull { it.key == key }
    when {
        h != null -> PlanDetailSheet(ui.nameOf(h.type, h.name), onDismiss = close, subtitle = "+${short(h.perJump)} ISK/jump · +${short(h.profit)} on ${short(h.invest)}") {
            KeyValueRow("Cargo", "${"%,d".format(h.units)} units · ${"%,d".format(Math.round(h.m3))} m³")
            Fact("Buy", "${format(h.from.price, Kind.Isk)} each · ${h.from.station}")
            Fact("Sell", "${format(h.to.price, Kind.Isk)} each · ${h.to.station}")
            Fact("Route", "${jumpsText(h.toA)} to buy, then ${plural(h.ab, "jump")} to sell")
            Text("Buy from a sell order, fly, sell into a buy order. Prices move: check both orders before you undock.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            if (ui.canSend) LinkButton("Set autopilot: buy, then sell", { actions.send(listOfNotNull(h.from.system?.takeIf { h.toA > 0 }, h.to.system)) })
        }
        t != null -> PlanDetailSheet(ui.nameOf(t.type, t.name), onDismiss = close, subtitle = "${pct(t.margin)} margin · ~${short(t.daily)} per day") {
            Fact("Station", t.at.station)
            KeyValueRow("Top bid", format(t.buy, Kind.Isk)); KeyValueRow("Lowest ask", format(t.sell, Kind.Isk))
            KeyValueRow("Traded per day", "%,d".format(Math.round(t.volume))); KeyValueRow("In orders", format(t.capital, Kind.Isk))
            Text("Place a buy order at the top bid and relist at the lowest ask. The estimate assumes you capture 5% of daily volume, with no more buy orders than your budget covers.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            if (ui.canSend && (t.jumps ?: 0) > 0) t.at.system?.let { LinkButton("Set autopilot there", { actions.send(listOf(it)) }) }
        }
        b != null -> PlanDetailSheet(ui.nameOf(b.type, b.name), onDismiss = close, subtitle = "${if (b.profit > 0) "+" else ""}${short(b.profit)} per run · ${pct(b.margin)} margin") {
            KeyValueRow("Materials", format(b.materials, Kind.Isk)); KeyValueRow("Job cost", format(b.job, Kind.Isk)); KeyValueRow("Revenue", format(b.revenue, Kind.Isk))
            Fact("Sells at", b.at.station); KeyValueRow("Sold per day", "%,d".format(Math.round(b.daily)))
            Text("One run with an ME 0 blueprint you own: materials at the cheapest scanned ask, product listed at the best ask.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
    }
}

/** ui/ordersview.js: the pilot's open orders checked against the scan, and how the last 30 days went. */
@Composable
private fun MyOrders(pilotName: String, o: OrdersState, name: (Long, String?) -> String) {
    val c = Echelon.colors
    Text("$pilotName’s open market orders, checked against the last market scan", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    val v = o.view
    if (v == null) { EchelonCard { Text(o.note ?: "Not synced yet.", style = MaterialTheme.typography.bodySmall, color = c.textMuted) }; return }
    o.error?.let { Text("$it Showing the previous orders.", style = MaterialTheme.typography.bodySmall, color = c.danger) }
    if (v.live.isEmpty()) EchelonCard { Text("No open market orders. Orders you place in game show up here after the next sync.", style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
    else EchelonCard(padding = false) {
        v.live.forEachIndexed { i, r ->
            if (i > 0) Hairline()
            ListRow(name(r.type, r.name), supporting = "${if (r.buy) "Buy" else "Sell"} · ${r.place ?: "a structure"} · ${if (r.daysLeft > 0) plural(r.daysLeft, "day") + " left" else "expires today"}",
                meta = when (r.state) {
                    "outbid" -> "Outbid by ${format(r.by ?: 0.0, Kind.Isk)}${if (r.scope == "region") " (a better price elsewhere in the region)" else ""}"
                    "best" -> "Best price"
                    else -> "Not checked: not in the market scan"
                },
                trailing = { Column(horizontalAlignment = Alignment.End) {
                    RollingNumber(r.price, kind = Kind.Isk, style = Echelon.type.num, color = if (r.state == "outbid") c.danger else c.text)
                    Text("${"%,d".format(r.remain)} of ${"%,d".format(r.total)} left", style = Echelon.type.label, color = c.textMuted)
                } }, supportingLines = 2)
        }
    }
    v.history?.let { h ->
        val s = h.summary
        val parts = listOfNotNull(if (s.filled > 0) "${s.filled} filled" else null, if (s.expired > 0) "${s.expired} expired" else null, if (s.cancelled > 0) "${s.cancelled} cancelled" else null)
        val money = listOfNotNull(if (s.sold > 0) "${format(s.sold, Kind.Isk)} sold" else null, if (s.bought > 0) "${format(s.bought, Kind.Isk)} bought" else null)
        Text("Last 30 days: ${if (parts.isEmpty()) "nothing filled or expired" else parts.joinToString() + if (money.isNotEmpty()) " · " + money.joinToString() else ""}", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        if (h.rows.isNotEmpty()) EchelonCard(padding = false) {
            h.rows.forEachIndexed { i, r ->
                if (i > 0) Hairline()
                ListRow(name(r.type, r.name), supporting = "${if (r.buy) "Buy" else "Sell"} · ${r.issued.take(10)} · ${"%,d".format(r.traded)} of ${"%,d".format(r.total)} traded",
                    trailing = { Tag(r.outcome.replaceFirstChar { it.uppercase() }) }, supportingLines = 2)
            }
        }
    }
}
