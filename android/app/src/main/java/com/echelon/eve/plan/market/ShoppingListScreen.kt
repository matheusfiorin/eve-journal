package com.echelon.eve.plan.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.TypeIcon
import com.echelon.eve.ui.format.Kind
import com.echelon.eve.ui.format.format
import com.echelon.eve.ui.format.isk
import com.echelon.eve.ui.format.iskShort
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing
import kotlin.math.roundToInt

/**
 * The shopping list: what the whole list costs at each hub, bought from the cheapest sell orders, then each item with
 * its units and its cost at each hub. A hub that can't supply every unit says which items fall short.
 */
@Composable
internal fun ShoppingListPage(ui: MarketUi, catalog: MarketCatalog, actions: MarketActions) {
    val c = Echelon.colors
    if (ui.list.isEmpty()) {
        EmptyState("Open an item’s prices and tap Add to shopping list. The list adds up what everything costs at ${ui.hubs.joinToString(" and ") { it.label }}.", title = "Your shopping list is empty", icon = EchelonIcons.Logbook)
        return
    }
    fun name(type: Long) = catalog.item(type)?.name ?: "Item $type"
    val totals = ui.hubs.map { HubTotal.of(it, ui.list, ui.books) }
    SectionHeader("Total", subtitle = "From the cheapest sell orders")
    EchelonCard {
        totals.forEachIndexed { i, t ->
            if (i > 0) Hairline()
            Total(t, ::name)
        }
    }
    cheaperLine(totals)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.text) }
    SectionHeader("Items", count = ui.list.size)
    EchelonCard(padding = false) {
        ui.list.forEachIndexed { i, line ->
            if (i > 0) Hairline()
            // Keyed by item, so removing a line doesn't hand its field (and what was typed there) to the next one.
            key(line.type) { Line(line, catalog.item(line.type), name(line.type), ui.hubs, ui.books[line.type].orEmpty(), actions) }
        }
    }
    val reading = ui.list.any { l -> ui.books[l.type].orEmpty().values.any { it == BookState.Loading } }
    SecondaryButton("Refresh prices", actions.onRefreshList, enabled = !reading)
}

/** "Jita 4-4 is 12% cheaper for the whole list", when every hub priced every unit. */
internal fun cheaperLine(totals: List<HubTotal>): String? {
    if (totals.size < 2 || totals.any { !it.complete || it.cost <= 0 }) return null
    val sorted = totals.sortedBy { it.cost }
    val low = sorted.first(); val high = sorted.last()
    val percent = ((high.cost - low.cost) / high.cost * 100).roundToInt()
    return if (percent == 0) "The whole list costs about the same at ${totals.joinToString(" and ") { it.hub.label }}."
    else "${low.hub.label} is $percent% cheaper than ${high.hub.label} for the whole list."
}

@Composable
private fun Total(t: HubTotal, name: (Long) -> String) {
    val c = Echelon.colors
    val priced = t.loading == 0 && t.cost > 0
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.hub.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.text)
            Text(
                when { t.loading > 0 -> "Reading…"; priced -> isk(t.cost); else -> "—" },
                style = Echelon.type.num, color = c.text,
            )
        }
        t.short.forEach { (line, fill) -> Note("${name(line.type)}: only ${units(fill.filled)} of ${units(line.units)} on sale") }
        if (t.notSold.isNotEmpty()) Note("Not sold here: ${t.notSold.joinToString(", ") { name(it.type) }}")
        if (t.failed.isNotEmpty()) Note("Didn’t load: ${t.failed.joinToString(", ") { name(it.type) }}. Refresh prices tries again.")
        if (priced && !t.complete) Note("The total covers only what is on sale here.")
    }
}

@Composable
private fun Line(line: ShoppingLine, item: CatalogItem?, name: String, hubs: List<MarketHub>, books: Map<String, BookState>, actions: MarketActions) {
    val c = Echelon.colors
    // The name gets the full width: implant names run long and differ only at the end (MX-1001, MX-1003).
    Column(Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.xs, top = Spacing.sm, bottom = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(
            Modifier.fillMaxWidth().padding(end = Spacing.sm).then(if (item != null) Modifier.clickable(role = Role.Button) { actions.onItem(item) } else Modifier),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically,
        ) {
            TypeIcon(line.type, size = 32.dp, name = name)
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(hubs.joinToString(" · ") { hub -> lineCost(hub, line, books[hub.key]) }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            Quantity(line.units, name) { actions.onUnits(line.type, it) }
            IconButton({ actions.onRemove(line.type) }) { Icon(EchelonIcons.Close, "Remove $name", Modifier.size(18.dp), tint = c.textMuted) }
        }
    }
}

/** One hub's cost for one line, short: "Jita 4-4 12.4M", "Thera 7.8M for 2", "Thera not sold". */
internal fun lineCost(hub: MarketHub, line: ShoppingLine, state: BookState?): String = when (state) {
    null, BookState.Loading -> "${hub.label} …"
    BookState.Failed -> "${hub.label} not loaded"
    is BookState.Ready -> {
        val fill = HubFill.of(state.book, line.units)
        when {
            fill.notSold -> "${hub.label} not sold"
            fill.short > 0 -> "${hub.label} ${iskShort(fill.cost)} for ${units(fill.filled)}"
            else -> "${hub.label} ${iskShort(fill.cost)}"
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted)

private fun units(n: Long) = format(n.toDouble(), Kind.Count)

/** The units wanted. A blank or zero field isn't saved, so the line keeps its last units until a number is typed. */
@Composable
private fun Quantity(units: Long, name: String, onUnits: (Long) -> Unit) {
    val c = Echelon.colors
    var text by remember(units) { mutableStateOf(units.toString()) }
    OutlinedTextField(
        text,
        { typed ->
            val digits = typed.filter(Char::isDigit).take(10)
            val wanted = digits.toLongOrNull()?.takeIf { it > 0 }
            // Past the most the list keeps, the field shows that most, the units the total is priced for.
            text = if (wanted != null && wanted > ShoppingStore.MAX_UNITS) ShoppingStore.MAX_UNITS.toString() else digits
            wanted?.coerceAtMost(ShoppingStore.MAX_UNITS)?.let(onUnits)
        },
        Modifier.width(96.dp).semantics { contentDescription = "Units of $name" },
        singleLine = true, label = { Text("Units") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text),
    )
}
