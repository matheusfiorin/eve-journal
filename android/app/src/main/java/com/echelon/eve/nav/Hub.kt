package com.echelon.eve.nav

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.api.Problem
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EchelonRefreshBox
import com.echelon.eve.ui.components.EchelonStripes
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.NavRow
import com.echelon.eve.ui.components.NavRowDividerInset
import com.echelon.eve.ui.components.PageSection
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.motion.HapticMoment
import com.echelon.eve.ui.motion.NoEntrance
import com.echelon.eve.ui.motion.StaggerRoot
import com.echelon.eve.ui.motion.entrance
import com.echelon.eve.ui.motion.rememberHaptics
import com.echelon.eve.ui.motion.sharedContainer
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Spacing

/** The shared-element key that links a hub row to its open sub-screen (a container transform). */
fun subKey(destination: Destination, key: String) = "sub:${destination.name}:$key"

/** Hub rows grow no wider than this on tablets and in landscape; the ground fills the rest. */
private val HubMaxWidth = Spacing.maxContent

/**
 * A tab's root. With a home ([FeatureRegistry.home]: Fly's Cockpit, Corp's console) it is that screen
 * ([DestinationHome]); otherwise the hub: the tab's title on one line, any sign-in or outage banner, then its
 * registered sub-screens as sections of rows ([hubBlocks]: a SectionHeader over a flush card of NavRows, hairlines
 * between them; a feature's own card where it registered one). Sections enter in a stagger; pull down to refresh
 * everything.
 */
