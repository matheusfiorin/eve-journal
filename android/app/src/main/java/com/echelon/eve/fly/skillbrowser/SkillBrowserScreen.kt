package com.echelon.eve.fly.skillbrowser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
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
import com.echelon.eve.ui.format.compactNumber
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing

@Composable
fun SkillBrowserScreen(
    pilot: Pilot?,
    ui: SkillBrowserUi,
    onExpandGroup: (SkillGroupSummary) -> Unit,
    modifier: Modifier = Modifier,
) = FlyPage(modifier) {
    if (pilot == null) {
        EmptyState("Choose who is flying at the top of the screen.", title = "No pilot", icon = EchelonIcons.Pilot)
        return@FlyPage
    }
    when {
        ui.loading -> SkeletonRows(rows = 6, label = "Loading skill groups…")
        ui.note != null && ui.groups.isEmpty() -> ErrorState("Skills unavailable", ui.note)
        ui.groups.isEmpty() -> EmptyState("No skill groups found.", title = "No skills", icon = EchelonIcons.Pilot)
        else -> {
            StatRow(Modifier.fillMaxWidth()) {
                StatTile("Trained", null, Modifier.weight(1f), display = "${ui.trainedSkills} / ${ui.totalSkills}")
                StatTile("Groups", ui.groups.size.toDouble(), Modifier.weight(1f))
            }
            ui.groups.forEach { group ->
                SkillGroupCard(group, ui.expandedSkills[group.groupId], ui.loadingGroup == group.groupId, onExpandGroup)
            }
        }
    }
}

@Composable
private fun SkillGroupCard(
    group: SkillGroupSummary,
    skills: List<SkillUi>?,
    loading: Boolean,
    onExpand: (SkillGroupSummary) -> Unit,
) {
    val c = Echelon.colors
    var expanded by remember(group.groupId) { mutableStateOf(skills != null) }

    EchelonCard(onClick = {
        expanded = !expanded
        if (!expanded) return@EchelonCard
        if (skills == null) onExpand(group)
    }) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(group.name, style = MaterialTheme.typography.titleSmall, color = c.text)
                Text(
                    "${group.trainedCount} / ${group.totalCount} trained",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (group.trainedCount == group.totalCount) c.accent else c.textMuted,
                )
            }
        }
    }
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(),
        exit = shrinkVertically(),
    ) {
        Column {
            if (loading) {
                SkeletonRows(rows = 3, label = "Loading skills…")
            } else if (skills != null) {
                skills.forEach { skill ->
                    SkillRow(skill)
                }
            }
        }
    }
}

@Composable
private fun SkillRow(skill: SkillUi) {
    val c = Echelon.colors
    var showDetail by remember { mutableStateOf(false) }

    EchelonCard(onClick = { showDetail = !showDetail }) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(skill.name, style = MaterialTheme.typography.bodyMedium, color = c.text)
                Text("Rank ${skill.rank}", style = MaterialTheme.typography.bodySmall, color = c.textFaint)
            }
            LevelDots(skill.activeLevel)
        }

        AnimatedVisibility(
            visible = showDetail,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Column(Modifier.padding(top = Spacing.sm)) {
                if (skill.description.isNotBlank()) {
                    Text(
                        skill.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                        modifier = Modifier.padding(bottom = Spacing.sm),
                    )
                }
                KeyValueRow("Primary", skill.primaryAttribute)
                KeyValueRow("Secondary", skill.secondaryAttribute)
                if (skill.skillpoints > 0) {
                    KeyValueRow("Skill points", compactNumber(skill.skillpoints.toDouble()))
                }
                KeyValueRow("Trained level", romanLevel(skill.trainedLevel))
                if (skill.prerequisites.isNotEmpty()) {
                    Text("Prerequisites", style = MaterialTheme.typography.labelSmall, color = c.textMuted, modifier = Modifier.padding(top = Spacing.sm))
                    skill.prerequisites.forEach { prereq ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(6.dp).clip(CircleShape).background(if (prereq.met) c.accent else c.danger)
                            )
                            Text(
                                "${prereq.name} ${romanLevel(prereq.requiredLevel)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (prereq.met) c.text else c.danger,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelDots(level: Int) {
    val c = Echelon.colors
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(5) { i ->
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (i < level) c.accent else c.surface2)
            )
        }
    }
}
