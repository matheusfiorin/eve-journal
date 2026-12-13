package com.echelon.eve.fly.mail

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.FlyPage
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.EveImages
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.format.formatDate
import com.echelon.eve.ui.format.formatDateTime
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing

private fun MailUi.sender(m: MailHeader): String = m.from?.let { names[it] ?: "Pilot $it" } ?: "Unknown sender"

/** Fly › Mail: the pilot's newest EVE mail, one label or mailing list at a time ([group] is the open one's key). */
@Composable
fun MailScreen(
    pilot: Pilot?,
    ui: MailUi,
    group: MailGroup?,
    onGroup: (MailGroup) -> Unit,
    onOpen: (MailHeader) -> Unit,
    modifier: Modifier = Modifier,
) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    val box = ui.box
    when {
        ui.loading -> SkeletonRows(rows = 5, label = "Loading ${pilot.displayName}'s mail…")
        box == null -> ErrorState("Mail unavailable", ui.note ?: "No mail synced yet.", tone = Tone.Warn)
        box.mails.isEmpty() && ui.groups.isEmpty() -> EmptyState("No EVE mail yet.", title = "Empty inbox", icon = EchelonIcons.Check)
        else -> {
            StatRow(Modifier) {
                StatTile("Unread", ui.unread.toDouble(), Modifier.weight(1f), tone = if (ui.unread > 0) Tone.Accent else Tone.Neutral)
                StatTile("Newest", box.mails.size.toDouble(), Modifier.weight(1f), note = "kept from EVE")
            }
            if (ui.note != null) Text(ui.note, style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                ui.groups.forEach { g -> ChoiceChip(if (g.unread > 0) "${g.name} · ${g.unread}" else g.name, selected = g.key == group?.key, onClick = { onGroup(g) }, role = Role.Tab) }
            }
            if (group != null) {
                SectionHeader(group.name, subtitle = if (group.isList) "Mailing list · ${group.mails.size} kept" else "${group.mails.size} kept")
                if (group.mails.isEmpty()) EmptyState("Nothing here among the newest mail.", title = "No mail", icon = EchelonIcons.Check)
                else EchelonCard(padding = false) {
                    group.mails.forEachIndexed { i, m ->
                        if (i > 0) Hairline()
                        MailRow(m, ui.sender(m), onClick = { onOpen(m) })
                    }
                }
            }
        }
    }
}

@Composable
private fun MailRow(m: MailHeader, sender: String, onClick: () -> Unit) {
    val c = Echelon.colors
    ListRow(
        title = m.subject.ifBlank { "(no subject)" },
        supporting = sender,
        onClick = onClick,
        leading = { Avatar(m.from) },
        trailing = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(formatDate(m.time), style = MaterialTheme.typography.labelSmall, color = c.textFaint)
                if (!m.read) Box(Modifier.size(8.dp).clip(CircleShape).background(c.accent))
            }
        },
    )
}

@Composable
private fun Avatar(characterId: Long?) {
    val shape = RoundedCornerShape(Radii.control)
    val size = 36.dp
    if (characterId == null) { Box(Modifier.size(size).clip(shape).background(Echelon.colors.surfaceSunk)); return }
    AsyncImage(EveImages.portrait(characterId, size), contentDescription = null, modifier = Modifier.size(size).clip(shape).background(Echelon.colors.surfaceSunk), contentScale = ContentScale.Crop)
}

/** One mail: who sent it to whom, its labels, and the body as text (web links open in the browser; in-game links are marked). */
@Composable
fun MailReaderScreen(ui: MailMessageUi, box: MailBox, names: Map<Long, String>, onRetry: () -> Unit, modifier: Modifier = Modifier) = FlyPage(modifier) {
    val m = ui.header
    val c = Echelon.colors
    EchelonCard {
        Text(m.subject.ifBlank { "(no subject)" }, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Avatar(m.from)
            Column(Modifier.weight(1f)) {
                Text(m.from?.let { names[it] ?: "Pilot $it" } ?: "Unknown sender", style = MaterialTheme.typography.bodyMedium, color = c.text)
                Text(formatDateTime(m.time), style = MaterialTheme.typography.labelSmall, color = c.textFaint)
            }
        }
        if (m.to.isNotEmpty()) KeyValueRow("To", m.to.joinToString(", ") { recipientName(it, names, box.lists) })
        val labels = m.labels.map { id -> box.labels.firstOrNull { it.id == id }?.name ?: defaultLabelName(id) }
        if (labels.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) { labels.forEach { Tag(it) } }
    }
    val body = ui.body
    when {
        ui.loading -> SkeletonRows(rows = 6, height = 14.dp, label = "Reading the mail…")
        body == null -> ErrorState("Mail not loaded", ui.note ?: "The backend did not answer.") { SecondaryButton("Try again", onRetry) }
        else -> EchelonCard {
            if (body.text.isBlank()) Text("This mail has no text.", style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
            else SelectionContainer { Text(styled(body), style = MaterialTheme.typography.bodyMedium, color = c.text) }
            if (ui.truncated) Text("The mail is longer than this; open it in EVE to read the rest.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
    }
}

/** The body's spans as an AnnotatedString: only http and https links get a link annotation, opened by the system browser. */
@Composable
internal fun styled(body: MailText): AnnotatedString {
    val c = Echelon.colors
    val linkStyle = TextLinkStyles(SpanStyle(color = c.accentStrong, textDecoration = TextDecoration.Underline))
    return buildAnnotatedString {
        append(body.text)
        for (s in body.spans) {
            if (s.bold || s.italic || s.underline) addStyle(SpanStyle(
                fontWeight = if (s.bold) FontWeight.SemiBold else null,
                fontStyle = if (s.italic) FontStyle.Italic else null,
                textDecoration = if (s.underline) TextDecoration.Underline else null,
            ), s.start, s.end)
            if (s.url != null) addLink(LinkAnnotation.Url(s.url, linkStyle), s.start, s.end)
            else if (s.gameLink) addStyle(SpanStyle(color = c.accent), s.start, s.end)
        }
    }
}
