package com.echelon.eve.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.echelon.eve.ui.motion.NoEntrance
import com.echelon.eve.ui.motion.Starfield
import com.echelon.eve.ui.motion.entrance
import com.echelon.eve.ui.motion.pressScale
import com.echelon.eve.ui.theme.Backdrop
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing
import com.echelon.eve.ui.theme.formationShape

/**
 * The app ground: flat hull gray. The colours' `bgGrid` still feeds a plotting grid of dots (every 24 dp, brighter
 * every 96 dp), but it is transparent on the hull, so nothing is drawn unless a palette gives it a colour. Static:
 * drawn once per size. The OLED backdrop is true black with no grid.
 */
@Composable
fun GridBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = Echelon.colors
    val grid = Echelon.backdrop != Backdrop.Oled && c.bgGrid.alpha > 0f
    Box(modifier.background(c.bg).drawWithCache {
        val step = 24.dp.toPx()
        val minor = ArrayList<Offset>(); val major = ArrayList<Offset>()
        if (grid) {
            for (i in 0..(size.width / step).toInt()) for (j in 0..(size.height / step).toInt()) {
                (if (i % 4 == 0 && j % 4 == 0) major else minor) += Offset(i * step + step / 2, j * step + step / 2)
            }
        }
        val dot = 1.2.dp.toPx(); val bigDot = 2.dp.toPx()
        onDrawBehind {
            if (!grid) return@onDrawBehind
            drawPoints(minor, PointMode.Points, c.bgGrid, strokeWidth = dot, cap = StrokeCap.Round)
            drawPoints(major, PointMode.Points, c.bgGrid.copy(alpha = (c.bgGrid.alpha * 2.2f).coerceAtMost(1f)), strokeWidth = bigDot, cap = StrokeCap.Round)
        }
    }, content = content)
}

/** A hero area (a screen's top, the sign-in screen): plain by default; the animated starfield only when the user picked the Space backdrop. */
@Composable
fun HeroBackground(modifier: Modifier = Modifier, seed: Int = 7, content: @Composable BoxScope.() -> Unit) {
    if (Echelon.backdrop == Backdrop.Space) Starfield(modifier, seed = seed, content = content) else Box(modifier, content = content)
}

/**
 * The basic panel: a flat surface-1 plate with a 1 dp line border and [Radii.panel] (2 dp) corners; no shadow, no glow.
 * Clickable when [onClick] is set: a neutral ripple, and the card sinks a little under the finger ([pressScale]).
 * [tone] tints the ground and border for warnings and errors (pair it with a word or an icon: colour never stands
 * alone); [shape] swaps the silhouette (formationShape() for a card that leads somewhere). Enters with the screen's
 * staggered entrance. Children sit [gap] apart: 8 dp in a padded card, none without padding, so rows divided by a
 * [Hairline] sit flush (each row brings its own padding).
 */