@Composable
fun DestinationHub(destination: Destination, state: ShellState, actions: ShellActions, registry: FeatureRegistry, open: (Destination, String, String?) -> Unit, contentPadding: PaddingValues = PaddingValues()) {
    val home = registry.home(destination)
    if (home != null) return DestinationHome(destination, home, state, actions, registry, open, contentPadding)
    val blocks = hubBlocks(registry.entries(destination, state.selected))
    val ctx = ScreenContext(state.selected, null, open, {})
    val refresh = rememberRefresh(state, actions)
    StaggerRoot("hub:${destination.name}") {
        EchelonRefreshBox(isRefreshing = state.sync.syncing, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = Layout.pageTop + contentPadding.calculateTopPadding(), bottom = Layout.pageBottom + contentPadding.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(Layout.blockGap), horizontalAlignment = Alignment.CenterHorizontally) {
                val column = Modifier.widthIn(max = HubMaxWidth).fillMaxWidth().padding(horizontal = Layout.gutter)
                item("title") { TabTitle(destination, column) }
                if (hasBanner(state)) item("banner") { Banner(state, actions, column) }
                if (blocks.isEmpty()) item("empty") { EmptyState("Nothing here yet.", column) }
                itemsIndexed(blocks, key = { _, it -> it.key }) { i, block ->
                    // Sections read [Layout.sectionGap] apart; the first sits a block's gap under the title.
                    Box(column.padding(top = if (i == 0) 0.dp else Layout.sectionGap - Layout.blockGap).entrance(i + 1)) {
                        NoEntrance {
                            when (block) {
                                is HubBlock.Card -> {
                                    val screen = block.screen
                                    val onOpen = { open(destination, screen.key, null) }
                                    Box(Modifier.sharedContainer(subKey(destination, screen.key))) { screen.card?.invoke(ctx, onOpen) }
                                }
                                is HubBlock.Section -> HubSection(destination, block, ctx, open)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Pull-to-refresh as the tab roots share it: asks for a sync, and a pull you made gets its "sync done" tick when the
 * sync lands (the background syncs stay silent).
 */
@Composable
private fun rememberRefresh(state: ShellState, actions: ShellActions): () -> Unit {
    val haptics = rememberHaptics()
    val asked = remember { booleanArrayOf(false) }
    LaunchedEffect(state.sync.syncing) { if (!state.sync.syncing && asked[0]) { asked[0] = false; haptics.play(HapticMoment.SyncDone) } }
    return { asked[0] = true; actions.refresh() }
}

/**
 * A tab whose root is its home ([SubScreen.home]): any sign-in or outage banner where the hub has it, then the home's
 * own body ([SubScreen.homeBody], given the tab's other entries; else its content), as wide as a sub-screen. Pull down
 * to refresh, as on a hub: the home's own scrolling column hands the pull to the refresh box. The tab's other screens
 * open on top of it, so Back from them comes here.
 */
@Composable
fun DestinationHome(destination: Destination, home: SubScreen, state: ShellState, actions: ShellActions, registry: FeatureRegistry, open: (Destination, String, String?) -> Unit, contentPadding: PaddingValues = PaddingValues()) {
    val rest = registry.entries(destination, state.selected)
    val ctx = ScreenContext(state.selected, null, open, {})
    val refresh = rememberRefresh(state, actions)
    StaggerRoot("home:${destination.name}") {
        EchelonRefreshBox(isRefreshing = state.sync.syncing, onRefresh = refresh,
            modifier = Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (hasBanner(state)) Banner(state, actions, Modifier.widthIn(max = HubMaxWidth).fillMaxWidth().padding(start = Layout.gutter, end = Layout.gutter, top = Layout.pageTop))
                Box(Modifier.weight(1f).widthIn(max = HubMaxWidth).fillMaxWidth()) {
                    val body = home.homeBody
                    if (body != null) body(ctx, rest) else home.content(ctx)
                }
            }
        }
    }
}

/**
 * A home's way to list the tab's other screens ([SubScreen.homeBody]'s rest): one section titled [title] of NavRows,
 * the hub's rows (live values, the row's container morphing into the screen it opens).
 */
@Composable
fun HomeRows(destination: Destination, screens: List<SubScreen>, ctx: ScreenContext, modifier: Modifier = Modifier, title: String? = "More") {
    if (screens.isEmpty()) return
    Box(modifier) { HubSection(destination, HubBlock.Section(title, screens), ctx, ctx.open) }
}

/** The tab's name in the display face with the formation's stripes: a heading, one line, no banner behind it. */
@Composable
private fun TabTitle(destination: Destination, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(destination.label, Modifier.semantics { heading() }, style = Echelon.type.tabTitle, color = Echelon.colors.text, maxLines = 1)
        EchelonStripes(height = 14.dp)
    }
}

/** One section of a hub: its header, then its rows flush in one card, hairlines between them under the text. */
@Composable
private fun HubSection(destination: Destination, section: HubBlock.Section, ctx: ScreenContext, open: (Destination, String, String?) -> Unit) {
    PageSection(section.title) {
        EchelonCard(Modifier.fillMaxWidth(), padding = false) {
            section.screens.forEachIndexed { i, screen ->
                if (i > 0) Hairline(Modifier.padding(start = NavRowDividerInset))
                HubRow(destination, screen, ctx, open)
            }
        }
    }
}

/** A registered sub-screen as a NavRow, fed by its [SubScreen.live] when it has one; its title flies into the screen's back bar. */
@Composable
private fun HubRow(destination: Destination, screen: SubScreen, ctx: ScreenContext, open: (Destination, String, String?) -> Unit) {
    val key = subKey(destination, screen.key)
    val live = screen.live?.invoke(ctx)
    NavRow(screen.title, screen.icon, { open(destination, screen.key, null) }, Modifier.sharedContainer(key),
        supporting = live?.supporting ?: screen.summary, value = live?.value, valueTone = live?.tone ?: Tone.Neutral,
        valueDescription = live?.spoken, sharedKey = key)
}

private fun hasBanner(state: ShellState) = state.sync.expired.isNotEmpty() || state.sync.outage?.kind == Problem.Kind.Outage

/** Only one banner at a time: an expired sign-in (with Reconnect) wins over an outage (with Retry). */
@Composable
private fun Banner(state: ShellState, actions: ShellActions, modifier: Modifier = Modifier) {
    val expired = state.sync.expired.firstOrNull()
    val outage = state.sync.outage
    Box(modifier) {
        when {
            expired != null -> ErrorState("${expired.displayName}’s sign-in expired", "Connect again to see ${expired.displayName}’s private data. The rest of the app keeps working.", tone = Tone.Warn,
                action = { PrimaryButton("Reconnect ${expired.displayName}", { actions.connect(expired) }) })
            outage != null && outage.kind == Problem.Kind.Outage -> ErrorState("EVE isn’t answering", "${outage.message} What you see is the last data we got.", tone = Tone.Warn,
                action = { SecondaryButton("Retry", actions.refresh) })
        }
    }
}

/**
 * A sub-screen's frame: back bar and title, then the feature's content. Its container morphs from the hub row, the
 * row's title flies into the back bar, and the screen's cards and headers enter in a stagger (once per visit).
 */
@Composable
fun SubScreenHost(destination: Destination, screen: SubScreen?, ctx: ScreenContext, contentPadding: PaddingValues) {
    val key = subKey(destination, screen?.key ?: "missing")
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding()).sharedContainer(key)) {
        BackBar(screen?.title ?: destination.label, ctx.back, sharedKey = if (screen?.card == null) key else null)
        Box(Modifier.weight(1f).padding(bottom = contentPadding.calculateBottomPadding()), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = HubMaxWidth).fillMaxSize()) {
                StaggerRoot("$key:${ctx.arg}") {
                    if (screen != null) screen.content(ctx) else EmptyState("This screen isn’t available in this version.", Modifier.padding(Spacing.gutter))
                }
            }
        }
    }
}

/** What a scaffold stub shows until its feature lands. */
@Composable
fun Placeholder(title: String, summary: String) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        EmptyState("$summary. This screen is on its way.", title = title, icon = EchelonIcons.Timer)
    }
}
