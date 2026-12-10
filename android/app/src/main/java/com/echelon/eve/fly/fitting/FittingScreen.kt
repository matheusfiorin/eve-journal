package com.echelon.eve.fly.fitting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.FlyPage
import com.echelon.eve.fly.PilotPicker
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.PrimaryPanel
import com.echelon.eve.ui.components.ProgressBar
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.components.TypeIcon
import com.echelon.eve.ui.components.color
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Spacing

/** Where the fit on screen came from: the pilot's ship as last synced, or an EFT text pasted in. */
enum class FitSource { Current, Pasted }

/**
 * The fitting screen's state. [title] is the fit's name (EFT's "[Ship, title]"), [shipName] the hull's type name,
 * [stats] the engine's numbers (null while loading or when there are none, [note] then says why), [leftOut] the names
 * and lines of the EFT text that are not in the numbers.
 */
data class FittingUi(
    val title: String? = null,
    val shipName: String? = null,
    val stats: FitStats? = null,
    val loading: Boolean = false,
    val note: String? = null,
    val source: FitSource = FitSource.Current,
    val leftOut: List<String> = emptyList(),
)

/**
 * The fitting simulator's first screen: one fit's numbers as EVE's fitting window gives them, in dense rows grouped like
 * its panels (offense, defense, capacitor, navigation, targeting, fitting, then the modules by rack). [pilot] null hides
 * the pilot chips and "Use current fit"; a pasted fit needs no pilot.
 */
@Composable
fun FittingScreen(
    ui: FittingUi,
    pilot: Pilot?,
    onPick: (Pilot) -> Unit,
    onUseCurrent: () -> Unit,
    onPaste: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: Boolean = true,
) = FlyPage(modifier, scroll) {
    if (pilot != null) PilotPicker(pilot, onPick)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        PrimaryButton("Use current fit", onUseCurrent, Modifier.weight(1f), enabled = pilot != null && !ui.loading)
        SecondaryButton("Paste EFT", onPaste, Modifier.weight(1f), enabled = !ui.loading)
    }
    val stats = ui.stats
    when {
        ui.loading -> SkeletonRows(rows = 6, label = "Working out the fit…")
        stats != null -> FitBlocks(ui, stats)
        else -> EmptyState(ui.note ?: "Use the current fit, or paste one copied from EVE or pyfa.", title = "No fit", icon = EchelonIcons.Fly)
    }
}

@Composable
private fun FitBlocks(ui: FittingUi, s: FitStats) {
    val c = Echelon.colors
    PrimaryPanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            s.ship?.let { TypeIcon(it.type, size = 56.dp, contentDescription = it.name) }
            Column(Modifier.weight(1f)) {
                Text(ui.shipName ?: s.ship?.name ?: "Unknown ship", style = Echelon.type.screenTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ui.title?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(SKILLS_NOTE, style = Echelon.type.label, color = c.textFaint)
            }
            Tag(if (ui.source == FitSource.Pasted) "Pasted" else "Current fit")
        }
        listOfNotNull(leftOutText(ui.leftOut), missingText(s.missing.size)).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
    }
    if (s.problems.isNotEmpty()) {
        SectionHeader("Problems", count = s.problems.size)
        EchelonCard(tone = Tone.Warn, padding = false) {
            s.problems.forEachIndexed { i, p ->
                if (i > 0) Hairline()
                ListRow(p, leading = { Icon(EchelonIcons.Alert, null, Modifier.size(Dimens.iconSmall), tint = Tone.Warn.color()) }, supportingLines = 2)
            }
        }
    }
    Figures("Offense", offense(s.damage))
    SectionHeader("Defense", trailing = ehpText(s.tank.ehp))
    EchelonCard(padding = false) {
        layers(s.tank).forEachIndexed { i, l -> if (i > 0) Hairline(); LayerRow(l) }
        repairs(s.tank).forEach { Hairline(); FigureRow(it) }
    }
    Figures("Capacitor", capacitor(s.capacitor))
    Figures("Navigation", navigation(s.navigation))
    Figures("Targeting", targeting(s.targeting))
    SectionHeader("Fitting")
    EchelonCard(padding = false) {
        meters(s.resources).forEachIndexed { i, m -> if (i > 0) Hairline(); MeterRow(m) }
        slotFigures(s.slots).forEach { Hairline(); FigureRow(it) }
    }
    racks(s.modules).forEach { (title, list) ->
        SectionHeader(title, count = list.size)
        EchelonCard(padding = false) { list.forEachIndexed { i, m -> if (i > 0) Hairline(); ModuleRow(m) } }
    }
    if (s.drones.isNotEmpty()) {
        SectionHeader("Drones", count = s.drones.sumOf { it.qty })
        EchelonCard(padding = false) {
            s.drones.forEachIndexed { i, d ->
                if (i > 0) Hairline()
                ListRow(d.name, supporting = if (d.flying > 0) "${d.flying} in space" else "In the bay", leading = { TypeIcon(d.type, size = 32.dp) },
                    trailing = { Text("×${d.qty}", style = Echelon.type.num, color = c.textMuted) })
            }
        }
    }
}

