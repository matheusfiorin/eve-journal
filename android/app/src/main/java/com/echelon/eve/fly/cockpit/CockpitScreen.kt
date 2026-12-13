package com.echelon.eve.fly.cockpit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.wing.WingPing
import com.echelon.eve.core.wing.WingTimer
import com.echelon.eve.fly.live.Whereabouts
import com.echelon.eve.fly.timers.MiningProfile
import com.echelon.eve.fly.timers.MiningUi
import com.echelon.eve.fly.timers.SuggestionCard
import com.echelon.eve.fly.timers.TimerBoard
import com.echelon.eve.fly.timers.TimerKind
import com.echelon.eve.fly.timers.fitLine
import com.echelon.eve.fly.timers.ringHeat
import androidx.compose.ui.graphics.lerp
import com.echelon.eve.fly.timers.miningLine
import com.echelon.eve.fly.timers.progress
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.components.Countdown
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ProgressBar
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatusDot
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.TypeIcon
import com.echelon.eve.ui.components.color
import com.echelon.eve.ui.components.soft
import com.echelon.eve.ui.format.SecBand
import com.echelon.eve.ui.format.ago
import com.echelon.eve.ui.format.clock
import com.echelon.eve.ui.format.secBand
import com.echelon.eve.ui.format.secColor
import com.echelon.eve.ui.format.secLabel
import com.echelon.eve.ui.motion.cometTrail
import com.echelon.eve.ui.motion.pingRipple
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.PilotColors
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.Portrait
import com.echelon.eve.ui.format.contrast
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.TypeScale

// The cockpit: one screen for the phone next to the keyboard while undocked. What matters at a glance on top, as flat
// sections with a hairline under each: where you are (the security as a solid block, docked or in space, the ship), the
// next timer with its countdown as the main figure, the wingmate's row; the one-tap actions pinned at the bottom under
// the thumb. Wide screens (landscape) put the two side by side. Stateless; CockpitRoute feeds it.

/** The wingmate as the cockpit shows them: is their app open (wing room presence), where they are, their last call. */
data class MateUi(val pilot: Pilot, val appOpen: Boolean? = null, val place: Whereabouts? = null, val note: String? = null, val lastPing: PingLine? = null)

/** A call in the wing feed: what was said, where (if shared), when. */
data class PingLine(val text: String, val system: String?, val at: Long)

/** A route the wing shared (Haul, Explore): the cockpit offers it to EVE's autopilot. */
data class PlanLine(val title: String, val route: List<Long>)

data class CockpitUi(
    val pilot: Pilot?,
    val me: Whereabouts? = null,
    val reading: Boolean = false,
    val problem: String? = null,
    /** The last good read and the next scheduled one (epoch ms). */
    val readAt: Long = 0,
    val nextAt: Long = 0,
    /** The latest change worth a moment on screen (a jump, a dock), while it is fresh. */
    val banner: CockpitEvent? = null,
    val timers: List<WingTimer> = emptyList(),
    val quick: List<QuickTimer> = emptyList(),
    val mate: MateUi? = null,
    val plan: PlanLine? = null,
    /** The last action's answer ("Sent to Decxus.", "Autopilot set: 4 waypoints."). */
    val status: String? = null,
    val sound: Boolean = true,
    /** A timer worth offering now, and what the fit says about mining (for the line under the next timer). */
    val suggestion: Suggestion? = null,
    val mining: MiningUi? = null,
    /** The flying pilot's live gas operation (hero card) and the running session (compact card, with the value of local estimates not yet reported). */
    val gas: com.echelon.eve.fly.timers.GasLive? = null,
    val session: com.echelon.eve.core.wing.WingSession? = null,
    val sessionLive: Long = 0,
    /** The quick timer armed by a first tap: its button asks for a second tap within [RESTART_ARM_MS] to restart it. */
    val armed: TimerKind? = null,
    /** Next up's first row (core.nextup, [cockpitNextUp]), under the next timer; null hides the line. */
    val nextUp: com.echelon.eve.core.nextup.NextUpStep? = null,
)

