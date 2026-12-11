package com.echelon.eve.fly.killmails

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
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
import com.echelon.eve.ui.components.ProgressBar
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.TypeArt
import com.echelon.eve.ui.components.TypeIcon
import com.echelon.eve.ui.components.color
import com.echelon.eve.ui.format.compactNumber
import com.echelon.eve.ui.format.formatDate
import com.echelon.eve.ui.format.formatDateTime
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing

private fun KillRole.tone() = if (this == KillRole.Kill) Tone.Ok else Tone.Danger
private fun KillRole.label() = if (this == KillRole.Kill) "Kill" else "Loss"
private fun count(n: Long) = if (n >= 10_000) compactNumber(n.toDouble()) else "%,d".format(n)

/** Fly › Killmails: the flying pilot's recent kills and losses, newest first, filtered by [filter]. */
@Composable
fun KillmailsScreen(
    pilot: Pilot?,
    ui: KillmailsUi,
    filter: KillFilter,
    onFilter: (KillFilter) -> Unit,
    onOpen: (KillmailRef) -> Unit,
    modifier: Modifier = Modifier,
) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    when {
        ui.loading -> SkeletonRows(rows = 4, label = "Loading ${pilot.displayName}'s killmails…")
        ui.note != null && ui.rows.isEmpty() -> ErrorState("Killmails unavailable", ui.note)
        ui.rows.isEmpty() -> EmptyState("No recent kills or losses.", title = "All quiet", icon = EchelonIcons.Check)
        else -> {
            StatRow(Modifier) {
                StatTile("Kills", ui.kills.toDouble(), Modifier.weight(1f), tone = if (ui.kills > 0) Tone.Ok else Tone.Neutral)
                StatTile("Losses", ui.losses.toDouble(), Modifier.weight(1f), tone = if (ui.losses > 0) Tone.Danger else Tone.Neutral)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                KillFilter.entries.forEach { f -> ChoiceChip(f.label, selected = f == filter, onClick = { onFilter(f) }) }
            }
            val shown = ui.rows.filter { filter.keeps(it.ref.role) }
            SectionHeader(filter.label, subtitle = "${shown.size} recorded")
            if (shown.isEmpty()) EmptyState(if (filter == KillFilter.Kills) "No recent kills." else "No recent losses.", title = "None here", icon = EchelonIcons.Check)
            else EchelonCard(padding = false) {
                shown.forEachIndexed { i, row ->
                    if (i > 0) Hairline()
                    KillmailRow(row, onClick = { onOpen(row.ref) })
                }
            }
        }
    }
}

@Composable
private fun KillmailRow(row: KillmailRowUi, onClick: () -> Unit) {
    val c = Echelon.colors
    val r = row.ref
    val subtitle = buildString {
        append(row.systemName)
        if (row.counterpart.isNotBlank()) append(" · ").append(row.counterpart)
    }
    val meta = buildString {
        append(r.attackers).append(if (r.attackers == 1) " attacker" else " attackers")
        if (r.role == KillRole.Kill && r.finalBlow) append(" · final blow")
    }
    ListRow(
        title = row.shipName,
        supporting = subtitle,
        meta = meta,
        onClick = onClick,
        leading = { ShipRender(r.shipTypeId, 36.dp) },
        trailing = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Tag(r.role.label(), tone = r.role.tone())
                val figure = if (r.role == KillRole.Kill) r.dealt else r.damageTaken
                if (figure != null) Text("${compactNumber(figure.toDouble())} dmg", style = MaterialTheme.typography.bodySmall, color = r.role.tone().color())
                Text(formatDate(r.time), style = MaterialTheme.typography.labelSmall, color = c.textFaint)
            }
        },
    )
}

