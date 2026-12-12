package com.echelon.eve.plan.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.echelon.eve.plan.PlanPage
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.TypeIcon
import com.echelon.eve.ui.format.Kind
import com.echelon.eve.ui.format.format
import com.echelon.eve.ui.format.isk
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the Market screen does when tapped; the route wires these to a [MarketBrowser]. */
data class MarketActions(
    val onQuery: (String) -> Unit = {},
    val onGroup: (CatalogGroup) -> Unit = {},
    val onItem: (CatalogItem) -> Unit = {},
    val onCrumb: (Int) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onRefresh: (Long) -> Unit = {},
    val onOpenList: () -> Unit = {},
    val onAdd: (Long) -> Unit = {},
    val onUnits: (type: Long, units: Long) -> Unit = { _, _ -> },
    val onRemove: (Long) -> Unit = {},
    val onRefreshList: () -> Unit = {},
)

/**
 * The Market screen: a search field over a breadcrumb and the current page (the top-level market groups, a group's
 * subgroups and items, one item's price at each hub, or the shopping list). Search replaces the page while it has a query.
 */
@Composable
fun MarketScreen(ui: MarketUi, actions: MarketActions, modifier: Modifier = Modifier, scroll: Boolean = true, zone: ZoneId = ZoneId.systemDefault()) = PlanPage(modifier, scroll) {
    val c = Echelon.colors
    OutlinedTextField(
        ui.query, actions.onQuery, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Search market items") },
        leadingIcon = { Icon(EchelonIcons.Search, null, Modifier.size(18.dp), tint = c.textMuted) },
        trailingIcon = { if (ui.query.isNotEmpty()) IconButton({ actions.onQuery("") }) { Icon(EchelonIcons.Close, "Clear search", Modifier.size(18.dp), tint = c.textMuted) } },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text),
    )
    val catalog = ui.catalog
    val itemPage = (ui.page as? MarketPage.Item)?.takeIf { !ui.inSearch }
    when {
        // An item opened from a link shows its prices even while the list is still loading.
        itemPage != null -> { Breadcrumb(ui.stack, actions.onCrumb); Item(ui, itemPage, actions, zone) }
        catalog == null && ui.note != null -> ErrorState("Market not loaded", ui.note) { SecondaryButton("Try again", actions.onRetry) }
        catalog == null -> SkeletonRows(rows = 6, label = "Reading the market list…")
        ui.inSearch -> SearchResults(ui, catalog, actions)
        else -> {
            Breadcrumb(ui.stack, actions.onCrumb)
            when (val page = ui.page) {
                MarketPage.Groups -> Groups(ui, catalog, actions)
                MarketPage.ShoppingList -> ShoppingListPage(ui, catalog, actions)
                is MarketPage.Group -> Group(catalog, page.id, actions)
                is MarketPage.Item -> Unit
            }
        }
    }
}

@Composable
private fun Breadcrumb(stack: List<MarketPage>, onCrumb: (Int) -> Unit) {
    if (stack.size < 2) return
    val c = Echelon.colors
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        stack.forEachIndexed { i, page ->
            if (i > 0) Icon(EchelonIcons.Chevron, null, Modifier.size(14.dp), tint = c.textFaint)
            if (i == stack.lastIndex) Text(page.title, style = MaterialTheme.typography.labelLarge, color = c.text, maxLines = 1)
            else Box(
                Modifier.clip(CircleShape).clickable(role = Role.Button) { onCrumb(i) }
                    .defaultMinSize(minWidth = Spacing.touch, minHeight = Spacing.touch).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Text(page.title, style = MaterialTheme.typography.labelLarge, color = c.accent, maxLines = 1) }
        }
    }
}

@Composable
private fun <T> Rows(rows: List<T>, row: @Composable (T) -> Unit) {
    EchelonCard(padding = false) {
        rows.forEachIndexed { i, r ->
            if (i > 0) Hairline()
            row(r)
        }
    }
}

