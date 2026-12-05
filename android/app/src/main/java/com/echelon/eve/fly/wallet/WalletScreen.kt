package com.echelon.eve.fly.wallet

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
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.format.Kind
import com.echelon.eve.ui.format.isk
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun WalletScreen(pilot: Pilot?, ui: WalletUi, modifier: Modifier = Modifier) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    when {
        ui.loading -> SkeletonRows(rows = 5, label = "Loading ${pilot.displayName}'s wallet…")
        ui.note != null && ui.balance == null -> ErrorState("Wallet unavailable", ui.note)
        else -> {
            if (ui.balance != null) BalanceSection(ui.balance)
            if (ui.journal.isNotEmpty()) JournalSection(ui.journal)
            if (ui.transactions.isNotEmpty()) TransactionsSection(ui.transactions)
            if (ui.journal.isEmpty() && ui.transactions.isEmpty() && ui.balance != null) {
                EmptyState("No recent activity.", title = "Quiet wallet", icon = EchelonIcons.Logbook)
            }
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
private fun JournalSection(entries: List<JournalUi>) {
    SectionHeader("Journal", subtitle = "${entries.size} entries")
    EchelonCard(padding = false) {
        entries.forEachIndexed { i, entry ->
            if (i > 0) Hairline()
            JournalRow(entry)
        }
    }
}

@Composable
private fun JournalRow(entry: JournalUi) {
    val c = Echelon.colors
    val dateFormatted = formatDate(entry.date)
    val amountStr = entry.amount?.let {
        (if (it >= 0) "+" else "") + isk(it)
    }
    ListRow(
        title = entry.refType,
        supporting = entry.description.takeIf { it.isNotBlank() } ?: dateFormatted,
        meta = amountStr,
        trailing = if (amountStr != null) {
            {
                Text(
                    amountStr,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (entry.positive) c.accent else c.danger,
                )
            }
        } else null,
    )
}

@Composable
private fun TransactionsSection(entries: List<TransactionUi>) {
    SectionHeader("Transactions", subtitle = "${entries.size} trades")
    EchelonCard(padding = false) {
        entries.forEachIndexed { i, tx ->
            if (i > 0) Hairline()
            TransactionRow(tx)
        }
    }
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

private fun formatDate(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.of("UTC")).toLocalDate()
        .format(DateTimeFormatter.ofPattern("d MMM yyyy"))
}.getOrDefault(iso)
