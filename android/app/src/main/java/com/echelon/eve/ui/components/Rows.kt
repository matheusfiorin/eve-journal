package com.echelon.eve.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.motion.pressScale
import com.echelon.eve.ui.motion.sharedText
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.runtime.remember
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Press
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing

/**
 * A list row (the web's .opp): an optional leading slot (portrait, icon, security badge), a title, one supporting line
 * ([supportingLines] lets a row that needs it wrap to two, and [titleLines] does the same for a long title such as an
 * item name), an optional [meta] line in the small label face, and a trailing slot (a figure, a tag). Its minimum
 * height follows its lines (48 dp for a title alone, 56 with more), set with heightIn so it grows with the font scale.
 * With [onClick] it shows a chevron unless [trailing] is set; pair it with Modifier.sharedContainer for list → detail.
 * Rows don't take part in the staggered entrance: the card or page section around them does.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    meta: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    supportingLines: Int = 1,
    titleLines: Int = 1,
) {
    val c = Echelon.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().heightIn(min = if (supporting == null && meta == null) Dimens.rowOneLine else Dimens.rowTwoLine)
            .then(if (onClick != null) Modifier.pressScale(interaction, Press.scale).clickable(interaction, ripple(color = c.text), onClick = onClick) else Modifier)
            .padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) Box(contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = titleLines.coerceAtLeast(1), overflow = TextOverflow.Ellipsis)
            if (supporting != null) Text(supporting, Modifier.padding(top = Spacing.xxs), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = supportingLines.coerceAtLeast(1), overflow = TextOverflow.Ellipsis)
            if (meta != null) Text(meta, style = Echelon.type.label, color = c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            trailing != null -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically, content = trailing)
            onClick != null -> Icon(EchelonIcons.Chevron, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint)
        }
    }
}

/**
 * A hub row: where a tap leads. The icon on a small tile with the formation's cut corner (the mark of what opens), the
 * title and one supporting line, an optional live [value] on the right (a countdown, a count, ISK) in its [valueTone],
 * and a chevron. At least [Dimens.navRow] tall (heightIn, so it grows with the font scale). One target with the role of
 * a button: the whole row is read as one ("Timers, Gas site in Tama · 2 running, 4 min left"), [valueDescription]
 * standing in for the value where the figure reads badly aloud. With [sharedKey] (the hub's subKey) its title flies
 * into the opened screen's back bar; put Modifier.sharedContainer(sharedKey) on [modifier] for the container morph.
 * Rows of a section sit flush in an EchelonCard(padding = false), hairlines between them.
 */
@Composable
fun NavRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    value: String? = null,
    valueTone: Tone = Tone.Neutral,
    valueDescription: String? = null,
    sharedKey: String? = null,
    onClickLabel: String = "Open $title",
) {
    val c = Echelon.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().heightIn(min = Dimens.navRow)
            .pressScale(interaction, Press.scale)
            .clickable(interaction, ripple(color = c.accent), onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically,
    ) {
        val tile = RoundedCornerShape(Radii.control)
        Box(Modifier.size(Dimens.navTile).clip(tile).background(c.surface2).border(1.dp, c.line, tile), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(NavTileIcon), tint = c.textMuted)
        }
        Column(Modifier.weight(1f)) {
            Text(title, if (sharedKey != null) Modifier.sharedText("$sharedKey:title") else Modifier, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (supporting != null) Text(supporting, Modifier.padding(top = Spacing.xxs), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (value != null) Text(value, if (valueDescription != null) Modifier.clearAndSetSemantics { contentDescription = valueDescription } else Modifier,
            style = Echelon.type.num, color = if (valueTone == Tone.Neutral) c.text else valueTone.color(), maxLines = 1)
        Icon(EchelonIcons.Chevron, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint)
    }
}

/** The icon on a NavRow's tile: 20 dp, so the 32 dp tile keeps a margin around it. */
private val NavTileIcon = 20.dp


/** Where a hairline between NavRows starts: under their text, past the icon tile. */
val NavRowDividerInset = Layout.rowPaddingH + Dimens.navTile + Spacing.md

/** A label and value on one line (the web's share-row / dl pairs), for detail screens. */
@Composable
fun KeyValueRow(label: String, value: String, modifier: Modifier = Modifier, numeric: Boolean = false) {
    val c = Echelon.colors
    Row(modifier.fillMaxWidth().padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
        Text(value, style = if (numeric) Echelon.type.num else MaterialTheme.typography.bodyMedium, color = c.text)
    }
}
