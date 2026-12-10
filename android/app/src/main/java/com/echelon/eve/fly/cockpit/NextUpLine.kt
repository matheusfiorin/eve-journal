package com.echelon.eve.fly.cockpit

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.nextup.NextUpState
import com.echelon.eve.core.nextup.NextUpStep
import com.echelon.eve.ui.motion.pressScale
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Press
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing

// Next up on the Cockpit (specs/next-up.md, 2.2): the first row of the Plan tab's list as one line, never the list,
// never a skeleton or an empty state. Stateless; the Cockpit decides where it sits. NextUpLineTest pins the words.

/**
 * The row the Cockpit shows, or null when the line hides: nothing loaded yet, the pilot not linked, or nothing to
 * suggest. While the market still loads, a row that needs no market (the queue, jobs) is already there and shows.
 */
internal fun cockpitNextUp(state: NextUpState): NextUpStep? =
    if (!state.loaded || !state.connected) null else state.steps.firstOrNull()

/** The line as said aloud: "Next up. Title. Figure note. Button", the figure's slash read as "of" or "per". */
internal fun nextUpLineSpoken(step: NextUpStep): String {
    val figure = step.figure?.trim()?.takeIf { it.isNotEmpty() }?.let { FRACTION.replace(it) { m -> "${m.groupValues[1]} of ${m.groupValues[2]}" } }
    val note = step.note?.trim()?.takeIf { it.isNotEmpty() }?.replace("/", " per ")
    val number = listOfNotNull(figure, note).joinToString(" ")
    return listOf("Next up", step.title, number, step.button)
        .mapNotNull { p -> p.trim().trimEnd('.').trim().takeIf { it.isNotEmpty() } }.joinToString(". ")
}

private val FRACTION = Regex("""^(\d+)/(\d+)$""")

/**
 * One 56 dp line (heightIn: it grows with the font): "Next up" over the step's title on the left, the figure over its
 * note on the right, on a flat panel like the Cockpit's cards. A tap opens the step ([onOpen], the website's button
 * words as its click label); a long press opens the whole list on the Plan tab ([onSeeAll], "See all"). One node for
 * TalkBack ([nextUpLineSpoken]). Nothing on it animates: on the Cockpit only the most urgent thing moves.
 */
// combinedClickable is stable in today's Compose; the opt-in keeps an older foundation compiling too.
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NextUpLine(step: NextUpStep, onOpen: () -> Unit, onSeeAll: () -> Unit, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    val shape = RoundedCornerShape(Radii.panel)
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine)
            .pressScale(interaction, Press.scale)
            .clip(shape).background(c.surface1).border(1.dp, c.line, shape)
            .combinedClickable(
                interactionSource = interaction, indication = ripple(color = c.text),
                onClickLabel = step.button, role = Role.Button,
                onLongClickLabel = "See all", onLongClick = onSeeAll,
                onClick = onOpen,
            )
            .semantics { contentDescription = nextUpLineSpoken(step) }
            .padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The line reads as one (nextUpLineSpoken); its pieces stay silent.
        Row(Modifier.weight(1f).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Next up", style = Echelon.type.overline, color = c.textFaint, maxLines = 1)
                Text(step.title, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val figure = step.figure?.takeIf { it.isNotBlank() }
            val note = step.note?.takeIf { it.isNotBlank() }
            if (figure != null || note != null) Column(Modifier.widthIn(max = 132.dp), horizontalAlignment = Alignment.End) {
                if (figure != null) Text(figure, style = Echelon.type.num, color = c.text, maxLines = 1, textAlign = TextAlign.End)
                if (note != null) Text(note, style = Echelon.type.label, color = c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
            }
        }
    }
}
