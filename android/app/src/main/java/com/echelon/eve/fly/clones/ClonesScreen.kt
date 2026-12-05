package com.echelon.eve.fly.clones

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.format.ago
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ClonesScreen(pilot: Pilot?, ui: ClonesUi, now: Long, names: Map<Long, String>, modifier: Modifier = Modifier) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    when {
        ui.loading -> SkeletonRows(rows = 4, label = "Loading ${pilot.displayName}'s clones…")
        ui.note != null && ui.jumpClones.isEmpty() && ui.homeLocationName == null -> ErrorState("Clones unavailable", ui.note)
        else -> {
            JumpTimerSection(ui, now)
            if (ui.homeLocationName != null) HomeStationSection(ui.homeLocationName)
            if (ui.activeImplants.isNotEmpty()) ActiveImplantsSection(ui.activeImplants)
            if (ui.jumpClones.isNotEmpty()) JumpClonesSection(ui.jumpClones, names)
            if (ui.jumpClones.isEmpty() && ui.activeImplants.isEmpty()) {
                EmptyState("No jump clones found.", title = "No clones", icon = EchelonIcons.Pilot)
            }
        }
    }
}

@Composable
private fun JumpTimerSection(ui: ClonesUi, now: Long) {
    val c = Echelon.colors
    SectionHeader("Clone jump")
    EchelonCard {
        if (ui.lastCloneJumpDate != null) {
            val jumpMillis = runCatching { Instant.parse(ui.lastCloneJumpDate).toEpochMilli() }.getOrNull()
            if (jumpMillis != null) {
                val formatted = runCatching {
                    Instant.ofEpochMilli(jumpMillis).atZone(ZoneId.of("UTC")).toLocalDate()
                        .format(DateTimeFormatter.ofPattern("d MMM yyyy"))
                }.getOrNull() ?: ui.lastCloneJumpDate
                KeyValueRow("Last jump", "$formatted (${ago(jumpMillis, now)})")
            }
            if (ui.jumpCooldownReady) {
                KeyValueRow("Cooldown", "Ready")
            } else if (jumpMillis != null) {
                val readyAt = jumpMillis + 24 * 60 * 60 * 1000L
                val remaining = readyAt - now
                if (remaining > 0) {
                    val hours = remaining / (60 * 60 * 1000)
                    val minutes = (remaining % (60 * 60 * 1000)) / (60 * 1000)
                    KeyValueRow("Cooldown", "${hours}h ${minutes}m remaining")
                }
            }
        } else {
            KeyValueRow("Last jump", "Unknown")
            KeyValueRow("Cooldown", "Ready")
        }
    }
}

@Composable
private fun HomeStationSection(name: String) {
    SectionHeader("Home station")
    EchelonCard {
        KeyValueRow("Station", name)
    }
}

@Composable
private fun ActiveImplantsSection(implants: List<ImplantUi>) {
    SectionHeader("Active implants", subtitle = "${implants.size} plugged in")
    EchelonCard {
        implants.forEach { implant ->
            ListRow(
                title = implant.name,
                leading = {
                    AsyncImage(
                        EveImages.typeIcon(implant.typeId.toLong(), 32.dp),
                        contentDescription = null,
                        modifier = Modifier.size(32.dp).clip(RoundedCornerShape(Radii.control)),
                        contentScale = ContentScale.Fit,
                    )
                },
            )
        }
    }
}

@Composable
private fun JumpClonesSection(clones: List<JumpCloneUi>, names: Map<Long, String>) {
    SectionHeader("Jump clones", subtitle = "${clones.size} available")
    clones.forEach { clone ->
        JumpCloneCard(clone, names)
    }
}

@Composable
private fun JumpCloneCard(clone: JumpCloneUi, names: Map<Long, String>) {
    var expanded by remember { mutableStateOf(false) }
    EchelonCard(onClick = { expanded = !expanded }) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(clone.name, style = MaterialTheme.typography.titleSmall, color = Echelon.colors.text)
                Text(clone.locationName, style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted)
                Text(
                    "${clone.implants.size} implant${if (clone.implants.size != 1) "s" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Echelon.colors.textFaint,
                )
            }
        }
        AnimatedVisibility(
            visible = expanded && clone.implants.isNotEmpty(),
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Column(Modifier.padding(top = Spacing.sm)) {
                clone.implants.forEach { typeId ->
                    val implantName = names[typeId.toLong()] ?: "Implant #$typeId"
                    ListRow(
                        title = implantName,
                        leading = {
                            AsyncImage(
                                EveImages.typeIcon(typeId.toLong(), 24.dp),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp).clip(RoundedCornerShape(Radii.control)),
                                contentScale = ContentScale.Fit,
                            )
                        },
                    )
                }
            }
        }
    }
}
