package com.echelon.eve.fly.status

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.echelon.eve.fly.FlyPage
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.format.compactNumber
import com.echelon.eve.ui.theme.Echelon
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ServerStatusScreen(ui: ServerStatusUi, modifier: Modifier = Modifier) = FlyPage(modifier) {
    when {
        ui.loading -> SkeletonRows(rows = 3, label = "Checking server status…")
        ui.note != null && ui.online == null -> ErrorState("Server status unavailable", ui.note)
        else -> {
            PrimaryPanel {
                val statusText = when (ui.online) {
                    true -> "Tranquility Online"
                    false -> "Tranquility Offline"
                    null -> "Unknown"
                }
                val statusColor = when (ui.online) {
                    true -> Echelon.colors.accent
                    false -> Echelon.colors.danger
                    null -> Echelon.colors.textMuted
                }
                Text(statusText, style = Echelon.type.screenTitle, color = statusColor)
                if (ui.playerCount != null) {
                    Text(
                        "${compactNumber(ui.playerCount.toDouble())} pilots online",
                        style = Echelon.type.label,
                        color = Echelon.colors.textMuted,
                    )
                }
            }

            SectionHeader("Details")
            EchelonCard {
                if (ui.playerCount != null) {
                    KeyValueRow("Players", compactNumber(ui.playerCount.toDouble()))
                }
                if (ui.serverVersion.isNotBlank()) {
                    KeyValueRow("Version", ui.serverVersion)
                }
                if (ui.startTime.isNotBlank()) {
                    KeyValueRow("Started", formatDateTime(ui.startTime))
                }
            }
        }
    }
}

private fun formatDateTime(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.of("UTC"))
        .format(DateTimeFormatter.ofPattern("d MMM yyyy HH:mm 'UTC'"))
}.getOrDefault(iso)
