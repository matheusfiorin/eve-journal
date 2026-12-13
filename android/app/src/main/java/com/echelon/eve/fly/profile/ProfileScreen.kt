package com.echelon.eve.fly.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echelon.eve.core.data.PilotTitle
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.FlyPage
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.EveImages
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.Portrait
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.components.ProgressBar
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.format.Kind
import com.echelon.eve.ui.format.compactNumber
import com.echelon.eve.ui.format.format
import com.echelon.eve.ui.format.formatDate
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import com.echelon.eve.ui.theme.Radii

@Composable
fun ProfileScreen(pilot: Pilot?, ui: ProfileUi, names: Map<Long, String>, modifier: Modifier = Modifier, scroll: Boolean = true) = FlyPage(modifier, scroll) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    when {
        ui.loading -> SkeletonRows(rows = 5, label = "Loading ${pilot.displayName}'s profile…")
        ui.info != null -> {
            HeroCard(pilot, ui)
            if (ui.attributes != null) AttributeSection(ui.attributes)
            SkillPointSection(ui.totalSp, ui.unallocatedSp)
            if (ui.info.corporationId > 0 || ui.info.allianceId != null) AffiliationSection(ui.info, names)
            if (ui.corpHistory.isNotEmpty()) HistorySection(ui.corpHistory, names)
        }
        ui.note != null -> ErrorState("Profile unavailable", ui.note)
    }
}

@Composable
private fun HeroCard(pilot: Pilot, ui: ProfileUi) {
    val c = Echelon.colors
    val info = ui.info ?: return
    PrimaryPanel {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
            verticalAlignment = Alignment.Top,
        ) {
            AsyncImage(
                EveImages.portrait(pilot.id, 80.dp),
                contentDescription = pilot.displayName,
                modifier = Modifier.size(80.dp).clip(RoundedCornerShape(Radii.panel)),
                contentScale = ContentScale.Crop,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    info.name.ifEmpty { pilot.displayName },
                    style = Echelon.type.screenTitle.copy(fontSize = 22.sp, lineHeight = 28.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // The same title the website shows on the Bridge; nothing while the skill groups are still unknown.
                (ui.pilotTitle as? PilotTitle.Known)?.let { Tag(it.title, tone = Tone.Accent) }
                val race = RACES[info.raceId] ?: "Unknown"
                val bloodline = BLOODLINES[info.bloodlineId] ?: ""
                val gender = info.gender?.replaceFirstChar { it.uppercase() } ?: ""
                val origin = listOfNotNull(gender.takeIf { it.isNotEmpty() }, race, bloodline.takeIf { it.isNotEmpty() }).joinToString(" · ")
                Text(origin, style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
                if (info.title?.isNotEmpty() == true) {
                    Text(info.title, style = MaterialTheme.typography.bodySmall, color = c.accent)
                }
                info.securityStatus?.let { sec ->
                    Text(
                        "Security Status: ${"%.2f".format(sec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            sec < -2.0 -> c.danger
                            sec < 0.0 -> c.warn
                            else -> c.textMuted
                        },
                    )
                }
                info.birthday?.let { bday ->
                    val born = runCatching { Instant.parse(bday).atZone(ZoneId.of("UTC")).toLocalDate() }.getOrNull()
                    if (born != null) {
                        val age = ChronoUnit.DAYS.between(born, LocalDate.now())
                        val years = age / 365
                        val label = born.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
                        Text("Born $label ($years yr)", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
                    }
                }
            }
        }
    }
}

@Composable
private fun AttributeSection(attrs: CharacterAttributes) {
    SectionHeader("Attributes")
    EchelonCard {
        AttributeBar("Intelligence", attrs.intelligence, EchelonIcons.Sparkle)
        AttributeBar("Perception", attrs.perception, EchelonIcons.Target)
        AttributeBar("Charisma", attrs.charisma, EchelonIcons.Wing)
        AttributeBar("Willpower", attrs.willpower, EchelonIcons.Gauge)
        AttributeBar("Memory", attrs.memory, EchelonIcons.Logbook)
        if (attrs.bonusRemaps > 0) {
            Spacer(Modifier.height(Spacing.sm))
            KeyValueRow("Bonus remaps", "${attrs.bonusRemaps}")
        }
        attrs.lastRemapDate?.let { KeyValueRow("Last remap", formatDate(it)) }
    }
}

@Composable
private fun AttributeBar(name: String, value: Int, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val c = Echelon.colors
    val max = 37
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(icon, contentDescription = null, Modifier.size(16.dp), tint = c.accent)
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.text)
        Text("$value", style = Echelon.type.num, color = c.text)
    }
    ProgressBar(value.toFloat() / max, Modifier.fillMaxWidth(), height = 4.dp)
}

@Composable
private fun SkillPointSection(totalSp: Long?, unallocatedSp: Long?) {
    if (totalSp == null) return
    SectionHeader("Skill points")
    StatRow(Modifier.fillMaxWidth()) {
        StatTile("Total SP", totalSp.toDouble(), Modifier.weight(1f), kind = Kind.Count)
        if (unallocatedSp != null && unallocatedSp > 0) {
            StatTile("Unallocated", unallocatedSp.toDouble(), Modifier.weight(1f), kind = Kind.Count)
        }
    }
}

@Composable
private fun AffiliationSection(info: CharacterPublicInfo, names: Map<Long, String>) {
    SectionHeader("Affiliation")
    EchelonCard {
        val corpName = names[info.corporationId] ?: "Corporation ${info.corporationId}"
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                EveImages.corpLogo(info.corporationId, 32.dp),
                contentDescription = corpName,
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(Radii.control)),
                contentScale = ContentScale.Fit,
            )
            Column {
                Text(corpName, style = MaterialTheme.typography.titleSmall, color = Echelon.colors.text)
                Text("Corporation", style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted)
            }
        }
        info.allianceId?.let { allianceId ->
            val allianceName = names[allianceId] ?: "Alliance $allianceId"
            KeyValueRow("Alliance", allianceName)
        }
    }
}

@Composable
private fun HistorySection(history: List<CorpHistoryEntry>, names: Map<Long, String>) {
    SectionHeader("Employment history", subtitle = "${history.size} corporations")
    history.forEach { entry ->
        val corpName = names[entry.corporationId] ?: "Corporation ${entry.corporationId}"
        val date = formatDate(entry.startDate)
        ListRow(
            title = corpName,
            supporting = "Joined $date",
            leading = {
                AsyncImage(
                    EveImages.corpLogo(entry.corporationId, 32.dp),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp).clip(RoundedCornerShape(Radii.control)),
                    contentScale = ContentScale.Fit,
                )
            },
        )
    }
}
