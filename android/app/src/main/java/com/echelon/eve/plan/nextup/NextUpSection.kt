package com.echelon.eve.plan.nextup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.nextup.NextUpMarket
import com.echelon.eve.core.nextup.NextUpState
import com.echelon.eve.core.nextup.NextUpStep
import com.echelon.eve.core.nextup.nextUpSentences
import com.echelon.eve.core.nextup.nextUpSpokenFigure
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.LoadingCrossfade
import com.echelon.eve.ui.components.PageSection
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.color
import com.echelon.eve.ui.motion.pressScale
import com.echelon.eve.ui.motion.rememberHaptics
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Press
import com.echelon.eve.ui.theme.Spacing

// Next up at the top of the Plan tab (specs/next-up.md, 2.1 and 5): the website Bridge's list of what to do now, up to
// five rows as nextup.js words them (core.nextup). Stateless: the Plan root feeds it container.nextUp's state. What
// shows for a state is nextUpSectionParts and what a row says aloud is nextUpSpoken, both tested without Compose.

/** The most rows the list shows, as on the website (nextup.js MAX_STEPS). */
internal const val NEXT_UP_MAX = 5
internal const val NEXT_UP_PRICING = "Pricing tonight’s options…"
internal const val NEXT_UP_FAILED = "Market picks come back on the next refresh."
internal const val NEXT_UP_EMPTY = "Nothing to suggest right now. New picks appear as the market and your sheet update."

/** The row that sends an unlinked pilot to sign in ("a pilot" with none chosen). */
internal fun nextUpConnectText(pilot: String?): String = "Connect ${pilot?.takeIf { it.isNotBlank() } ?: "a pilot"} to see your next moves"

/**
 * What the section shows for a state. [loading]: nothing is known yet, so the skeleton alone. Otherwise the [rows] (at
 * most [NEXT_UP_MAX]), then: [pricing], two skeleton rows while the market picks are on their way; [marketFailed], a
 * hint that they come back on the next refresh (never zeros); [connect], the row that links the pilot; [empty], the
 * nothing-to-suggest line. The picks need the pilot's own data (NextUpLoader asks crew.plan only when connected), so an
 * unlinked pilot gets the connect row and no pricing skeleton or failure hint: those picks are not coming either way.
 */
internal data class NextUpParts(
    val loading: Boolean = false,
    val rows: List<NextUpStep> = emptyList(),
    val pricing: Boolean = false,
    val marketFailed: Boolean = false,
    val connect: String? = null,
    val empty: Boolean = false,
)

internal fun nextUpSectionParts(state: NextUpState): NextUpParts {
    if (!state.loaded) return NextUpParts(loading = true)
    val rows = state.steps.take(NEXT_UP_MAX)
    val pricing = state.connected && !state.pricing && state.market == NextUpMarket.Loading
    val marketFailed = state.connected && !state.pricing && state.market == NextUpMarket.Failed
    return NextUpParts(
        rows = rows,
        pricing = pricing,
        marketFailed = marketFailed,
        connect = if (state.connected) null else nextUpConnectText(state.pilot),
        // With the market failed the hint says why the list is short; it doesn't also say there is nothing.
        empty = state.connected && rows.isEmpty() && !pricing && !marketFailed,
    )
}

/**
 * One row as one spoken line: "Label. Title. Why. Figure note. Button", e.g. "Jobs. Deliver 1 finished job. Fiofka can
 * collect the output and start the next run. 1 ready. Open jobs".
 */
internal fun nextUpSpoken(step: NextUpStep): String =
    nextUpSentences(step.label, step.title, step.why, nextUpSpokenFigure(step.figure, step.note), step.button)

/**
 * The Plan tab's Next up: a [PageSection] with up to five rows in one flush card, each opening its screen through
 * [onOpen]; a pilot who isn't linked gets a row that calls [onConnect] after the rows there are. Skeleton rows while the
 * first answer or the market picks are on their way, a hint when the market failed, a line when there is nothing to
 * suggest. The first answer cross-fades in (LoadingCrossfade); rows never enter one by one.
 */
