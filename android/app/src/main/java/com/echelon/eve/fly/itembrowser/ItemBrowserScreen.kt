package com.echelon.eve.fly.itembrowser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.echelon.eve.fly.FlyPage
import com.echelon.eve.fly.skillbrowser.romanLevel
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.TypeArt
import com.echelon.eve.ui.components.TypeIcon
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing

/** What the item browser does when tapped; the route wires these to an [ItemBrowser]. */
data class ItemBrowserActions(
    val onQuery: (String) -> Unit = {},
    val onCategory: (Category) -> Unit = {},
    val onGroup: (Group) -> Unit = {},
    val onItem: (Long, String) -> Unit = { _, _ -> },
    val onHit: (SearchHit) -> Unit = {},
    val onCrumb: (Int) -> Unit = {},
    val onRetry: () -> Unit = {},
    /** Opens the item's prices at Jita 4-4 and Thera; null hides the button (no market screen to open). */
    val onMarket: ((Long) -> Unit)? = null,
)

/**
 * The item database: a search field over a breadcrumb and the current page (categories, a category's groups, a
 * group's items or one item). Pages slide in the direction of travel; search replaces the page while it has a query.
 */
@Composable
fun ItemBrowserScreen(ui: ItemBrowserUi, actions: ItemBrowserActions, modifier: Modifier = Modifier) = FlyPage(modifier) {
    val c = Echelon.colors
    OutlinedTextField(
        ui.query, actions.onQuery, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Search items, groups, categories") },
        leadingIcon = { Icon(EchelonIcons.Search, null, Modifier.size(18.dp), tint = c.textMuted) },
        trailingIcon = { if (ui.query.isNotEmpty()) IconButton({ actions.onQuery("") }) { Icon(EchelonIcons.Close, "Clear search", Modifier.size(18.dp), tint = c.textMuted) } },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text),
    )
    if (ui.inSearch) {
        SearchResults(ui, actions)
        return@FlyPage
    }
    Breadcrumb(ui.stack, actions.onCrumb)
    AnimatedContent(
        targetState = ui.stack.size to ui.page,
        transitionSpec = {
            val forward = targetState.first >= initialState.first
            (slideInHorizontally { w -> if (forward) w / 4 else -w / 4 } + fadeIn()) togetherWith
                (slideOutHorizontally { w -> if (forward) -w / 4 else w / 4 } + fadeOut())
        },
        label = "item-page",
    ) { (_, page) ->
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) { Page(ui, page, actions) }
    }
}

@Composable
private fun Page(ui: ItemBrowserUi, page: ItemPage, actions: ItemBrowserActions) {
    val note = ui.note.takeIf { ui.page == page }
    val loading = ui.loading && ui.page == page
    when {
        loading -> SkeletonRows(rows = 6, label = "Reading ${page.title}…")
        note != null -> ErrorState("Not loaded", note) { SecondaryButton("Try again", actions.onRetry) }
        else -> when (page) {
            ItemPage.Categories -> Categories(ui.categories.orEmpty(), actions)
            is ItemPage.Groups -> Groups(ui.groups[page.categoryId].orEmpty(), actions)
            is ItemPage.Items -> Items(ui.items[page.groupId].orEmpty(), actions)
            is ItemPage.Detail -> ui.details[page.typeId]?.let { Detail(it, ui.trained, actions) }
        }
    }
}

@Composable
private fun Breadcrumb(stack: List<ItemPage>, onCrumb: (Int) -> Unit) {
    if (stack.size < 2) return
    val c = Echelon.colors
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        stack.forEachIndexed { i, page ->
            if (i > 0) Icon(EchelonIcons.Chevron, null, Modifier.size(14.dp), tint = c.textFaint)
            val last = i == stack.lastIndex
            // A crumb draws as a label but takes a 48 dp target, so a thumb can step back without hunting.
            if (last) Text(page.title, style = MaterialTheme.typography.labelLarge, color = c.text, maxLines = 1)
            else Box(
                Modifier.clip(CircleShape).clickable(role = Role.Button) { onCrumb(i) }
                    .defaultMinSize(minWidth = Spacing.touch, minHeight = Spacing.touch).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Text(page.title, style = MaterialTheme.typography.labelLarge, color = c.accent, maxLines = 1) }
        }
    }
}

@Composable
private fun <T> RowList(rows: List<T>, empty: String, row: @Composable (T) -> Unit) {
    if (rows.isEmpty()) { EmptyState(empty, title = "Nothing here", icon = EchelonIcons.Search); return }
    EchelonCard(padding = false) {
        rows.forEachIndexed { i, r ->
            if (i > 0) Hairline()
            row(r)
        }
    }
}

