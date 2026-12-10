package com.echelon.eve.fly.cockpit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.wing.WingSession
import com.echelon.eve.fly.fly
import com.echelon.eve.fly.timers.TimerBoard
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.nav.SubScreen
import com.echelon.eve.nav.subKey
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.StatusDot
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.motion.pressScale
import com.echelon.eve.ui.motion.sharedContainer
import com.echelon.eve.ui.motion.sharedText
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Press
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing

// The Fly tab's home (SubScreen.home): the Cockpit at the tab's root, under a 48 dp strip of shortcuts to the tab's other
// screens (Timers, Wing, Current fit), which open on top of it as sub-screens, so Back comes back here. Unlike the
// Cockpit's own window (CockpitActivity, picture-in-picture), which always keeps the screen on, the home keeps it on only
// while a timer counts down or a wing session runs: the app starts here, and opening it to check something should not
// hold the display awake.

/** One shortcut in the home's strip: a screen of the Fly tab, with how many timers run or whether a session runs. */
@Immutable
data class CockpitShortcut(val key: String, val title: String, val icon: ImageVector, val count: Int? = null, val live: Boolean = false)

/**
 * The strip's shortcuts: the tab's other visible screens ([rest], in their order), Timers with the [running] count (none
 * at zero), Wing with a live dot while [sessionRunning]. Pure, for tests.
 */
fun cockpitShortcuts(rest: List<SubScreen>, running: Int, sessionRunning: Boolean): List<CockpitShortcut> = rest.map { s ->
    CockpitShortcut(s.key, s.title, s.icon, count = running.takeIf { s.key == "timers" && it > 0 }, live = s.key == "wing" && sessionRunning)
}

/** The home keeps the display on while one of the pilots' timers counts down or a wing session runs. Pure, for tests. */
fun keepAwake(running: Int, session: WingSession?): Boolean = running > 0 || sessionRunning(session)

/** A session the room holds and has not ended. */
fun sessionRunning(session: WingSession?): Boolean = session != null && session.endedAt == null

/** Fly's home: the shortcuts strip over the Cockpit ([CockpitRoute]), awake only while something runs ([keepAwake]). */
@Composable
fun CockpitHome(ctx: ScreenContext, rest: List<SubScreen>) {
    val c = LocalAppContainer.current
    // The count is a glance: a slow clock is enough to drop a timer that ended from it.
    val now = com.echelon.eve.ui.components.rememberNow(periodMillis = 15_000)
    val timers = c?.fly?.timers?.timers?.collectAsStateWithLifecycle()?.value?.values.orEmpty()
    val session = c?.wingChannel?.session?.collectAsStateWithLifecycle()?.value
    val running = TimerBoard.of(timers, now).runningCount
    Column(Modifier.fillMaxSize()) {
        CockpitShortcuts(cockpitShortcuts(rest, running, sessionRunning(session)), onOpen = { key -> ctx.open(Destination.Fly, key, null) })
        Box(Modifier.weight(1f)) { CockpitRoute(ctx, awake = keepAwake(running, session)) }
    }
}

/**
 * The strip under the top bar: the shortcuts side by side in equal cells, a hairline between two cells and under them,
 * text only. Each opens its screen (the shortcut's container and title morph into it); Timers says how many run, Wing
 * shows a live dot while a session runs.
 */
@Composable
fun CockpitShortcuts(items: List<CockpitShortcut>, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            items.forEachIndexed { i, s -> ShortcutItem(s, { onOpen(s.key) }, Modifier.weight(1f), divider = i < items.lastIndex) }
        }
        Hairline()
    }
}

@Composable
private fun ShortcutItem(s: CockpitShortcut, onClick: () -> Unit, modifier: Modifier = Modifier, divider: Boolean = false) {
    val c = Echelon.colors
    val key = subKey(Destination.Fly, s.key)
    val interaction = remember { MutableInteractionSource() }
    val rule = c.line
    Row(
        modifier.drawBehind {
            if (divider) { val x = if (layoutDirection == LayoutDirection.Ltr) size.width - .5f else .5f; drawLine(rule, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()) }
        }.heightIn(min = Dimens.touch).sharedContainer(key).clip(RoundedCornerShape(Radii.control)).pressScale(interaction, Press.scale)
            .clickable(interaction, ripple(color = c.accent), onClickLabel = "Open ${s.title}", role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(s.title, Modifier.weight(1f, fill = false).sharedText("$key:title"), style = Echelon.type.bodyDense, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        s.count?.let { n -> Text("$n running", Modifier.semantics { contentDescription = "$n running" }, style = Echelon.type.numSmall, color = c.textFaint, maxLines = 1) }
        if (s.live) StatusDot(Tone.Ok, Modifier.semantics { contentDescription = "session running" }, live = true)
    }
}