@Composable
<<<<<<< HEAD
fun NextUpSection(state: NextUpState, onOpen: (NextUpStep) -> Unit, onConnect: () -> Unit, modifier: Modifier = Modifier, title: String? = "Next up") {
    val parts = nextUpSectionParts(state)
    val c = Echelon.colors
    val haptics = rememberHaptics()
    PageSection(title, modifier, count = parts.rows.size.takeIf { it > 0 }) {
=======
fun NextUpSection(state: NextUpState, onOpen: (NextUpStep) -> Unit, onConnect: () -> Unit, modifier: Modifier = Modifier) {
    val parts = nextUpSectionParts(state)
    val c = Echelon.colors
    val haptics = rememberHaptics()
    PageSection("Next up", modifier, count = parts.rows.size.takeIf { it > 0 }) {
>>>>>>> origin/main
        LoadingCrossfade(parts.loading, Modifier.fillMaxWidth(), skeleton = { SkeletonRows(rows = 2, height = 56.dp) }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Layout.blockGap)) {
                if (parts.rows.isNotEmpty() || parts.connect != null) EchelonCard(padding = false) {
                    parts.rows.forEachIndexed { i, step ->
                        if (i > 0) Hairline()
                        NextUpRow(step) { haptics.select(); onOpen(step) }
                    }
                    parts.connect?.let { text ->
                        if (parts.rows.isNotEmpty()) Hairline()
                        ConnectRow(text) { haptics.select(); onConnect() }
                    }
                }
                if (parts.empty) Text(NEXT_UP_EMPTY, style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
                // The two pricing rows fade out as the picks arrive, and the column eases to its new height.
                AnimatedVisibility(parts.pricing, enter = fadeIn(), exit = fadeOut()) { PricingSkeleton() }
                if (parts.marketFailed) Text(NEXT_UP_FAILED, style = Echelon.type.label, color = c.textMuted)
            }
        }
    }
}

/** Two 56 dp skeleton rows under "Pricing tonight’s options…" (the website's skel-rows). */
@Composable
private fun PricingSkeleton() = SkeletonRows(rows = 2, height = 56.dp, label = NEXT_UP_PRICING)

/**
 * One step: its label (the warn tone for an alert, the label only), title and one line of why on the left; the figure
 * over its note on the right. The whole row is the one target, at least 72 dp (heightIn: it grows with the font), read
 * as one line ([nextUpSpoken]) with the website's button words as its click label.
 */
@Composable
private fun NextUpRow(step: NextUpStep, onClick: () -> Unit) {
    val c = Echelon.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.rowThreeLine)
            .pressScale(interaction, Press.scale)
            .clickable(interaction, ripple(color = c.text), onClickLabel = step.button, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = nextUpSpoken(step) }
            .padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The row reads as one line (nextUpSpoken); its pieces stay silent.
        Row(Modifier.weight(1f).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(step.label, style = Echelon.type.overline, color = if (step.kind == "alert") Tone.Warn.color() else c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(step.title, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(step.why, Modifier.padding(top = Spacing.xxs), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val figure = step.figure?.takeIf { it.isNotBlank() }
            val note = step.note?.takeIf { it.isNotBlank() }
            if (figure != null || note != null) Column(Modifier.widthIn(max = FigureMax), horizontalAlignment = Alignment.End) {
                if (figure != null) Text(figure, style = Echelon.type.num, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
                if (note != null) Text(note, style = Echelon.type.label, color = c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
            }
        }
    }
}

/** The figure column's widest: a long note ("Exploration readiness") ellipsizes rather than squeeze the title. */
private val FigureMax = 132.dp

/** "Connect Fiofka to see your next moves": one target that opens the sign-in. */
@Composable
private fun ConnectRow(text: String, onClick: () -> Unit) {
    val c = Echelon.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine)
            .pressScale(interaction, Press.scale)
            .clickable(interaction, ripple(color = c.text), onClickLabel = "Connect", role = Role.Button, onClick = onClick)
            .padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.text)
        Icon(EchelonIcons.Chevron, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint)
    }
}