@Composable
private fun Groups(ui: MarketUi, catalog: MarketCatalog, actions: MarketActions) {
    val roots = catalog.roots()
    val listed = ui.list.size
    EchelonCard(padding = false) {
        ListRow(
            "Shopping list",
            supporting = if (listed == 0) "Add items from their prices" else "${format(listed.toDouble(), Kind.Count)} ${if (listed == 1) "item" else "items"} · total at ${MarketHub.ALL.joinToString(" and ") { it.label }}",
            leading = { Icon(EchelonIcons.Logbook, null, Modifier.size(24.dp), tint = Echelon.colors.accent) },
            onClick = actions.onOpenList,
        )
    }
    SectionHeader("Market groups", subtitle = "${format(catalog.items.size.toDouble(), Kind.Count)} items, priced at ${MarketHub.ALL.joinToString(" and ") { it.label }}")
    if (roots.isEmpty()) { EmptyState("The market list came back empty.", title = "Nothing here", icon = EchelonIcons.Search); return }
    Rows(roots) { g -> ListRow(g.name, onClick = { actions.onGroup(g) }) }
}

@Composable
private fun Group(catalog: MarketCatalog, id: Int, actions: MarketActions) {
    val subgroups = catalog.subgroups(id)
    val items = catalog.itemsIn(id)
    if (subgroups.isEmpty() && items.isEmpty()) { EmptyState("This group has no items on the market.", title = "Nothing here", icon = EchelonIcons.Search); return }
    if (subgroups.isNotEmpty()) Rows(subgroups) { g -> ListRow(g.name, onClick = { actions.onGroup(g) }) }
    if (items.isNotEmpty()) {
        if (subgroups.isNotEmpty()) SectionHeader("Items", count = items.size)
        Rows(items) { item -> ListRow(item.name, leading = { TypeIcon(item.id, size = 32.dp, name = item.name) }, onClick = { actions.onItem(item) }, titleLines = 2) }
    }
}

@Composable
private fun SearchResults(ui: MarketUi, catalog: MarketCatalog, actions: MarketActions) {
    if (ui.hits.isEmpty()) {
        EmptyState("Try part of the name, like “highwall” or “MX-1003”, or browse the groups.", title = "No match for “${ui.query.trim()}”", icon = EchelonIcons.Search)
        return
    }
    Rows(ui.hits) { item ->
        val where = catalog.path(item.group).takeLast(2).joinToString(" › ") { it.name }
        // Item names run long and differ at the end (MX-1001, MX-1003), so they get two lines.
        ListRow(item.name, supporting = where.ifEmpty { null }, leading = { TypeIcon(item.id, size = 32.dp, name = item.name) }, onClick = { actions.onItem(item) }, titleLines = 2)
    }
}

@Composable
private fun Item(ui: MarketUi, page: MarketPage.Item, actions: MarketActions, zone: ZoneId) {
    val c = Echelon.colors
    val catalog = ui.catalog
    val item = catalog?.item(page.id)
    EchelonCard {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            TypeIcon(page.id, size = 48.dp, contentDescription = page.title)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item?.name ?: page.title, style = MaterialTheme.typography.titleMedium, color = c.text)
                val where = if (catalog != null && item != null) catalog.path(item.group).joinToString(" › ") { it.name } else ""
                if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            }
        }
    }
    val line = ui.onList(page.id)
    when {
        line != null -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Tag("On your list", tone = Tone.Accent)
            Text("${format(line.units.toDouble(), Kind.Count)} ${if (line.units == 1L) "unit" else "units"}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            LinkButton("Open list", actions.onOpenList)
        }
        ui.listFull -> Text("Your shopping list is full (${ShoppingStore.MAX_LINES} items).", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        else -> SecondaryButton("Add to shopping list", { actions.onAdd(page.id) }, leading = { Icon(EchelonIcons.Plus, null, Modifier.size(16.dp)) })
    }
    val quotes = ui.quotes[page.id].orEmpty()
    val history = ui.history[page.id].orEmpty()
    MarketInsights.cheaper(quotes.values.mapNotNull { (it as? QuoteState.Ready)?.quote })?.let { ch ->
        Text("${ch.hub.label} sells it ${ch.percent}% cheaper than ${ch.other.label}.", style = MaterialTheme.typography.bodyMedium, color = c.text)
    }
    ui.hubs.forEach { hub -> HubCard(hub, quotes[hub.key] ?: QuoteState.Loading, history[hub.key], zone) }
    SecondaryButton("Refresh prices", { actions.onRefresh(page.id) }, enabled = quotes.values.none { it is QuoteState.Loading })
}

