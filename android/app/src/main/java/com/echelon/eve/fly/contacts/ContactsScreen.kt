package com.echelon.eve.fly.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import com.echelon.eve.fly.PilotRefresh
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.AvatarRowDividerInset
import com.echelon.eve.ui.components.CollectionFilter
import com.echelon.eve.ui.components.CollectionGroup
import com.echelon.eve.ui.components.CollectionScreen
import com.echelon.eve.ui.components.CollectionSearch
import com.echelon.eve.ui.components.CollectionStatus
import com.echelon.eve.ui.components.EveImages
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SummaryLine
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii

/**
 * The standing badge's colours, AA on every card surface (ColorContrastTest): Excellent (+5 and above) is a solid blue
 * fill under dark text, so it reads strongest; Good (the theme's info blue) and Bad (danger) are tinted outlines whose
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

/**
 * Fly › Contacts: the pilot's contacts by label, coloured by standing, with a search over names, kinds and labels and
 * chips for the blues, the reds and the watched. A lazy list: a pilot can have a thousand contacts.
 */
@Composable
fun ContactsScreen(
    pilot: Pilot?,
    ui: ContactsUi,
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
    filter: ContactFilter = ContactFilter.All,
    onFilter: (ContactFilter) -> Unit = {},
    onRetry: (() -> Unit)? = null,
    refresh: PilotRefresh? = null,
) {
    val book = ui.book
    val status = when {
        pilot == null -> CollectionStatus.Empty("No pilot", "Choose who is flying at the top of the screen.", EchelonIcons.Pilot)
        ui.loading -> CollectionStatus.Loading("Loading ${pilot.displayName}'s contacts…")
        book == null -> CollectionStatus.Failed("Contacts unavailable", ui.note ?: "No contacts synced yet.", Tone.Warn, onRetry)
        book.contacts.isEmpty() -> CollectionStatus.Empty("No contacts", "${pilot.displayName} has no contacts in EVE.", EchelonIcons.Wing)
        else -> CollectionStatus.Ready
    }
    val groups = remember(book, ui.names, query, filter) {
        if (book == null) emptyList<CollectionGroup<Contact>>() else groupContacts(book, ui.names, query, filter).map { CollectionGroup(it.key, it.name, it.contacts) }
    }
    val counts = remember(book) { book?.let(::filterCounts).orEmpty() }
    val filters = ContactFilter.entries.filter { it != ContactFilter.Watched || (counts[it] ?: 0) > 0 }.map { f ->
        CollectionFilter(f.label, selected = f == filter, onClick = { onFilter(f) }, count = counts[f] ?: 0)
    }
    val q = query.trim()
    val summary: (@Composable () -> Unit)? = if (book != null && ui.note != null) { { SummaryLine(ui.note.orEmpty()) } } else null
    CollectionScreen(
        status = status,
        groups = groups,
        modifier = modifier,
        summary = summary,
        search = CollectionSearch(query, onQuery, "Search contacts or labels"),
        filters = filters,
        noMatch = if (q.isNotEmpty()) "No contact matches “$q”." else "No ${filter.label.lowercase()} contacts.",
        onClear = { onQuery(""); onFilter(ContactFilter.All) },
        dividerInset = AvatarRowDividerInset,
        refreshing = refresh?.refreshing == true,
        onRefresh = refresh?.refresh,
    ) { contact -> ContactRow(contact, contactName(contact, ui.names)) }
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