@Composable
private fun Figures(title: String, figures: List<Figure>) {
    SectionHeader(title)
    EchelonCard(padding = false) { figures.forEachIndexed { i, f -> if (i > 0) Hairline(); FigureRow(f) } }
}

/** A label with its figure right-aligned, like a line of EVE's fitting window. */
@Composable
private fun FigureRow(f: Figure) {
    val c = Echelon.colors
    ListRow(f.label, supporting = f.supporting, trailing = { Text(f.value, style = Echelon.type.num, color = if (f.over) c.warn else c.text, maxLines = 1) })
}

/** CPU, powergrid and the like: used of total on the right and a thin bar, in the danger colour once the fit asks too much. */
@Composable
private fun MeterRow(m: Meter) {
    val c = Echelon.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1)
            Text(m.value, style = Echelon.type.num, color = if (m.over) c.danger else c.text, maxLines = 1)
        }
        ProgressBar(m.fraction, color = if (m.over) c.danger else c.accent, height = 4.dp)
    }
}

/** A tank layer: HP and EHP, then its four resists as small figures over thin bars. */
@Composable
private fun LayerRow(l: LayerLine) {
    val c = Echelon.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(l.name, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1)
                Text(l.ehp, style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1)
            }
            Text(l.hp, style = Echelon.type.num, color = c.text, maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            l.resists.forEach { (label, r) ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f), style = Echelon.type.label, color = c.textFaint, maxLines = 1)
                        Text(percent(r), style = Echelon.type.numSmall, color = c.textMuted, maxLines = 1)
                    }
                    ProgressBar(r.toFloat(), color = c.textMuted, height = 3.dp)
                }
            }
        }
    }
}

@Composable
private fun ModuleRow(m: ModuleStats) {
    val tone = when (stateLabel(m.state)) { "Active" -> Tone.Ok; "Overheated" -> Tone.Warn; else -> Tone.Neutral }
    ListRow(m.name, supporting = m.charge?.let { "Loaded: ${it.name}" }, leading = { TypeIcon(m.type, size = 32.dp) }, trailing = { Tag(stateLabel(m.state), tone = tone) })
}

/** A box to paste an EFT fit into (EVE's and pyfa's "copy to clipboard"); [text] may come filled from the clipboard. */
@Composable
fun PasteEftDialog(text: String, onText: (String) -> Unit, onRead: () -> Unit, onDismiss: () -> Unit) {
    val c = Echelon.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Paste a fit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("Copy the fit in EVE’s fitting window or in pyfa, then paste it here.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                OutlinedTextField(text, onText, Modifier.fillMaxWidth().heightIn(max = 280.dp), minLines = 6, placeholder = { Text("[Rifter, My Rifter]") },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text))
            }
        },
        confirmButton = { TextButton(onRead, enabled = text.isNotBlank()) { Text("Read fit") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
        containerColor = c.surface2, titleContentColor = c.text, textContentColor = c.textMuted,
    )
}