class CockpitActions(
    val refresh: () -> Unit = {},
    val quick: (QuickTimer) -> Unit = {},
    val ping: (kind: String) -> Unit = {},
    val routeToMate: () -> Unit = {},
    val autopilot: (PlanLine) -> Unit = {},
    val openTimers: () -> Unit = {},
    val openWing: () -> Unit = {},
    val sound: (Boolean) -> Unit = {},
    val startSuggestion: () -> Unit = {},
    val dismissSuggestion: () -> Unit = {},
    val pickGas: (String, com.echelon.eve.fly.timers.Fullerite) -> Unit = { _, _ -> },
    /** Next up's line: a tap opens the row's screen, a long press the whole list (Plan → Next up). */
    val openNextUp: (com.echelon.eve.core.nextup.NextUpStep) -> Unit = {},
    val seeAllNextUp: () -> Unit = {},
)

/** The calls the cockpit offers, in the wing feed's words. */
fun pingLabel(kind: String): String = when (kind) {
    WingPing.OMW -> "On my way"; WingPing.HELP -> "Need help"; WingPing.UNDOCK -> "Undocking"; WingPing.DOCKED -> "Docked up"; else -> "Call"
}

@Composable
fun CockpitScreen(ui: CockpitUi, now: Long, actions: CockpitActions, modifier: Modifier = Modifier) {
    if (ui.pilot == null) {
        Box(modifier.fillMaxSize().padding(Spacing.gutter)) { EmptyState("Choose who is flying at the top of the screen.", title = "No pilot flying", icon = EchelonIcons.Fly) }
        return
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight && maxWidth >= 560.dp
        // The bottom inset is the host's (the shell's Scaffold, or CockpitActivity); only a side navigation bar is kept clear here.
        val side = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)
        val c = Echelon.colors
        // Flat sections edge to edge, a hairline under each (each section brings its own side margin): no panel around
        // where you are, the next timer or the wingmate. Landscape puts the buttons in a column of their own.
        if (wide) Row(Modifier.fillMaxSize().windowInsetsPadding(side)) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = Spacing.md)) {
                Info(ui, now, actions, withMate = false, compact = true)
            }
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.line))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                ui.mate?.let { Mate(it, now, actions.openWing) }
                Box(Modifier.weight(1f))
                Box(Modifier.padding(horizontal = Layout.gutter, vertical = Spacing.md)) { Actions(ui, actions, buttonHeight = Dimens.rowTwoLine) }
            }
        } else Column(Modifier.fillMaxSize().windowInsetsPadding(side)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = Spacing.md)) {
                Info(ui, now, actions, withMate = true)
            }
            // Pinned under the thumb: the buttons never scroll away. A hairline rule marks where the scroll ends.
            val rule = c.line
            Column(Modifier.fillMaxWidth().background(c.bg).drawBehind { drawLine(rule, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
                .padding(horizontal = Layout.gutter, vertical = Spacing.md)) { Actions(ui, actions) }
        }
    }
}

@Composable
private fun ColumnScope.Info(ui: CockpitUi, now: Long, actions: CockpitActions, withMate: Boolean, compact: Boolean = false) {
    Place(ui, now, actions)
    ui.gas?.let { g -> CardSlot { com.echelon.eve.fly.timers.GasHero(g, onPick = { actions.pickGas(g.timerId, it) }) }; com.echelon.eve.fly.timers.GasHaptics(g.estimate) }
    ui.session?.let { s -> ui.pilot?.let { p -> CardSlot { com.echelon.eve.fly.wing.SessionMini(s, p, actions.openWing, liveValue = ui.sessionLive) } } }
    // The timer worth starting now sits over the next timer: both are about the clock.
    SuggestionCard(ui.suggestion, ui.mining, actions.startSuggestion, actions.dismissSuggestion, Modifier.padding(start = Layout.gutter, end = Layout.gutter, top = Layout.blockGap))
    NextTimer(ui.timers, ui.pilot, now, actions.openTimers, compact, ui.mining?.profile)
    // What to do next, under the clock: one line, a panel of its own like the cards above.
    ui.nextUp?.let { step -> CardSlot { NextUpLine(step, onOpen = { actions.openNextUp(step) }, onSeeAll = actions.seeAllNextUp) } }
    if (withMate) ui.mate?.let { Mate(it, now, actions.openWing) }
}

