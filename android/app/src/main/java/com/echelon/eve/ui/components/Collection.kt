package com.echelon.eve.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing

// The list screen (the audit's CollectionScreen): a lazy column, so a list of a thousand rows composes only what is on
// screen. Above it, fixed, an optional search field and a row of filter chips; in it, an optional summary line, then
// the groups, each one card of rows divided by hairlines, under a one-line header that sticks while its rows scroll
// (only when there is more than one group). Loading, empty, failed and "nothing matches" are the shared states.
// Rows don't take part in the screen's staggered entrance: a long list just appears.

/** What a [CollectionScreen] shows in place of its groups, or [Ready] to show them. */
sealed interface CollectionStatus {
    /** The groups; when every group is empty, the inline "nothing matches" row. */
    data object Ready : CollectionStatus

    /** Skeleton rows the height of real ones (56 dp, a 36 dp leading square), in a card under [label]. */
    data class Loading(val label: String, val rows: Int = 6) : CollectionStatus

    /** Nothing at all to list (not a search that found nothing): the shared [EmptyState]. */
    data class Empty(val title: String, val message: String, val icon: ImageVector? = null) : CollectionStatus

    /** Reading failed: the shared [ErrorState], with "Try again" when [onRetry] is set. */
    data class Failed(val title: String, val message: String, val tone: Tone = Tone.Danger, val onRetry: (() -> Unit)? = null) : CollectionStatus
}

/** One block of the list: its header's [title] (the count of [items] on its right) and its rows. [key] is unique among the groups and stable across loads. */
@Immutable
data class CollectionGroup<T>(val key: String, val title: String, val items: List<T>)

/** The search field over the list: the [query], how it changes, and the words shown while it is empty. */
@Immutable
data class CollectionSearch(val query: String, val onQuery: (String) -> Unit, val placeholder: String)

/** A filter chip: its [label] in sentence case, an optional [count] after it ("Positive 9"). */
@Immutable
data class CollectionFilter(val label: String, val selected: Boolean, val onClick: () -> Unit, val count: Int? = null)

/** Where a hairline between rows with a 36 dp avatar starts: under their text. */
val AvatarRowDividerInset = Layout.rowPaddingH + Dimens.avatar + Spacing.md