@Composable
private fun HubCard(hub: MarketHub, state: QuoteState, history: HistoryState?, zone: ZoneId) {
    val c = Echelon.colors
    val quote = (state as? QuoteState.Ready)?.quote
    val summary = (history as? HistoryState.Ready)?.summary
    SectionHeader(hub.label, trailing = quote?.let { "Read ${readAt(it.at, zone)}" })
    when (state) {
        QuoteState.Loading -> SkeletonRows(rows = 3, label = "Reading ${hub.label}…")
        is QuoteState.Failed -> ErrorState("Not loaded", state.note, tone = Tone.Warn)
        is QuoteState.Ready -> EchelonCard {
            val q = state.quote
            if (q.empty) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    Tag("No orders", tone = Tone.Warn)
                    Text("Nobody is buying or selling this here right now.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                }
                return@EchelonCard
            }
            KeyValueRow("Sell from", q.bestSell?.let { isk(it) } ?: "No sell orders", numeric = true)
            if (q.bestSell != null) KeyValueRow("Units near that price", format(q.sellNearBest.toDouble(), Kind.Count), numeric = true)
            KeyValueRow("Buy up to", q.bestBuy?.let { isk(it) } ?: "No buy orders", numeric = true)
            if (q.bestBuy != null) KeyValueRow("Units wanted near that price", format(q.buyNearBest.toDouble(), Kind.Count), numeric = true)
            KeyValueRow("Orders", "${q.sellOrders} sell · ${q.buyOrders} buy", numeric = true)
        }
    }
    if (MarketInsights.thin(quote, summary)) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Tag("Thin market", tone = Tone.Warn)
        Text("Few orders or little trading here: the price may not hold for many units.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    }
    when (history) {
        null -> Unit
        HistoryState.Loading -> Text("Reading the last 30 days…", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
        HistoryState.Failed -> Text("The last 30 days didn’t load. Refresh prices tries again.", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
        is HistoryState.Ready -> History(hub, history.summary)
    }
}

/**
 * The last 30 days in the hub's region: average price and units traded, over a line of daily prices on volume bars.
 * Each day sits at its place on the calendar, so days without trades show as gaps.
 */
@Composable
private fun History(hub: MarketHub, s: HistorySummary) {
    val c = Echelon.colors
    EchelonCard {
        Text("Last 30 days · ${hub.historyScope}", style = Echelon.type.label, color = c.textMuted)
        if (s.days.isEmpty()) { Text("Nothing traded in the last 30 days.", style = MaterialTheme.typography.bodySmall, color = c.textMuted); return@EchelonCard }
        KeyValueRow("Average price", s.average30?.let { isk(it) } ?: "—", numeric = true)
        KeyValueRow("Units traded", "${format(s.units30.toDouble(), Kind.Count)} (${perDay(s.dailyVolume30)} a day; last 7 days ${perDay(s.dailyVolume7)})", numeric = true)
        val end = s.end
        val line = c.accent; val bars = c.surface3
        val label = "Daily average price from ${isk(s.days.minOf { it.average })} to ${isk(s.days.maxOf { it.average })}"
        Canvas(Modifier.fillMaxWidth().height(72.dp).semantics { contentDescription = label }) {
            val step = size.width / CHART_DAYS
            fun slot(d: HistoryDay, i: Int): Int = end?.let { e -> runCatching { (CHART_DAYS - 1 - ChronoUnit.DAYS.between(LocalDate.parse(d.date), e)).toInt() }.getOrNull() } ?: i
            val maxVolume = s.days.maxOf { it.volume }.coerceAtLeast(1)
            val lo = s.days.minOf { it.average }; val hi = s.days.maxOf { it.average }
            val span = (hi - lo).takeIf { it > 0 } ?: 1.0
            val pad = 4.dp.toPx()
            s.days.forEachIndexed { i, d ->
                val h = size.height * .38f * (d.volume.toFloat() / maxVolume)
                drawRect(bars, Offset(slot(d, i) * step + step * .15f, size.height - h), Size(step * .7f, h))
            }
            val path = Path()
            s.days.forEachIndexed { i, d ->
                val x = slot(d, i) * step + step / 2
                // A flat price draws across the middle of the line's band.
                val share = if (hi > lo) ((d.average - lo) / span).toFloat() else .5f
                val y = pad + (size.height * .55f - pad) * (1 - share)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, line, style = Stroke(width = 2.dp.toPx()))
        }
    }
}

private const val CHART_DAYS = 30

/** Units a day: one decimal under ten, so a quiet market doesn't round to nothing. */
private fun perDay(v: Double): String = if (v < 10) String.format(Locale.ROOT, "%.1f", v) else format(v, Kind.Count)

private val READ_AT = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private fun readAt(at: Long, zone: ZoneId): String = READ_AT.format(Instant.ofEpochMilli(at).atZone(zone))
