package com.echelon.eve.nav

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.data.PilotTitle
import com.echelon.eve.core.data.SyncState
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.Portrait
import com.echelon.eve.ui.components.StatusDot
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.motion.Springs
import com.echelon.eve.ui.motion.motionSpec
import com.echelon.eve.ui.motion.pressScale
import com.echelon.eve.ui.motion.rememberHaptics
import com.echelon.eve.ui.motion.sharedText
import com.echelon.eve.ui.motion.settle
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.PilotColors
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing
import com.echelon.eve.ui.theme.formationShape
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The sync line's words, tone and fix (ui/pilots.js syncStatus): expired sign-ins first, then outages, then the time. */
data class SyncLine(val text: String, val tone: Tone, val fix: Fix?) { enum class Fix { Reconnect, Retry } }

fun syncLine(sync: SyncState, zone: ZoneId = ZoneId.systemDefault()): SyncLine {
    val time = { t: Long -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(zone).format(Instant.ofEpochMilli(t)) }
    return when {
        sync.expired.isNotEmpty() -> SyncLine("${sync.expired.joinToString(" and ") { "${it.displayName}’s" }} sign-in${if (sync.expired.size > 1) "s" else ""} expired", Tone.Warn, SyncLine.Fix.Reconnect)
        sync.outage != null -> SyncLine("EVE isn’t answering${sync.dataFrom?.let { ". Data from ${time(it)}" } ?: ""}", Tone.Warn, SyncLine.Fix.Retry)
        sync.syncing -> SyncLine("Syncing…", Tone.Neutral, null)
        sync.dataFrom != null && (sync.lastSyncedAt ?: 0) - sync.dataFrom > 10 * 60_000 -> SyncLine("EVE data from ${time(sync.dataFrom)}", Tone.Neutral, null)
        sync.lastSyncedAt != null -> SyncLine("Synced ${time(sync.lastSyncedAt)}", Tone.Ok, null)
        else -> SyncLine("Not synced yet", Tone.Neutral, null)
    }
}

/** The one top bar's height; the status bar's inset comes on top of it. */
val TopBarHeight = 56.dp

/**
 * The frame of every screen's one top bar: drawn under the status bar (edge-to-edge) on the flat ground, 56 dp tall,
 * with a 1 dp hairline at its foot while content is scrolled under it ([scrolled]). No gradient, no glow. [content]
 * gets the bar's width, so a bar can drop words (the pilot's name) before it drops a target.
 */
