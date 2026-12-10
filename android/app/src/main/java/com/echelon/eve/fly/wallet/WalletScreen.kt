package com.echelon.eve.fly.wallet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.PilotRefresh
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.CollectionGroup
import com.echelon.eve.ui.components.CollectionScreen
import com.echelon.eve.ui.components.CollectionStatus
import com.echelon.eve.ui.components.EveImages
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.format.formatDate
import com.echelon.eve.ui.format.isk
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii

/** One row of the wallet's list: a journal entry or a market transaction. */
private sealed interface WalletLine {
    data class Journal(val entry: JournalUi) : WalletLine
    data class Trade(val tx: TransactionUi) : WalletLine
}

/** The pilot's wallet: the balance over a lazy list of the journal and the transactions. Pull down to sync. */
@Composable
fun WalletScreen(pilot: Pilot?, ui: WalletUi, modifier: Modifier = Modifier, refresh: PilotRefresh? = null) {
    val status = when {
        pilot == null -> CollectionStatus.Empty("No pilot", "Choose who is flying at the top of the screen.", EchelonIcons.Pilot)
        ui.loading -> CollectionStatus.Loading("Loading ${pilot.displayName}'s wallet…", rows = 5)
        ui.note != null && ui.balance == null -> CollectionStatus.Failed("Wallet unavailable", ui.note, onRetry = refresh?.refresh)
        ui.journal.isEmpty() && ui.transactions.isEmpty() -> CollectionStatus.Empty("Quiet wallet", "No recent activity.", EchelonIcons.Logbook)
        else -> CollectionStatus.Ready
    }
    val groups = remember(ui.journal, ui.transactions) {
        listOf(
            CollectionGroup("journal", "Journal", ui.journal.map<JournalUi, WalletLine> { WalletLine.Journal(it) }),
            CollectionGroup("transactions", "Transactions", ui.transactions.map<TransactionUi, WalletLine> { WalletLine.Trade(it) }),
        )
    }
    val balance = ui.balance
    val summary: (@Composable () -> Unit)? = if (pilot != null && !ui.loading && balance != null) { { BalanceSection(balance) } } else null
    CollectionScreen(
        status = status,
        groups = groups,
        modifier = modifier,
        summary = summary,
        refreshing = refresh?.refreshing == true,
        onRefresh = refresh?.refresh,
    ) { line ->
        when (line) {
            is WalletLine.Journal -> JournalRow(line.entry)
            is WalletLine.Trade -> TransactionRow(line.tx)
        }
    }
}

@Composable
private fun BalanceSection(balance: Double) {
    PrimaryPanel {
        Text("Balance", style = Echelon.type.label, color = Echelon.colors.textMuted)
        Text(isk(balance), style = Echelon.type.screenTitle, color = Echelon.colors.text)
    }
}

@Composable
private fun JournalRow(entry: JournalUi) {
    val c = Echelon.colors
    val description = entry.description.takeIf { it.isNotBlank() }
    val date = formatDate(entry.date)
    val amount = entry.amount
    ListRow(
        title = description ?: entry.refType,
        supporting = if (description != null) "${entry.refType} · $date" else date,
        trailing = if (amount != null) {
            {
                Text(
                    (if (amount >= 0) "+" else "") + isk(amount),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (amount >= 0) c.ok else c.danger,
                )
            }
        } else null,
    )
}

@Composable
private fun TransactionRow(tx: TransactionUi) {
    val c = Echelon.colors
    val action = if (tx.isBuy) "Bought" else "Sold"
    ListRow(
        title = "$action ${tx.quantity}× ${tx.typeName}",
        supporting = "${isk(tx.unitPrice)} each · ${tx.clientName}",
        leading = {
            AsyncImage(
                EveImages.typeIcon(tx.typeId, 32.dp),
                contentDescription = null,
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(Radii.control)),
                contentScale = ContentScale.Fit,
            )
        },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    (if (tx.isBuy) "-" else "+") + isk(tx.total),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (tx.isBuy) c.danger else c.accent,
                )
                Text(formatDate(tx.date), style = MaterialTheme.typography.labelSmall, color = c.textFaint)
            }
        },
    )
}

