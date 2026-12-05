package com.echelon.eve.fly.contracts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.FlyPage
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.format.isk
import com.echelon.eve.ui.theme.Echelon
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ContractsScreen(pilot: Pilot?, ui: ContractsUi, modifier: Modifier = Modifier) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    when {
        ui.loading -> SkeletonRows(rows = 5, label = "Loading ${pilot.displayName}'s contracts…")
        ui.note != null && ui.outstanding.isEmpty() && ui.completed.isEmpty() -> ErrorState("Contracts unavailable", ui.note)
        else -> {
            if (ui.outstanding.isNotEmpty() || ui.completed.isNotEmpty()) {
                StatRow(Modifier.fillMaxWidth()) {
                    StatTile("Active", ui.outstanding.size.toDouble(), Modifier.weight(1f))
                    StatTile("Completed", ui.completed.size.toDouble(), Modifier.weight(1f))
                }
            }
            if (ui.outstanding.isNotEmpty()) {
                SectionHeader("Outstanding", subtitle = "${ui.outstanding.size} active")
                EchelonCard(padding = false) {
                    ui.outstanding.forEachIndexed { i, contract ->
                        if (i > 0) Hairline()
                        ContractRow(contract)
                    }
                }
            }
            if (ui.completed.isNotEmpty()) {
                SectionHeader("Completed", subtitle = "${ui.completed.size} recent")
                EchelonCard(padding = false) {
                    ui.completed.forEachIndexed { i, contract ->
                        if (i > 0) Hairline()
                        ContractRow(contract)
                    }
                }
            }
            if (ui.outstanding.isEmpty() && ui.completed.isEmpty()) {
                EmptyState("No contracts found.", title = "No contracts", icon = EchelonIcons.Logbook)
            }
        }
    }
}

@Composable
private fun ContractRow(contract: ContractUi) {
    val c = Echelon.colors
    val subtitle = buildString {
        append(contract.type)
        append(" · ")
        append(contract.status)
        if (contract.assigneeName.isNotBlank()) {
            append(" · To: ")
            append(contract.assigneeName)
        }
    }

    ListRow(
        title = contract.title,
        supporting = subtitle,
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                if (contract.price > 0) {
                    Text(isk(contract.price), style = MaterialTheme.typography.bodySmall, color = c.text)
                } else if (contract.reward > 0) {
                    Text(isk(contract.reward), style = MaterialTheme.typography.bodySmall, color = c.accent)
                }
                Text(
                    formatDate(contract.dateIssued),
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