@Composable
fun EchelonCard(
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Neutral,
    onClick: (() -> Unit)? = null,
    padding: Boolean = true,
    shape: Shape = RoundedCornerShape(Radii.panel),
    onClickLabel: String? = null,
    gap: Dp = if (padding) Spacing.sm else 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Echelon.colors
    val interaction = remember { MutableInteractionSource() }
    val edge = if (tone == Tone.Neutral) c.line else tone.color().copy(alpha = .5f)
    Column(
        modifier.entrance()
            .then(if (onClick != null) Modifier.pressScale(interaction) else Modifier)
            .clip(shape).background(if (tone == Tone.Neutral) c.surface1 else tone.soft().compositeOver(c.bg)).border(1.dp, edge, shape)
            .then(if (onClick != null) Modifier.clickable(interaction, ripple(color = c.text), onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
            .then(if (padding) Modifier.padding(Layout.cardPadding) else Modifier),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) { NoEntrance { content() } }
}

/**
 * The screen's main panel: the one bold element. A flat surface-1 plate with the top-end corner chamfered at 45° (the
 * chamfer is kept as a cue, not decoration), a 1 dp line border, and an instrument's tick ruler along the top (major
 * every 64 dp, minor every 8 dp). No gradient, no lit edge. [compact] (a planner's verdict) pads 16 dp on the sides
 * and bottom, [Layout.panelPaddingTop] under the ruler, and sets its blocks 8 dp apart.
 */
@Composable
fun PrimaryPanel(modifier: Modifier = Modifier, compact: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = Echelon.colors
    val shape = formationShape(Radii.cut, Radii.panel)
    Column(
        modifier.entrance().clip(shape).background(c.surface1)
            .border(1.dp, c.line, shape)
            .drawBehind {
                val cut = Radii.cut.toPx(); val inset = Radii.panel.toPx(); val w = size.width - cut
                val minor = 8.dp.toPx()
                for (i in 1..((w - inset) / minor).toInt()) { val tall = i % 8 == 0; val x = inset + i * minor; drawLine(if (tall) c.tick else c.line, Offset(x, 0f), Offset(x, (if (tall) 8 else 4).dp.toPx()), 1f) }
            }.then(if (compact) Modifier.padding(start = Layout.panelPadding, end = Layout.panelPadding, top = Layout.panelPaddingTop, bottom = Layout.panelPadding)
                else Modifier.padding(start = Spacing.xl, end = Spacing.xl, top = 24.dp, bottom = Spacing.xl)),
        verticalArrangement = Arrangement.spacedBy(if (compact) Spacing.sm else Spacing.md),
    ) { NoEntrance { content() } }
}

/**
 * The echelon mark: [count] short bars slanted at 45° and stepped like aircraft in echelon, fading back. Section
 * headers lead with it; heroes and the welcome screen use it larger. Neutral tick gray by default: it marks structure,
 * not state.
 */
@Composable
fun EchelonStripes(modifier: Modifier = Modifier, color: Color = Echelon.colors.tick, count: Int = 3, height: Dp = 10.dp) {
    Canvas(modifier.size(width = height * (count * .6f + .5f), height = height)) {
        val h = size.height; val bar = h * .32f; val gap = h * .6f
        for (i in 0 until count) {
            val x = i * gap
            val p = Path().apply { moveTo(x, h); lineTo(x + h * .5f, 0f); lineTo(x + h * .5f + bar, 0f); lineTo(x + bar, h); close() }
            drawPath(p, color.copy(alpha = 1f - i * (.55f / count)))
        }
    }
}

/**
 * A section heading on one line: the echelon stripes, the title, a count or short note on the right ([count],
 * [trailing], or a [subtitle] short enough to fit), and an action ("See all", a filter). 32 dp tall, 48 with an action
 * (its touch target). A long [subtitle] still goes on a second line; prefer saying it once on the screen instead.
 * Its own 12 dp on top separates it from the block above (with the page's 12 dp gap, sections read 24 dp apart).
 * Enters with the screen's staggered entrance.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    count: Int? = null,
    trailing: String? = null,
    action: (@Composable RowScope.() -> Unit)? = null,
) = SectionHeaderBar(title, modifier.entrance().padding(top = Layout.sectionGap - Layout.blockGap), subtitle, count, trailing, action)

/** A subtitle this short reads as a note beside the title ("12 contacts"); a longer one keeps its own line. */
internal const val INLINE_SUBTITLE_MAX = 24

/** The header's row itself, with no space around it (PageSection places it). */
@Composable
internal fun SectionHeaderBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    count: Int? = null,
    trailing: String? = null,
    action: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = Echelon.colors
    val note = trailing ?: count?.toString() ?: subtitle?.takeIf { it.length <= INLINE_SUBTITLE_MAX }
    val below = subtitle?.takeIf { it != note }
    Row(modifier.fillMaxWidth().heightIn(min = if (action != null) Dimens.touch else Dimens.sectionHeader), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EchelonStripes(height = 9.dp)
                Spacer(Modifier.width(Spacing.sm))
                Text(title, Modifier.semantics { heading() }, style = androidx.compose.material3.MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (below != null) Text(below, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        if (note != null) Text(note, Modifier.padding(start = Spacing.sm, end = if (action != null) Spacing.xs else 0.dp),
            style = if (trailing == null && count != null) Echelon.type.numSmall else Echelon.type.label, color = c.textFaint, maxLines = 1)
        action?.invoke(this)
    }
}

/** A hairline divider in the line colour. */
@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = Echelon.colors.line) {
    Canvas(modifier.fillMaxWidth().height(1.dp)) { drawLine(color, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
}

/** Centres [content] and caps its width at [Spacing.maxContent], so screens read well on tablets and in landscape. */
@Composable
fun ContentWidth(modifier: Modifier = Modifier, maxWidth: Dp = Spacing.maxContent, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxWidth).fillMaxWidth(), content = content)
    }
}