@Composable
private fun BarFrame(scrolled: Boolean, modifier: Modifier = Modifier, start: Dp, content: @Composable RowScope.(width: Dp) -> Unit) {
    val c = Echelon.colors
    val hairline by animateColorAsState(if (scrolled) c.line else c.line.copy(alpha = 0f), motionSpec(tween(160)), label = "barLine")
    Column(modifier.fillMaxWidth().background(c.bg).windowInsetsPadding(WindowInsets.statusBars)) {
        BoxWithConstraints(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
            val width = maxWidth
            Row(Modifier.fillMaxWidth().height(TopBarHeight).padding(start = start, end = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                content(width)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(hairline))
    }
}

/**
 * A tab root's one top bar (its hub or its home): the tab's title, a heading, on the left; on the right, compact, the
 * [wing] slot (the wingmate's presence, 48 dp: WingStatusIndicator(compact = true), which opens Fly → Wing; the two
 * pilots fly together, so every tab root keeps it in sight), the sync dot (its whole line as its description and on a
 * tap), the [search] slot (48 dp, right before the pilot; nothing is drawn there while it is null), the pilot chip and
 * Settings. The chip keeps only the avatar under [compactBelow] of width: 360 dp, plus 48 for each slot in use, so
 * the title keeps about 120 dp (on a 360 dp phone with the wing: avatar only). With [TitledExtra] more than that
 * (tablets, landscape) the chip also gives the pilot's title under the name.
 */
@Composable
fun TopBar(
    title: String,
    state: ShellState,
    actions: ShellActions,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    scrolled: Boolean = true,
    wing: (@Composable () -> Unit)? = null,
    search: (@Composable () -> Unit)? = null,
) {
    val c = Echelon.colors
    BarFrame(scrolled, modifier, start = Spacing.lg) { width ->
        Text(title, Modifier.weight(1f).semantics { heading() }, style = Echelon.type.tabTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        wing?.invoke()
        SyncDot(state, actions, zone)
        if (search != null) Box(Modifier.size(Spacing.touch), contentAlignment = Alignment.Center) { search() }
        val below = compactBelow(wing != null, search != null)
        PilotSwitcher(state, actions, compact = width < below, titled = width >= below + TitledExtra)
        IconButton(onSettings) { Icon(EchelonIcons.Settings, "Settings", tint = c.textMuted) }
    }
}

/** The width under which a tab root's pilot chip keeps only its avatar: 360 dp, plus a target's width per optional slot. */
fun compactBelow(wing: Boolean, search: Boolean): Dp = 360.dp + Spacing.touch * ((if (wing) 1 else 0) + (if (search) 1 else 0))

/** The room past [compactBelow] a tab root's bar needs before the pilot chip adds the pilot's title under the name. */
val TitledExtra = 160.dp

/** The widest the chip's name and title grow; a longer title ends in an ellipsis. */
private val ChipTextMax = 160.dp

/**
 * The sync status as one 48 dp dot: green with the online breath when synced, a heartbeat while a sync runs, grey when
 * there is nothing yet, and an amber warning sign (a shape, not colour alone) when a sign-in expired or EVE isn't
 * answering. Its description is the whole line ("Synced 09:46"); a tap shows that line, with Reconnect or Retry when
 * there is a fix.
 */
@Composable
private fun SyncDot(state: ShellState, actions: ShellActions, zone: ZoneId) {
    val line = syncLine(state.sync, zone)
    val c = Echelon.colors
    var open by remember { mutableStateOf(false) }
    val fix: (() -> Unit)? = when (line.fix) {
        SyncLine.Fix.Reconnect -> ({ state.sync.expired.firstOrNull()?.let(actions.connect) })
        SyncLine.Fix.Retry -> actions.refresh
        null -> null
    }
    Box {
        Box(Modifier.size(Spacing.touch).clip(CircleShape).clickable(onClickLabel = "Show sync status", role = Role.Button) { open = true }
            .semantics { contentDescription = line.text }, contentAlignment = Alignment.Center) {
            // The beacon: a heartbeat while a sync runs, a ring settling out when it lands, then the online breath.
            if (line.tone == Tone.Warn) Icon(EchelonIcons.Alert, null, Modifier.size(18.dp), tint = c.warn)
            else StatusDot(line.tone, Modifier.settle(state.sync.lastSyncedAt, c.ok), live = line.tone == Tone.Ok, heartbeat = state.sync.syncing)
        }
        DropdownMenu(open, { open = false }, containerColor = c.surface2) {
            Row(Modifier.widthIn(max = 280.dp).padding(horizontal = Spacing.lg, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                StatusDot(line.tone)
                Text(line.text, style = MaterialTheme.typography.bodyMedium, color = if (line.tone == Tone.Warn) c.warn else c.text)
            }
            if (fix != null) DropdownMenuItem(
                text = { Text(if (line.fix == SyncLine.Fix.Reconnect) "Reconnect" else "Retry", style = MaterialTheme.typography.labelLarge, color = c.text) },
                onClick = { open = false; fix() },
            )
        }
    }
}

/**
 * The pilot chip: who this phone flies as (each pilot has their own phone; the wingmate is seen through the wing),
 * with its sign-in state and title in a small menu. No box of its own: the avatar is the pilot's [Portrait] (32 dp,
 * square, ringed in the pilot's colour), as in every list, beside the name, so it sits level with the wing badge and
 * there is one frame, not a frame inside a frame. [compact] keeps only the avatar; [titled] puts the pilot's [title]
 * under the name when it is known (nothing while it loads or when there is none). One 48 dp target; switching pilots
 * rolls it over.
 */
@Composable
fun PilotSwitcher(state: ShellState, actions: ShellActions, compact: Boolean = false, titled: Boolean = false, title: PilotTitle = rememberPilotTitle(state.current)) {
    val c = Echelon.colors
    val haptics = rememberHaptics()
    var open by remember { mutableStateOf(false) }
    val current = state.selected
    val interaction = remember { MutableInteractionSource() }
    val reduced = Echelon.reduceMotion
    val known = (title as? PilotTitle.Known)?.title
    Box {
        // One phone, one pilot: the chip says who this phone flies as; tapping it shows the sign-in state, nothing more.
        Box(Modifier.height(Spacing.touch).widthIn(min = Spacing.touch).clip(RoundedCornerShape(Radii.control)).clickable(interaction, null, onClickLabel = "Sign-in state") { open = true }
            .semantics {
                contentDescription = "This phone flies as ${current?.displayName ?: "nobody yet"}"
                // The title is read after the name, as state, so the label stays the one the sign-in flow taps.
                if (known != null) stateDescription = known
            }, contentAlignment = Alignment.Center) {
            AnimatedContent(current, Modifier.pressScale(interaction, .95f).padding(horizontal = if (compact) 0.dp else Spacing.xs), transitionSpec = {
                if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else (slideInVertically(Springs.select()) { it } + fadeIn()) togetherWith (slideOutVertically(Springs.select()) { -it } + fadeOut())
            }, label = "pilot") { p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Portrait(p?.id, PilotColors.of(p?.id), size = 32.dp)
                    if (!compact) Column(Modifier.widthIn(max = ChipTextMax)) {
                        Text(p?.displayName ?: "Choose pilot", style = MaterialTheme.typography.labelLarge, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // The title is the flying pilot's: the pilot rolling out keeps only their name.
                        if (titled && known != null && p == current) Text(known, style = Echelon.type.label, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        DropdownMenu(open, { open = false }, containerColor = c.surface2) {
            state.current?.let { p ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(p.name, style = MaterialTheme.typography.titleSmall, color = PilotColors.of(p.id).color)
                            if (known != null) Text(known, style = MaterialTheme.typography.bodySmall, color = c.text)
                            Text(statusOf(p), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                        }
                    },
                    leadingIcon = { Portrait(p.id, PilotColors.of(p.id), size = 32.dp) },
                    onClick = { open = false; haptics.select() },
                )
            }
        }
    }
}

/** A pilot's sign-in state in plain words. */
fun statusOf(p: PilotState): String = when {
    p.problem?.kind == com.echelon.eve.core.api.Problem.Kind.Expired -> "Sign-in expired"
    p.connected && p.problem != null -> "Connected · EVE isn’t answering"
    p.connected -> "Connected on this phone"
    else -> "Not connected on this phone"
}

/**
 * The bottom navigation: the four destinations under a Formation pill (cut at its top-end corner) that travels like a
 * worm: its leading edge springs ahead, the trailing edge catches up. The selected icon swaps to its filled twin and
 * pops; the label brightens. One-handed: the whole cell is the target. Pads for the gesture bar itself, and keeps its
 * cells together (480 dp at most) on tablets and in landscape. Four cells are 90 dp each at 360 dp, room for the
 * 64 dp pill and a one-word label.
 */
@Composable
fun BottomBar(selected: Destination?, onSelect: (Destination) -> Unit, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    val haptics = rememberHaptics()
    val items = Destination.entries
    Column(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(c.surface1.copy(alpha = .94f), c.bg))).drawBehind {
        drawLine(Brush.horizontalGradient(listOf(c.line, c.lineStrong, c.line)), Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
    }.windowInsetsPadding(WindowInsets.navigationBars), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.widthIn(max = 480.dp).fillMaxWidth().height(68.dp).selectableGroup()) {
            val cell = maxWidth / items.size
            val index = items.indexOf(selected).coerceAtLeast(0)
            val pill = 64.dp
            val targetLeft = cell * index + (cell - pill) / 2
            val targetRight = targetLeft + pill
            // The two edges of the pill, each on its own spring: the one in the direction of travel is stiffer.
            val left = remember { Animatable(targetLeft, Dp.VectorConverter) }
            val right = remember { Animatable(targetRight, Dp.VectorConverter) }
            var placed by remember { mutableStateOf(false) }
            val reduced = Echelon.reduceMotion
            LaunchedEffect(targetLeft, selected != null) {
                if (selected == null) return@LaunchedEffect
                if (!placed || reduced) { left.snapTo(targetLeft); right.snapTo(targetRight); placed = true; return@LaunchedEffect }
                val forward = targetLeft > left.value
                val lead = spring<Dp>(dampingRatio = .75f, stiffness = 900f)
                val trail = spring<Dp>(dampingRatio = .8f, stiffness = 260f)
                kotlinx.coroutines.coroutineScope {
                    launch { left.animateTo(targetLeft, if (forward) trail else lead) }
                    launch { right.animateTo(targetRight, if (forward) lead else trail) }
                }
            }
            if (selected != null) {
                val l = if (placed) left.value else targetLeft
                val r = if (placed) right.value else targetRight
                val shape = formationShape(cut = 9.dp, radius = Radii.control)
                Box(Modifier.offset(x = l, y = 8.dp).size(r - l, 34.dp).clip(shape)
                    .background(c.accentSoft).border(1.dp, c.accentLine, shape))
            }
            Row(Modifier.fillMaxWidth().fillMaxHeight()) {
                items.forEach { d ->
                    val on = d == selected
                    val tint by animateColorAsState(if (on) c.accentStrong else c.textMuted, motionSpec(Springs.select()), label = "tint")
                    val lift by animateFloatAsState(if (on) 1.1f else 1f, motionSpec(Springs.pop()), label = "lift")
                    val interaction = remember { MutableInteractionSource() }
                    Column(Modifier.weight(1f).fillMaxHeight().selectable(on, interaction, ripple(bounded = false, radius = 40.dp, color = c.text), role = Role.Tab, onClick = { if (!on) haptics.select(); onSelect(d) }),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Top) {
                        Box(Modifier.padding(top = 13.dp).height(24.dp).pressScale(interaction, .88f), contentAlignment = Alignment.Center) {
                            Crossfade(on, animationSpec = motionSpec(tween(160), androidx.compose.animation.core.snap()), label = "icon") { sel ->
                                Icon(if (sel) d.selectedIcon else d.icon, null, Modifier.size(22.dp).graphicsLayer { scaleX = lift; scaleY = lift }, tint = tint)
                            }
                        }
                        Text(d.label, Modifier.padding(top = 9.dp), style = Echelon.type.label, color = if (on) c.text else c.textMuted)
                    }
                }
            }
        }
    }
}

/**
 * A sub-screen's (or Settings') one top bar: back arrow and the screen's title (a heading), then on the right only what
 * [actions] puts there: the screen's own actions and the pilot chip (it gets the bar's width, to shrink the chip). With
 * [sharedKey] the title flies in from the hub row that opened the screen (a shared element), so the row visibly becomes
 * the screen.
 */
@Composable
fun BackBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    sharedKey: String? = null,
    scrolled: Boolean = true,
    actions: @Composable RowScope.(width: Dp) -> Unit = {},
) {
    val c = Echelon.colors
    BarFrame(scrolled, modifier, start = Spacing.xs) { width ->
        IconButton(onBack) { Icon(EchelonIcons.Back, "Back", tint = c.text) }
        Box(Modifier.weight(1f).padding(end = Spacing.sm)) {
            Text(title, (if (sharedKey != null) Modifier.sharedText("$sharedKey:title") else Modifier).semantics { heading() },
                style = Echelon.type.screenTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions(width)
    }
}
