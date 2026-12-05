package com.echelon.eve.fly.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.echelon.eve.ui.format.isk
import com.echelon.eve.ui.format.left
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun OrdersScreen(pilot: Pilot?, ui: OrdersUi, now: Long, modifier: Modifier = Modifier) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    when {
        ui.loading -> SkeletonRows(rows = 5, label = "Loading ${pilot.displayName}'s orders…")
        ui.note != null && ui.buyOrders.isEmpty() && ui.sellOrders.isEmpty() -> ErrorState("Market orders unavailable", ui.note)
        else -> {
            if (ui.sellOrders.isNotEmpty() || ui.buyOrders.isNotEmpty()) {
                SummarySection(ui)
            }
            if (ui.sellOrders.isNotEmpty()) {
                SectionHeader("Sell Orders", subtitle = "${ui.sellOrders.size} open")
                EchelonCard(padding = false) {
                    ui.sellOrders.forEachIndexed { i, order ->
                        if (i > 0) Hairline()
                        OrderRow(order, now)
                    }
                }
            }
            if (ui.buyOrders.isNotEmpty()) {
                SectionHeader("Buy Orders", subtitle = "${ui.buyOrders.size} open")
                EchelonCard(padding = false) {
                    ui.buyOrders.forEachIndexed { i, order ->
                        if (i > 0) Hairline()
                        OrderRow(order, now)
                    }
                }
            }
            if (ui.history.isNotEmpty()) {
                SectionHeader("Order History", subtitle = "${ui.history.size} recent")
                EchelonCard(padding = false) {
                    ui.history.forEachIndexed { i, entry ->
                        if (i > 0) Hairline()
                        HistoryRow(entry)
                    }
                }
            }
            if (ui.sellOrders.isEmpty() && ui.buyOrders.isEmpty() && ui.history.isEmpty()) {
                EmptyState("No market orders found.", title = "No orders", icon = EchelonIcons.Logbook)
            }
        }
    }
}

@Composable
private fun SummarySection(ui: OrdersUi) {
    PrimaryPanel {
        StatRow(Modifier.fillMaxWidth()) {
            StatTile("Sell Orders", ui.sellOrders.size.toDouble(), Modifier.weight(1f))
            StatTile("Buy Orders", ui.buyOrders.size.toDouble(), Modifier.weight(1f))
        }
        if (ui.totalSellValue > 0 || ui.totalEscrow > 0) {
            StatRow(Modifier.fillMaxWidth()) {
                if (ui.totalSellValue > 0) StatTile("Sell Value", null, Modifier.weight(1f), display = isk(ui.totalSellValue))
                if (ui.totalEscrow > 0) StatTile("In Escrow", null, Modifier.weight(1f), display = isk(ui.totalEscrow))
            }
        }
    }
}

@Composable
private fun OrderRow(order: OrderUi, now: Long) {
    val c = Echelon.colors
    val action = if (order.isBuy) "Buy" else "Sell"
    val remaining = "${order.volumeRemain} / ${order.volumeTotal}"
    val expiry = left(order.expiresMillis, now)

    ListRow(
        title = "$action: ${order.typeName}",
        supporting = "$remaining · ${order.locationName}",
        leading = {
            AsyncImage(
                EveImages.typeIcon(order.typeId, 32.dp),
                contentDescription = null,
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(Radii.control)),
                contentScale = ContentScale.Fit,
            )
        },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    isk(order.price),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (order.isBuy) c.accent else c.text,
                )
                Text(expiry, style = MaterialTheme.typography.labelSmall, color = c.textFaint)
            }
        },
    )
}

@Composable
private fun HistoryRow(entry: OrderHistoryUi) {
    val c = Echelon.colors
    val action = if (entry.isBuy) "Buy" else "Sell"
    val filled = entry.volumeTotal - entry.volumeRemain
    val status = entry.state

    ListRow(
        title = "$action: ${entry.typeName}",
        supporting = "$filled / ${entry.volumeTotal} filled · $status",
        leading = {
            AsyncImage(
                EveImages.typeIcon(entry.typeId, 32.dp),
                contentDescription = null,
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(Radii.control)),
                contentScale = ContentScale.Fit,
            )
        },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    isk(entry.price),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                )
                Text(
                    formatDate(entry.issued),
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