@Composable
private fun Categories(list: List<Category>, actions: ItemBrowserActions) {
    SectionHeader("Categories", subtitle = "${list.size} in EVE's item database")
    RowList(list, "EVE listed no categories.") { cat ->
        ListRow(cat.name, supporting = plural(cat.groupIds.size, "group"), onClick = { actions.onCategory(cat) })
    }
}

@Composable
private fun Groups(list: List<Group>, actions: ItemBrowserActions) =
    RowList(list, "This category has no published groups.") { g ->
        ListRow(g.name, supporting = plural(g.typeIds.size, "type"), onClick = { actions.onGroup(g) })
    }

@Composable
private fun Items(list: List<ItemRow>, actions: ItemBrowserActions) =
    RowList(list, "This group has no published items.") { item ->
        ListRow(item.name, leading = { TypeIcon(item.id, size = 32.dp, name = item.name) }, onClick = { actions.onItem(item.id, item.name) })
    }

@Composable
private fun SearchResults(ui: ItemBrowserUi, actions: ItemBrowserActions) {
    when {
        ui.searching && ui.hits.isEmpty() -> SkeletonRows(rows = 4, label = "Searching…")
        ui.hits.isEmpty() -> EmptyState(
            "Search covers what you have opened here and exact item names. Try the full name, or open its category first.",
            title = "No match for “${ui.query.trim()}”", icon = EchelonIcons.Search,
        )
        else -> RowList(ui.hits, "") { hit ->
            val icon: (@Composable () -> Unit)? = if (hit.kind == HitKind.Item) { { TypeIcon(hit.id, size = 32.dp, name = hit.name) } } else null
            ListRow(
                hit.name, supporting = hit.context,
                leading = icon,
                trailing = { Tag(hit.kind.name, tone = if (hit.kind == HitKind.Item) Tone.Accent else Tone.Neutral) },
                onClick = { actions.onHit(hit) },
            )
        }
    }
}

@Composable
private fun Detail(d: ItemDetail, trained: Map<Long, Int>, actions: ItemBrowserActions) {
    val c = Echelon.colors
    EchelonCard {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            TypeIcon(d.id, size = 64.dp, contentDescription = d.name, art = d.category?.let { TypeArt.ofCategory(it.id) } ?: TypeArt.guess(d.name))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(d.name, style = MaterialTheme.typography.titleMedium, color = c.text)
                val where = listOfNotNull(d.group?.name, d.category?.name).joinToString(" · ")
                if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            }
        }
        if (d.marketPath.isNotEmpty()) Text("Market: " + d.marketPath.joinToString(" › "), style = Echelon.type.label, color = c.textFaint)
        if (d.description.isNotBlank()) Text(d.description, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        d.group?.let { g -> SecondaryButton("More in ${g.name}", { actions.onGroup(g) }) }
        // Only an item on the market has a price there.
        val market = actions.onMarket
        if (market != null && d.marketPath.isNotEmpty()) SecondaryButton("Market prices", { market(d.id) })
    }
    if (d.requiredSkills.isNotEmpty()) {
        SectionHeader("Required skills")
        EchelonCard {
            d.requiredSkills.forEach { s -> SkillLine(s, trained) }
        }
    }
    if (d.basics.isNotEmpty()) {
        SectionHeader("Basics")
        EchelonCard(padding = true) { d.basics.forEach { KeyValueRow(it.label, it.value, numeric = true) } }
    }
    if (d.attributes.isNotEmpty()) {
        SectionHeader("Attributes", subtitle = plural(d.attributes.size, "attribute"))
        EchelonCard(padding = true) { d.attributes.forEach { KeyValueRow(it.label, it.value, numeric = true) } }
    }
}

@Composable
private fun SkillLine(s: RequiredSkill, trained: Map<Long, Int>) {
    val c = Echelon.colors
    // With no pilot's skills read, the line says what is needed without judging it.
    val have = trained[s.skillId]
    val met = have != null && have >= s.level
    val dot = when { trained.isEmpty() -> c.textFaint; met -> c.accent; else -> c.danger }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text("${s.name} ${romanLevel(s.level)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.text)
        if (trained.isNotEmpty()) Text(if (met) "Trained" else "You have ${romanLevel(have ?: 0)}", style = MaterialTheme.typography.bodySmall, color = if (met) c.textMuted else c.danger)
    }
}

private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"