@Composable
private fun ShipRender(typeId: Long, size: androidx.compose.ui.unit.Dp) {
    AsyncImage(
        EveImages.typeRender(typeId, size),
        contentDescription = null,
        modifier = Modifier.size(size).clip(RoundedCornerShape(Radii.control)).background(Echelon.colors.surfaceSunk),
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun Avatar(characterId: Long?, fallbackTypeId: Long?, size: androidx.compose.ui.unit.Dp) {
    val shape = RoundedCornerShape(Radii.control)
    val url = characterId?.let { EveImages.portrait(it, size) } ?: fallbackTypeId?.let { EveImages.typeIcon(it, size) }
    if (url == null) { androidx.compose.foundation.layout.Box(Modifier.size(size).clip(shape).background(Echelon.colors.surfaceSunk)); return }
    AsyncImage(url, contentDescription = null, modifier = Modifier.size(size).clip(shape).background(Echelon.colors.surfaceSunk), contentScale = ContentScale.Crop)
}

/**
 * One killmail: the victim, the attackers by damage with the final blow marked, and the items destroyed or dropped. On a
 * loss, [onAddToJournal] (when given) adds an "Add to journal" button that starts a Logbook entry from it.
 */
@Composable
fun KillmailDetailScreen(ui: KillmailDetailUi, onRetry: () -> Unit, onItem: (Long) -> Unit, modifier: Modifier = Modifier, onAddToJournal: ((KillmailRef) -> Unit)? = null) = FlyPage(modifier) {
    val km = ui.killmail
    val addToJournal: @Composable () -> Unit = {
        if (onAddToJournal != null && ui.ref.role == KillRole.Loss) SecondaryButton("Add to journal", { onAddToJournal(ui.ref) }, Modifier.fillMaxWidth())
    }
    when {
        ui.loading -> SkeletonRows(rows = 6, label = "Reading the killmail…")
        km == null -> {
            ErrorState("Killmail not loaded", ui.note ?: "ESI did not answer.") { SecondaryButton("Try again", onRetry) }
            addToJournal()
        }
        else -> {
            VictimCard(ui, km)
            addToJournal()
            StatRow(Modifier) {
                StatTile("Attackers", km.attackers.size.toDouble(), Modifier.weight(1f))
                StatTile("Destroyed", km.destroyedCount.toDouble(), Modifier.weight(1f), tone = Tone.Danger)
                StatTile("Dropped", km.droppedCount.toDouble(), Modifier.weight(1f), tone = Tone.Ok)
            }
            SectionHeader("Attackers", subtitle = "By damage · ${count(km.totalDamage)} total")
            EchelonCard(padding = false) {
                ui.attackers.forEachIndexed { i, a ->
                    if (i > 0) Hairline()
                    AttackerRow(a)
                }
            }
            if (ui.slots.isEmpty()) EmptyState("The killmail lists no items: the ship was empty.", title = "No items", icon = EchelonIcons.Check)
            ui.slots.forEach { (slot, items) ->
                SectionHeader(slot.label, subtitle = "${items.size} ${if (items.size == 1) "line" else "lines"}")
                EchelonCard(padding = false) {
                    items.forEachIndexed { i, item ->
                        if (i > 0) Hairline()
                        ItemRow(item, onClick = { onItem(item.item.typeId) })
                    }
                }
            }
        }
    }
}

@Composable
private fun VictimCard(ui: KillmailDetailUi, km: Killmail) {
    val c = Echelon.colors
    val role = ui.ref.role
    EchelonCard(tone = role.tone()) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            ShipRender(km.victim.shipTypeId, 72.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Tag(role.label(), tone = role.tone())
                Text(ui.shipName, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ui.victimName, style = MaterialTheme.typography.bodyMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (ui.victimAffiliation.isNotBlank()) Text(ui.victimAffiliation, style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Avatar(km.victim.characterId, null, 48.dp)
        }
        Hairline()
        KeyValueRow("System", ui.systemName)
        KeyValueRow("Time (EVE)", formatDateTime(km.time))
        KeyValueRow("Damage taken", count(km.victim.damageTaken), numeric = true)
    }
}

@Composable
private fun AttackerRow(a: AttackerUi) {
    val c = Echelon.colors
    val tone = when {
        a.attacker.finalBlow -> Tone.Accent
        a.isPilot -> Tone.Ok
        else -> Tone.Neutral
    }
    Column(
        Modifier.fillMaxWidth().then(if (a.attacker.finalBlow) Modifier.background(c.accentSoft) else Modifier)
            .padding(horizontal = Spacing.md, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Avatar(a.attacker.characterId, a.attacker.shipTypeId, 36.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(a.name, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = listOfNotNull(a.shipName, a.weaponName).joinToString(" · ")
                if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (a.affiliation.isNotBlank()) Text(a.affiliation, style = Echelon.type.label, color = c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (a.attacker.finalBlow) Tag("Final blow", tone = Tone.Accent)
                else if (a.isPilot) Tag("You", tone = Tone.Ok)
                Text(count(a.attacker.damageDone), style = Echelon.type.num, color = c.text)
                Text("${(a.share * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = c.textFaint)
            }
        }
        ProgressBar(a.share, color = if (tone == Tone.Neutral) c.accent else tone.color())
    }
}

@Composable
private fun ItemRow(item: ItemUi, onClick: () -> Unit) {
    val c = Echelon.colors
    val i = item.item
    ListRow(
        title = item.name,
        supporting = listOfNotNull("Copy".takeIf { i.isCopy }, "Inside a container".takeIf { i.inContainer }).joinToString(" · ").ifEmpty { null },
        onClick = onClick,
        leading = { TypeIcon(i.typeId, size = 32.dp, name = item.name, art = TypeArt.guess(item.name, copy = i.isCopy)) },
        trailing = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (i.destroyed > 0) Text("${count(i.destroyed)} destroyed", style = MaterialTheme.typography.bodySmall, color = c.danger)
                if (i.dropped > 0) Text("${count(i.dropped)} dropped", style = MaterialTheme.typography.bodySmall, color = c.ok)
            }
        },
    )
}