/**
 * A list screen. [status] decides between the shared states and the [groups]; [row] draws one item, usually a
 * [ListRow] (a row that opens something passes onClick, which gives it its role and its 48 dp target).
 *
 * - [summary]: one line ([SummaryLine]) or a compact hero above the groups; it scrolls with them.
 * - [search] and [filters] stay fixed above the list while it scrolls; they show only once [status] is Ready.
 * - When every group is empty, an inline row says [noMatch] (by default "Nothing for “query”.") with a Clear button
 *   running [onClear] (by default, emptying the search).
 * - [dividerInset]: where the hairline between rows starts (0 for full width, [AvatarRowDividerInset] under avatars).
 * - [onRefresh] adds pull-to-refresh ([EchelonRefreshBox]) over every state; [refreshing] spins its indicator.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T> CollectionScreen(
    status: CollectionStatus,
    groups: List<CollectionGroup<T>>,
    modifier: Modifier = Modifier,
    summary: (@Composable () -> Unit)? = null,
    search: CollectionSearch? = null,
    filters: List<CollectionFilter> = emptyList(),
    noMatch: String? = null,
    onClear: (() -> Unit)? = search?.let { s -> { s.onQuery("") } },
    dividerInset: Dp = 0.dp,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    row: @Composable (T) -> Unit,
) {
    val ready = status == CollectionStatus.Ready
    val controls = ready && (search != null || filters.isNotEmpty())
    val c = Echelon.colors
    val shown = remember(groups) { groups.filter { it.items.isNotEmpty() } }
    val query = search?.query?.trim().orEmpty()
    val nothing = noMatch ?: if (query.isNotEmpty()) "Nothing for “$query”." else "Nothing matches these filters."
    Column(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))) {
        if (controls) CollectionControls(search, filters)
        val list: @Composable () -> Unit = {
            LazyColumn(
                Modifier.fillMaxSize(), state = state,
                contentPadding = PaddingValues(start = Layout.gutter, end = Layout.gutter, top = if (controls) Spacing.xs else Layout.pageTop, bottom = Layout.pageBottom),
            ) {
                if (summary != null) item(key = "summary", contentType = "summary") {
                    Box(Modifier.fillMaxWidth().padding(bottom = Layout.itemGap)) { summary() }
                }
                when (status) {
                    is CollectionStatus.Loading -> item(key = "loading", contentType = "state") { SkeletonCard(status.label, status.rows) }
                    is CollectionStatus.Empty -> item(key = "empty", contentType = "state") { EmptyState(status.message, title = status.title, icon = status.icon) }
                    is CollectionStatus.Failed -> item(key = "failed", contentType = "state") {
                        val retry = status.onRetry
                        ErrorState(status.title, status.message, tone = status.tone, action = { if (retry != null) SecondaryButton("Try again", retry) })
                    }
                    CollectionStatus.Ready -> if (shown.isEmpty()) {
                        item(key = "no-match", contentType = "no-match") { NoMatchRow(nothing, onClear) }
                    } else {
                        val headers = shown.size > 1
                        shown.forEachIndexed { g, group ->
                            if (headers) {
                                if (g > 0) item(key = "gap:${group.key}", contentType = "gap") { Spacer(Modifier.height(Layout.itemGap)) }
                                // `_ ->` names the overload that passes the header's index (foundation 1.8+), so it can't clash with the older one.
                                stickyHeader(key = "header:${group.key}", contentType = "header") { _ ->
                                    SectionHeaderBar(group.title, Modifier.background(c.bg), count = group.items.size)
                                }
                            }
                            groupRows(group, dividerInset, row)
                        }
                    }
                }
            }
        }
        if (onRefresh != null) EchelonRefreshBox(refreshing, onRefresh, Modifier.weight(1f).fillMaxWidth()) { list() }
        else Box(Modifier.weight(1f).fillMaxWidth()) { list() }
    }
}

/** One group's rows: each a lazy item drawing its slice of the group's card. */
private fun <T> LazyListScope.groupRows(group: CollectionGroup<T>, dividerInset: Dp, row: @Composable (T) -> Unit) {
    val last = group.items.lastIndex
    itemsIndexed(group.items, key = { i, _ -> "${group.key}#$i" }, contentType = { _, _ -> "row" }) { i, item ->
        CardSlice(first = i == 0, last = i == last, dividerInset = dividerInset) { row(item) }
    }
}

/**
 * One row's slice of a card: the card's surface-1 ground and 1 dp line border (the rounded corners only on the first
 * and last slice), and a hairline on top from [dividerInset] for every slice but the first. The rows of one group so
 * read as one [EchelonCard] while each composes on its own. The row is read as one by TalkBack.
 */
@Composable
private fun CardSlice(first: Boolean, last: Boolean, dividerInset: Dp, content: @Composable () -> Unit) {
    val c = Echelon.colors
    Box(
        Modifier.fillMaxWidth().clipToBounds().drawWithContent {
            val stroke = 1.dp.toPx()
            val r = Radii.panel.toPx()
            // An open edge runs past the slice and is clipped, so only the closed edges show their corners.
            val over = r + stroke
            val top = if (first) 0f else -over
            val bottom = if (last) size.height else size.height + over
            val corner = CornerRadius(r)
            drawRoundRect(c.surface1, topLeft = Offset(0f, top), size = Size(size.width, bottom - top), cornerRadius = corner)
            if (!first) drawLine(c.line, Offset(dividerInset.toPx(), stroke / 2), Offset(size.width, stroke / 2), stroke)
            drawContent()
            drawRoundRect(c.line, topLeft = Offset(stroke / 2, top + stroke / 2), size = Size(size.width - stroke, bottom - top - stroke), cornerRadius = corner, style = Stroke(stroke))
        }.semantics(mergeDescendants = true) {},
    ) { content() }
}

