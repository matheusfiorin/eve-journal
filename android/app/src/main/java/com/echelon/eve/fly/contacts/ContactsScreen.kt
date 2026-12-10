package com.echelon.eve.fly.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.FlyPage
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.EveImages
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii

/**
 * The standing badge's colours, AA on every card surface (ColorContrastTest): Excellent (+5 and above) is a solid blue
 * fill under dark text, so it reads strongest; Good (the theme's info cyan) and Bad (danger) are tinted outlines whose
 * text is the band's colour over a [TINT_ALPHA] wash of it.
 */
internal object StandingPalette {
    /** Excellent's fill; textOnAccent on it is 6.8:1 (the old #3D6EF2 text was 3.4:1 on its own wash). */
    val Excellent = Color(0xFF6B9BFF)
    /** The wash behind an outlined badge's text: light enough that the band's colour stays AA on the hull's lightest surface. */
    const val TINT_ALPHA = .08f
}

/** The band's colour: red below zero, blue from zero, a brighter, filled blue from +5. */
@Composable
private fun StandingBand.color(): Color = when (this) {
    StandingBand.Bad -> Echelon.colors.danger
    StandingBand.Good -> Echelon.colors.info
    StandingBand.Excellent -> StandingPalette.Excellent
}

/** Fly › Contacts: the pilot's contacts by label, coloured by standing, with a search over names, kinds and labels. */
@Composable
fun ContactsScreen(
    pilot: Pilot?,
    ui: ContactsUi,
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    val book = ui.book
    val c = Echelon.colors
    when {
        ui.loading -> SkeletonRows(rows = 6, label = "Loading ${pilot.displayName}'s contacts…")
        book == null -> ErrorState("Contacts unavailable", ui.note ?: "No contacts synced yet.", tone = Tone.Warn)
        book.contacts.isEmpty() -> EmptyState("${pilot.displayName} has no contacts in EVE.", title = "No contacts", icon = EchelonIcons.Wing)
        else -> {
            val counts = remember(book) { bandCounts(book) }
            StatRow(Modifier) {
                StatTile("Contacts", book.contacts.size.toDouble(), Modifier.weight(1f))
                StatTile("Positive", ((counts[StandingBand.Good] ?: 0) + (counts[StandingBand.Excellent] ?: 0)).toDouble(), Modifier.weight(1f), tone = Tone.Info)
                StatTile("Negative", (counts[StandingBand.Bad] ?: 0).toDouble(), Modifier.weight(1f), tone = if ((counts[StandingBand.Bad] ?: 0) > 0) Tone.Danger else Tone.Neutral)
            }
            if (ui.note != null) Text(ui.note, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            OutlinedTextField(
                query, onQuery, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Search contacts or labels") },
                leadingIcon = { Icon(EchelonIcons.Search, null, Modifier.size(18.dp), tint = c.textMuted) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(EchelonIcons.Close, "Clear search", Modifier.size(18.dp), tint = c.textMuted) } },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text),
            )
            val groups = remember(book, ui.names, query) { groupContacts(book, ui.names, query) }
            if (groups.isEmpty()) EmptyState("No contact matches “${query.trim()}”.", title = "Nothing found", icon = EchelonIcons.Search)
            groups.forEach { g ->
                SectionHeader(g.name, subtitle = if (g.contacts.size == 1) "1 contact" else "${g.contacts.size} contacts")
                EchelonCard(padding = false) {
                    g.contacts.forEachIndexed { i, contact ->
                        if (i > 0) Hairline()
                        ContactRow(contact, contactName(contact, ui.names))
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactRow(contact: Contact, name: String) {
    val notes = listOfNotNull(contact.kind.label, "Watched".takeIf { contact.watched }, "Blocked".takeIf { contact.blocked })
    ListRow(
        title = name,
        supporting = notes.joinToString(" · "),
        leading = { ContactImage(contact) },
        trailing = { StandingBadge(contact.standing) },
    )
}

@Composable
private fun StandingBadge(standing: Double) {
    val band = bandOf(standing)
    val color = band.color()
    val filled = band == StandingBand.Excellent
    val shape = RoundedCornerShape(Radii.chip)
    val text = formatStanding(standing)
    Box(
        Modifier.widthIn(min = 48.dp).clip(shape).background(if (filled) color else color.copy(alpha = StandingPalette.TINT_ALPHA))
            .border(1.dp, if (filled) color else color.copy(alpha = .55f), shape)
            .padding(horizontal = 8.dp, vertical = 3.dp).semantics { contentDescription = "Standing $text" },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (filled) Echelon.colors.textOnAccent else color, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** A portrait for a character, a logo for a corporation or alliance; a faction gets a plain tile with its initial. */
@Composable
private fun ContactImage(contact: Contact) {
    val shape = RoundedCornerShape(Radii.control)
    val size = 36.dp
    val c = Echelon.colors
    val url = when (contact.kind) {
        ContactKind.Character -> EveImages.portrait(contact.id, size)
        ContactKind.Corporation -> EveImages.corpLogo(contact.id, size)
        ContactKind.Alliance -> EveImages.allianceLogo(contact.id, size)
        ContactKind.Faction -> null
    }
    val ring = bandOf(contact.standing).color()
    val frame = Modifier.size(size).clip(shape).background(c.surfaceSunk).border(1.dp, ring.copy(alpha = .6f), shape)
    if (url == null) Box(frame, contentAlignment = Alignment.Center) { Text(contact.kind.label.take(1), style = MaterialTheme.typography.labelLarge, color = c.textMuted) }
    else AsyncImage(url, contentDescription = null, modifier = frame, contentScale = ContentScale.Crop)
}
