package com.echelon.eve.fly.contracts

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.PilotRefresh
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.CollectionGroup
import com.echelon.eve.ui.components.CollectionScreen
import com.echelon.eve.ui.components.CollectionStatus
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SummaryLine
import com.echelon.eve.ui.format.formatDate
import com.echelon.eve.ui.format.isk
import com.echelon.eve.ui.theme.Echelon

/** The pilot's contracts: a summary line over a lazy list of the outstanding ones, then the recent completed ones. Pull down to sync. */
@Composable
fun ContractsScreen(pilot: Pilot?, ui: ContractsUi, modifier: Modifier = Modifier, refresh: PilotRefresh? = null) {
    val any = ui.outstanding.isNotEmpty() || ui.completed.isNotEmpty()
    val status = when {
        pilot == null -> CollectionStatus.Empty("No pilot", "Choose who is flying at the top of the screen.", EchelonIcons.Pilot)
        ui.loading -> CollectionStatus.Loading("Loading ${pilot.displayName}'s contracts…", rows = 5)
        ui.note != null && !any -> CollectionStatus.Failed("Contracts unavailable", ui.note, onRetry = refresh?.refresh)
        !any -> CollectionStatus.Empty("No contracts", "No contracts found.", EchelonIcons.Logbook)
        else -> CollectionStatus.Ready
    }
    val groups = remember(ui.outstanding, ui.completed) {
        listOf(CollectionGroup("outstanding", "Outstanding", ui.outstanding), CollectionGroup("completed", "Completed", ui.completed))
    }
    val summary: (@Composable () -> Unit)? = if (status == CollectionStatus.Ready) { { SummaryLine("${ui.outstanding.size} active · ${ui.completed.size} completed") } } else null
    CollectionScreen(
        status = status,
        groups = groups,
        modifier = modifier,
        summary = summary,
        refreshing = refresh?.refreshing == true,
        onRefresh = refresh?.refresh,
    ) { contract -> ContractRow(contract) }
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