/** The fixed controls over the list: the search field, then the chips on one line that scrolls sideways to the screen's edges. */
@Composable
private fun CollectionControls(search: CollectionSearch?, filters: List<CollectionFilter>) {
    Column(Modifier.fillMaxWidth().padding(top = Layout.pageTop)) {
        if (search != null) SearchField(search.query, search.onQuery, search.placeholder, Modifier.fillMaxWidth().padding(horizontal = Layout.gutter))
        if (filters.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Layout.gutter), horizontalArrangement = Arrangement.spacedBy(Layout.itemGap)) {
                filters.forEach { f -> ChoiceChip(if (f.count != null) "${f.label} ${f.count}" else f.label, f.selected, f.onClick) }
            }
        }
    }
}

/**
 * A search field 48 dp tall: a flat surface-1 box with a line border (steel while focused), the search icon, the
 * [placeholder] while empty (no floating label), and a 48 dp "Clear search" button once there is a query. The
 * keyboard's search key closes the keyboard: the list filters as you type.
 */
@Composable
fun SearchField(query: String, onQuery: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focus = LocalFocusManager.current
    val shape = RoundedCornerShape(Radii.control)
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        modifier = modifier.heightIn(min = Dimens.searchField),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.text),
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        interactionSource = interaction,
        cursorBrush = SolidColor(c.accent),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = Dimens.searchField).clip(shape).background(c.surface1)
                    .border(1.dp, if (focused) c.accent else c.line, shape).padding(start = Spacing.md),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Icon(EchelonIcons.Search, null, Modifier.size(Dimens.iconSmall), tint = c.textMuted)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(EchelonIcons.Close, "Clear search", Modifier.size(Dimens.iconSmall), tint = c.textMuted) }
                else Spacer(Modifier.width(Spacing.xs))
            }
        },
    )
}

/** A list screen's one summary line (13/18, muted), above its groups; a [tone] for a line that warns. */
@Composable
fun SummaryLine(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Neutral) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = if (tone == Tone.Neutral) Echelon.colors.textMuted else tone.color())
}

/** "Nothing for “x”." in a row of the list, with Clear: a search that found nothing is not an empty screen. */
@Composable
private fun NoMatchRow(text: String, onClear: (() -> Unit)?) {
    val c = Echelon.colors
    CardSlice(first = true, last = true, dividerInset = 0.dp) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).padding(start = Layout.rowPaddingH, end = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Icon(EchelonIcons.Search, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint)
            Text(text, Modifier.weight(1f).padding(vertical = Layout.rowPaddingV).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
            if (onClear != null) LinkButton("Clear", onClear)
        }
    }
}

/** Loading: [label], then a card of [rows] skeleton rows as tall as the real ones, so nothing jumps when they arrive. */
@Composable
private fun SkeletonCard(label: String, rows: Int) {
    val c = Echelon.colors
    val widths = listOf(1f, .92f, .84f, .7f, .96f)
    Column(Modifier.fillMaxWidth().semantics { contentDescription = label }, verticalArrangement = Arrangement.spacedBy(Layout.itemGap)) {
        Text(label, style = Echelon.type.label, color = c.textMuted)
        EchelonCard(padding = false) {
            repeat(rows) { i ->
                if (i > 0) Hairline()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(Dimens.avatar).clip(RoundedCornerShape(Radii.control)).shimmer())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val w = widths[i % widths.size] * .8f
                        Box(Modifier.fillMaxWidth(w).height(12.dp).clip(RoundedCornerShape(Radii.chip)).shimmer())
                        Box(Modifier.fillMaxWidth(w * .55f).height(10.dp).clip(RoundedCornerShape(Radii.chip)).shimmer())
                    }
                }
            }
        }
    }
}
