package com.echelon.eve.fly.killmails

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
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
import com.echelon.eve.ui.format.compactNumber
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun KillmailsScreen(pilot: Pilot?, ui: KillmailsUi, modifier: Modifier = Modifier) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    when {
        ui.loading -> SkeletonRows(rows = 4, label = "Loading ${pilot.displayName}'s losses…")
        ui.note != null && ui.losses.isEmpty() -> ErrorState("Killmails unavailable", ui.note)
        ui.losses.isEmpty() -> EmptyState("No recent losses.", title = "All clear", icon = EchelonIcons.Check)
        else -> {
            StatRow(Modifier) {
                StatTile("Recent Losses", ui.losses.size.toDouble(), Modifier.weight(1f))
            }
            SectionHeader("Losses", subtitle = "${ui.losses.size} recorded")
            EchelonCard(padding = false) {
                ui.losses.forEachIndexed { i, loss ->
                    if (i > 0) Hairline()
                    LossRow(loss)
                }
            }
        }
    }
}

@Composable
private fun LossRow(loss: LossUi) {
    val c = Echelon.colors
    val subtitle = buildString {
        append(loss.systemName)
        append(" · ")
        append(loss.attackerCount)
        append(if (loss.attackerCount == 1) " attacker" else " attackers")
        if (loss.finalBlowCorpName.isNotBlank()) {
            append(" · ")
            append(loss.finalBlowCorpName)
        }
    }

    ListRow(
        title = loss.shipName,
        supporting = subtitle,
        leading = {
            AsyncImage(
                EveImages.typeRender(loss.shipTypeId, 32.dp),
                contentDescription = null,
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(Radii.control)),
                contentScale = ContentScale.Fit,
            )
        },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                if (loss.damageTaken != null) {
                    Text(
                        "${compactNumber(loss.damageTaken.toDouble())} dmg",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.danger,
                    )
                }
                Text(
                    formatDate(loss.time),
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textFaint,
                )
            }
        },
    )
}

private fun formatDate(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.of("UTC")).toLocalDate()
        .format(DateTimeFormatter.ofPattern("d MMM yyyy"))
}.getOrDefault(iso)