/** A card that keeps its own panel (the gas hero, the session) between the flat sections. */
@Composable
private fun CardSlot(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(start = Layout.gutter, end = Layout.gutter, top = Layout.blockGap)) { content() }
}

/**
 * One flat section: the side margin, at least a two-line row tall, a hairline under it. With [onClick] the whole section
 * is one button (it opens the screen it summarises).
 */
@Composable
private fun Section(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onClickLabel: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
                .heightIn(min = Dimens.rowTwoLine).padding(horizontal = Layout.gutter, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically),
        ) { content() }
        Hairline()
    }
}

/**
 * The latest change, as a strip at the top of where you are: "Low-sec: Tama · from Perimeter" on the caution tint with an
 * amber edge, red for null-sec; other changes (a dock, a plain jump) on the plain surface. The system and its security
 * are right under it, so it says only what changed.
 */
@Composable
private fun ChangeStrip(e: CockpitEvent) {
    val tone = when ((e as? CockpitEvent.Jumped)?.warning) { SecBand.Null -> Tone.Danger; SecBand.Low -> Tone.Warn; else -> Tone.Neutral }
    val c = Echelon.colors
    val edge = tone.color()
    val warning = tone != Tone.Neutral
    Row(
        Modifier.fillMaxWidth().background(tone.soft())
            .drawBehind { if (warning) { val w = 3.dp.toPx(); drawRect(edge, Offset(if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - w, 0f), Size(w, size.height)) } }
            .heightIn(min = Dimens.touch).padding(horizontal = Layout.gutter, vertical = Spacing.sm)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(if (warning) EchelonIcons.Alert else EchelonIcons.Route, null, Modifier.size(Dimens.icon), tint = if (warning) edge else c.textMuted)
        Text(e.headline(), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        (e as? CockpitEvent.Jumped)?.from?.let { Text("from $it", style = Echelon.type.bodyDense, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/**
 * Where the flying pilot is: the latest change, the security as a solid block beside the system, docked or in space and
 * the region under it; the read's age with the sound switch and a refresh; then the ship on its own row. Before anything
 * is read, one quiet line in place of the read's age says so (or why not).
 */
@Composable
private fun Place(ui: CockpitUi, now: Long, actions: CockpitActions) {
    val c = Echelon.colors
    val me = ui.me
    Column(Modifier.fillMaxWidth()) {
        ui.banner?.let { ChangeStrip(it) }
        if (me != null || ui.reading) Column(Modifier.fillMaxWidth().padding(start = Layout.gutter, end = Layout.gutter, top = Layout.panelPadding), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (me != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    me.sec?.let { SecBlock(it) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                        Text(me.systemName ?: "Unknown system", style = MaterialTheme.typography.headlineMedium, color = c.text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                        Text(whereLine(me), style = Echelon.type.bodyDense, color = c.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                ui.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.warn) }
            } else SkeletonRows(rows = 2, label = "Asking EVE where ${ui.pilot?.displayName} is…")
        }
        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.touch).padding(start = Layout.gutter, end = Spacing.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val online = me?.online
            StatusDot(if (online == true) Tone.Ok else Tone.Neutral, live = online == true)
            if (me == null && !ui.reading) Text(ui.problem ?: "Where you are has not been read yet.", style = Echelon.type.bodyDense, color = c.textMuted, modifier = Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
            else Text(readLine(ui, now), style = MaterialTheme.typography.bodySmall, color = c.textFaint, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            ChoiceChip("Sound", selected = ui.sound, onClick = { actions.sound(!ui.sound) }, role = Role.Switch)
            IconButton(actions.refresh, enabled = !ui.reading, modifier = Modifier.size(Dimens.touch)) { Icon(EchelonIcons.Refresh, "Read location now", Modifier.size(Dimens.icon), tint = c.accent) }
        }
        Hairline()
        if (me != null && (me.shipType != null || !me.shipName.isNullOrBlank())) {
            Row(Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).padding(horizontal = Layout.gutter, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                me.shipType?.let { TypeIcon(it, size = Dimens.avatarLarge, contentDescription = me.shipTypeName) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                    Text(me.shipName?.takeIf { it.isNotBlank() } ?: me.shipTypeName ?: "Ship", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (me.shipTypeName != null && !me.shipName.isNullOrBlank()) Text(me.shipTypeName, style = MaterialTheme.typography.bodySmall, color = c.textFaint, maxLines = 1)
                }
            }
            Hairline()
        }
    }
}

/** "In space · low-sec · The Citadel", "Docked at Jita IV · The Forge": the band only when it is a caution (low, null). */
internal fun whereLine(me: Whereabouts): String = listOfNotNull(
    me.dockedAt?.let { "Docked at $it" } ?: "In space",
    me.sec?.let(::secBand)?.takeIf { it != SecBand.High }?.label,
    me.region,
).joinToString(" · ")

/** "Online · read 20 s ago · next in 40 s" */
internal fun readLine(ui: CockpitUi, now: Long): String {
    val parts = mutableListOf<String>()
    when (ui.me?.online) { true -> parts += "Online"; false -> parts += "Offline"; null -> {} }
    when {
        ui.reading -> parts += "reading…"
        ui.readAt > 0 -> parts += "read ${ago(ui.readAt, now)}"
    }
    if (!ui.reading && ui.nextAt > now) parts += "next in ${clock(ui.nextAt - now)}"
    return parts.joinToString(" · ").replaceFirstChar { it.uppercase() }.ifEmpty { "Not read yet" }
}

/** The figure's ink on EVE's security colour: the dark ink or white, whichever reads better (as the summary widget does). */
private fun secInk(fill: Color, dark: Color): Color = if (contrast(dark, fill) >= contrast(Color.White, fill)) dark else Color.White

/** EVE's security figure on a solid block of its own colour, 56 dp square: readable from across the desk. */
@Composable
private fun SecBlock(sec: Double) {
    val fill = secColor(sec)
    val dark = Echelon.colors.textOnAccent
    val ink = remember(sec, dark) { secInk(fill, dark) }
    Box(Modifier.sizeIn(minWidth = Dimens.rowTwoLine, minHeight = Dimens.rowTwoLine).background(fill, RoundedCornerShape(Radii.control)).padding(horizontal = Spacing.sm)
        .semantics(mergeDescendants = true) { contentDescription = "Security ${secLabel(sec)}, ${secBand(sec).label}" }, contentAlignment = Alignment.Center) {
        Text(secLabel(sec), style = Echelon.type.numLarge, color = ink)
    }
}

/** The same block at a row's size: the figure on a solid chip of EVE's colour. */
@Composable
private fun SecChip(sec: Double) {
    val fill = secColor(sec)
    val dark = Echelon.colors.textOnAccent
    val ink = remember(sec, dark) { secInk(fill, dark) }
    Box(Modifier.background(fill, RoundedCornerShape(Radii.chip)).padding(horizontal = Spacing.xs)
        .semantics(mergeDescendants = true) { contentDescription = "Security ${secLabel(sec)}, ${secBand(sec).label}" }) {
        Text(secLabel(sec), style = Echelon.type.num, color = ink)
    }
}

/**
 * The next timer to end: its label (and whose, when it is the wingmate's), the countdown as the screen's main figure, its
 * progress, and what the fit says. The whole section opens the timer board. Nothing running: one quiet line.
 */
@Composable
private fun NextTimer(timers: List<WingTimer>, pilot: Pilot?, now: Long, onOpen: () -> Unit, compact: Boolean = false, mining: MiningProfile? = null) {
    val c = Echelon.colors
    val board = TimerBoard.of(timers, now)
    val next = board.next
    Section(Modifier.pipAnchor(), onClick = onOpen, onClickLabel = "Open timers") {
        if (next == null) {
            Text("Nothing counting down", style = Echelon.type.bodyDense, color = c.textMuted)
            return@Section
        }
        val owner = Pilot.of(next.owner)
        val theirs = owner?.takeIf { it != pilot }
        val countdown: @Composable () -> Unit = {
            Countdown(next.endsAt, now = now, style = if (compact) Echelon.type.numHero.copy(fontSize = TypeScale.hero, lineHeight = 44.sp) else Echelon.type.numHero)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(next.label, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val whose = listOfNotNull(theirs?.let { "${it.displayName}’s" }, if (board.runningCount > 1) "${board.runningCount} running" else null)
                if (whose.isNotEmpty()) Text(whose.joinToString(" · "), style = Echelon.type.bodyDense, color = theirs?.let { PilotColors.of(it.id).color } ?: c.textFaint, maxLines = 1)
            }
            // Short screens (landscape) keep the countdown beside the label.
            if (compact) countdown()
        }
        if (!compact) countdown()
        // The bar warms towards amber as the closest warning nears and goes red at the end, like the rings on the board.
        val heat = ringHeat(next, now)
        val base = if (theirs != null) PilotColors.of(theirs.id).color else c.accent
        ProgressBar(next.progress(now), Modifier.fillMaxWidth(), color = lerp(lerp(base, c.warn, heat.warn), c.danger, heat.last), height = Dimens.gauge)
        // What the fit says: "Cycle 1:38 · hold full in 14 min" (the timer's own figures, else the flying pilot's fit now).
        (next.fitLine() ?: mining?.let(::miningLine))?.let { Text(it, style = Echelon.type.num, color = c.textMuted, maxLines = 2) }
    }
}

/**
 * The wingmate on one row: their portrait in their colour, their name, app open or closed and docked or in space (or why
 * their whereabouts are unknown), their last call; where they are on the right, the security as a solid chip. Tap for
 * the wing.
 */
@Composable
private fun Mate(m: MateUi, now: Long, onOpen: () -> Unit) {
    val c = Echelon.colors
    val colors = PilotColors.of(m.pilot.id)
    // Their mark moves when they do: a comet when where they are (or their app) changes, a ripple when they call.
    val status = Triple(m.appOpen, m.place?.systemId, m.place?.dockedAt)
    val p = m.place
    Section(onClick = onOpen, onClickLabel = "Open wing") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            // Decorative: the name beside it says who; keep its placeholder initial out of the row's spoken label.
            Portrait(m.pilot.id, colors, Modifier.cometTrail(status, colors.color).pingRipple(m.lastPing?.at, colors.color).clearAndSetSemantics {}, size = Dimens.avatarLarge)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(m.pilot.displayName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val app = when (m.appOpen) { true -> "App open"; false -> "App closed"; null -> null }
                val line = if (p != null) listOfNotNull(app, if (p.dockedAt != null) "docked" else "in space", p.at?.let { ago(it, now) })
                    else listOfNotNull(app, m.note ?: "${m.pilot.displayName} does not share where they are.")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    if (m.appOpen == true) StatusDot(Tone.Ok, Modifier.cometTrail(m.appOpen, colors.color), live = true)
                    Text(line.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.textFaint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (p != null) Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                p.sec?.let { SecChip(it) }
                Text(p.systemName ?: "Unknown system", style = Echelon.type.bodyDense, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        m.lastPing?.let { ping ->
            Text(listOfNotNull("“${ping.text}”", ping.system, ago(ping.at, now)).joinToString(" · "), style = Echelon.type.bodyDense, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = Dimens.avatarLarge + Spacing.md))
        }
    }
}

/** One button of the grid. */
private class Spec(val title: String, val detail: String, val icon: ImageVector, val tone: Tone, val enabled: Boolean = true, val onClick: () -> Unit)

/** The one-tap buttons: two quick timers, two calls, a route and autopilot (or "Docked up"). Every one at least 64 dp tall. */
@Composable
private fun Actions(ui: CockpitUi, actions: CockpitActions, columns: Int = 2, buttonHeight: Dp = Dimens.cockpitAction) {
    val c = Echelon.colors
    val mate = ui.mate?.pilot?.displayName ?: "wingmate"
    val here = ui.me?.systemName
    val target = ui.mate?.place?.takeIf { it.systemId != null }
    val plan = ui.plan
    val specs = ui.quick.map { q ->
        if (q.kind == ui.armed) Spec("Tap again", if (q.reuse?.shared == true) "to restart, for $mate too" else "to restart it", EchelonIcons.Alert, Tone.Warn) { actions.quick(q) }
        else Spec(q.kind.title, "${clock(q.durationMs)} · ${if (q.reuse != null) "restart" else "start"}", EchelonIcons.Timer, Tone.Accent) { actions.quick(q) }
    } +
        Spec(pingLabel(WingPing.OMW), here?.let { "to $mate, from $it" } ?: "to $mate", EchelonIcons.Wing, Tone.Neutral) { actions.ping(WingPing.OMW) } +
        Spec(pingLabel(WingPing.HELP), here?.let { "in $it" } ?: "call $mate", EchelonIcons.Alert, Tone.Danger) { actions.ping(WingPing.HELP) } +
        Spec("Route to $mate", target?.systemName ?: "location unknown", EchelonIcons.Route, Tone.Neutral, enabled = target != null && target.systemId != ui.me?.systemId) { actions.routeToMate() } +
        (if (plan != null) Spec("Autopilot", plan.title, EchelonIcons.Route, Tone.Neutral) { actions.autopilot(plan) }
        else Spec(pingLabel(WingPing.DOCKED), "tell $mate", EchelonIcons.Check, Tone.Neutral) { actions.ping(WingPing.DOCKED) })
    Column(verticalArrangement = Arrangement.spacedBy(Layout.itemGap)) {
        ui.status?.let { Text(it, style = Echelon.type.bodyDense, color = c.textMuted, maxLines = 2) }
        specs.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Layout.itemGap)) {
                row.forEach { BigAction(it.title, it.detail, it.icon, it.tone, Modifier.weight(1f).heightIn(min = buttonHeight), it.enabled, it.onClick) }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** A big, thumb-sized button: an icon and a title, with a line of detail under it. */
@Composable
private fun BigAction(title: String, detail: String, icon: ImageVector, tone: Tone, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Echelon.colors
    val hue = if (tone == Tone.Neutral) c.text else tone.color()
    val fill = if (tone == Tone.Neutral) c.surface2 else tone.soft()
    Surface(
        onClick = onClick, enabled = enabled, modifier = modifier, shape = RoundedCornerShape(Radii.control),
        color = if (enabled) fill else c.surface1, border = BorderStroke(1.dp, if (enabled) (if (tone == Tone.Neutral) c.lineStrong else hue.copy(alpha = .5f)) else c.line),
    ) {
        Column(Modifier.padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV), verticalArrangement = Arrangement.spacedBy(Spacing.xxs, Alignment.CenterVertically)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Icon(icon, null, Modifier.size(Dimens.iconSmall), tint = if (enabled) hue else c.textFaint)
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = if (enabled) c.text else c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = if (enabled) c.textMuted else c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
