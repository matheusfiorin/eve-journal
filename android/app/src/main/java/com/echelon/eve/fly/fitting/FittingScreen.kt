package com.echelon.eve.fly.fitting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.FlyPage
import com.echelon.eve.fly.PilotPicker
import com.echelon.eve.fly.itembrowser.Group
import com.echelon.eve.fly.itembrowser.HitKind
import com.echelon.eve.fly.itembrowser.ItemRow
import com.echelon.eve.fly.itembrowser.SearchHit
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.LinkButton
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

/** Where the fit on screen came from: the pilot's ship as last synced, an EFT text pasted in, or an empty hull to fit. */
enum class FitSource { Current, Pasted, New }

/**
 * The module sheet's state: the module at [index] of the fit, its [variants] (null while they load, empty when EVE's
 * data couldn't say), [busy] while a picked variant's data is read, [note] when that failed. [charges] are the ones it
 * can load (null while they load or when EVE's data couldn't say, empty when it loads none), listed when [showCharges].
 */
data class OpenModule(
    val index: Int, val variants: List<TypeRef>? = null, val busy: Boolean = false, val note: String? = null,
    val charges: List<TypeRef>? = null, val showCharges: Boolean = false,
)

/**
 * A picker over one EVE category ([pickCategory]): a hull for a new fit, a module for the empty [rack] slot, drones.
 * [groups] null while they load; with [groupId] open, its [items] (null while they load). A [query] of two letters or
 * more shows [hits] instead (null while searching). [busy] while a picked module's data is read, [note] when a pick
 * was turned down or a read failed. [ship] is the hull a module picker fits, so rig and subsystem slots list only
 * what goes on it.
 */
data class PickerUi(
    val kind: PickKind,
    val rack: String? = null,
    val groups: List<Group>? = null,
    val groupId: Int? = null,
    val groupName: String? = null,
    val items: List<ItemRow>? = null,
    val query: String = "",
    val hits: List<SearchHit>? = null,
    val busy: Boolean = false,
    val note: String? = null,
    val ship: Long? = null,
) {
    val searching: Boolean get() = query.trim().length >= 2
}

/**
 * What the fit editor does when tapped; every one does nothing by default, so a screen without an editor (a snapshot,
 * a test) passes none. Drones are named by type (FittingEdit.kt says why), modules by their index in the fit.
 */
data class FitEditActions(
    val onNewFit: () -> Unit = {},
    val onCopyEft: () -> Unit = {},
    val onEmptySlot: (String) -> Unit = {},
    val onAddDrones: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onGroup: (Int, String) -> Unit = { _, _ -> },
    val onAllGroups: () -> Unit = {},
    val onPick: (Long, String) -> Unit = { _, _ -> },
    val onClosePicker: () -> Unit = {},
    val onLoadCharge: () -> Unit = {},
    val onCharge: (Int, Long?) -> Unit = { _, _ -> },
    val onDrone: (Long) -> Unit = {},
    val onCloseDrone: () -> Unit = {},
    /** A drone type's count changed by this many (a step, not a count read off numbers that may lag the fit). */
    val onDroneQty: (Long, Int) -> Unit = { _, _ -> },
    val onDroneActive: (Long, Boolean) -> Unit = { _, _ -> },
    val onRemoveDrone: (Long) -> Unit = {},
)

/**
 * The fitting screen's state. [title] is the fit's name (EFT's "[Ship, title]"), [shipName] the hull's type name,
 * [stats] the engine's numbers (null while loading or when there are none, [note] then says why), [leftOut] the names
 * and lines of the EFT text that are not in the numbers. [edited]: the numbers are for the fit as changed here, not
 * as read; [module] is the module sheet, when open; [picker] a picker sheet.
 */
data class FittingUi(
    val title: String? = null,
    val shipName: String? = null,
    val stats: FitStats? = null,
    val loading: Boolean = false,
    val note: String? = null,
    val source: FitSource = FitSource.Current,
    val leftOut: List<String> = emptyList(),
    val edited: Boolean = false,
    val module: OpenModule? = null,
    val picker: PickerUi? = null,
    /** The drone sheet, open on this drone type. */
    val drone: Long? = null,
)

/**
 * The fitting simulator's first screen: one fit's numbers as EVE's fitting window gives them, in dense rows grouped like
 * its panels (offense, defense, capacitor, navigation, targeting, fitting, then the modules by rack). [pilot] null hides
 * the pilot chips and "Use current fit"; a pasted fit needs no pilot. A module row opens its sheet ([onModule], with
 * its index in the fit): its states, its charge, removing it, and swapping it for another of its kind. [edit] is the rest
 * of the editor: a new fit from a picked hull, an empty slot's module picker, drones, and copying the fit as EFT.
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
    onModule: (Int) -> Unit = {},
    onCloseModule: () -> Unit = {},
    onState: (Int, String) -> Unit = { _, _ -> },
    onRemove: (Int) -> Unit = {},
    onSwap: (Int, Long) -> Unit = { _, _ -> },
    onReset: () -> Unit = {},
    edit: FitEditActions = FitEditActions(),
) = FlyPage(modifier, scroll) {
    if (pilot != null) PilotPicker(pilot, onPick)
    val stats = ui.stats
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        PrimaryButton("Use current fit", onUseCurrent, Modifier.weight(1f), enabled = pilot != null && !ui.loading)
        SecondaryButton("Paste EFT", onPaste, Modifier.weight(1f), enabled = !ui.loading)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SecondaryButton("New fit", edit.onNewFit, Modifier.weight(1f), enabled = !ui.loading)
        SecondaryButton("Copy as EFT", edit.onCopyEft, Modifier.weight(1f), enabled = !ui.loading && stats?.ship != null)
    }
    when {
        ui.loading -> SkeletonRows(rows = 6, label = "Working out the fit…")
        stats != null -> FitBlocks(ui, stats, onModule, onReset, edit)
        else -> EmptyState(ui.note ?: "Use the current fit, paste one copied from EVE or pyfa, or start a new one.", title = "No fit", icon = EchelonIcons.Fly)
    }
    val open = ui.module
    val module = open?.let { o -> stats?.modules?.firstOrNull { it.index == o.index } }
    if (open != null && module != null) ModuleSheet(module, open, onCloseModule, { onState(module.index, it) }, { onRemove(module.index) }, { onSwap(module.index, it) },
        edit.onLoadCharge, { edit.onCharge(module.index, it) })
    val drone = ui.drone?.let { t -> stats?.drones?.byType()?.firstOrNull { it.type == t } }
    if (drone != null) Sheet(edit.onCloseDrone) { DroneOptions(drone, { edit.onDroneQty(drone.type, it) }, { edit.onDroneActive(drone.type, it) }, { edit.onRemoveDrone(drone.type) }, it) }
    ui.picker?.let { p -> Sheet(edit.onClosePicker) { PickerContent(p, edit, it) } }
}

@Composable
private fun FitBlocks(ui: FittingUi, s: FitStats, onModule: (Int) -> Unit, onReset: () -> Unit, edit: FitEditActions) {
    val c = Echelon.colors
    PrimaryPanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            s.ship?.let { TypeIcon(it.type, size = 56.dp, contentDescription = it.name) }
            Column(Modifier.weight(1f)) {
                Text(ui.shipName ?: s.ship?.name ?: "Unknown ship", style = Echelon.type.screenTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ui.title?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(SKILLS_NOTE, style = Echelon.type.label, color = c.textFaint)
            }
            Column(horizontalAlignment = Alignment.End) {
                Tag(if (ui.edited) "Edited" else when (ui.source) { FitSource.Pasted -> "Pasted"; FitSource.New -> "New fit"; FitSource.Current -> "Current fit" },
                    tone = if (ui.edited) Tone.Accent else Tone.Neutral)
                if (ui.edited) LinkButton("Reset", onReset)
            }
        }
        listOfNotNull(ui.note, leftOutText(ui.leftOut), missingText(s.missing.size)).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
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
    rackSections(s).forEach { r ->
        SectionHeader(r.title, trailing = if (r.slot == "other") null else slotText(r.use), count = if (r.slot == "other") r.modules.size else null)
        EchelonCard(padding = false) {
            r.modules.forEachIndexed { i, m -> if (i > 0) Hairline(); ModuleRow(m) { onModule(m.index) } }
            repeat(r.empty) { i -> if (r.modules.isNotEmpty() || i > 0) Hairline(); AddRow(emptySlotText(r.slot)) { edit.onEmptySlot(r.slot) } }
        }
    }
    // A hull without a drone bay gets no section, unless a pasted fit put drones in it anyway (the problems say so).
    if (s.drones.isNotEmpty() || s.resources.droneBay.total > 0) {
        val drones = s.drones.byType()
        SectionHeader("Drones", count = drones.sumOf { it.qty })
        EchelonCard(padding = false) {
            drones.forEachIndexed { i, d ->
                if (i > 0) Hairline()
                ListRow(d.name, supporting = droneText(d), leading = { TypeIcon(d.type, size = 32.dp, name = d.name) },
                    trailing = { Text("×${d.qty}", style = Echelon.type.num, color = c.textMuted) }, onClick = { edit.onDrone(d.type) })
            }
            if (drones.isNotEmpty()) Hairline()
            AddRow("Add drones", edit.onAddDrones)
        }
    }
}

/** A row that adds something (an empty slot, drones): a plus where a fitted item has its icon. */
@Composable
private fun AddRow(text: String, onClick: () -> Unit) {
    val c = Echelon.colors
    ListRow(text, leading = { Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { Icon(EchelonIcons.Plus, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint) } }, onClick = onClick)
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
private fun ModuleRow(m: ModuleStats, onClick: () -> Unit) {
    val tone = when (stateLabel(m.state)) { "Active" -> Tone.Ok; "Overheated" -> Tone.Warn; else -> Tone.Neutral }
    ListRow(m.name, supporting = m.charge?.let { "Loaded: ${it.name}" }, leading = { TypeIcon(m.type, size = 32.dp, name = m.name) }, trailing = { Tag(stateLabel(m.state), tone = tone) }, onClick = onClick)
}

/** A sheet over the fitting screen; [content] gets the modifier that scrolls it, since a list of variants, charges or a picker's groups outgrows a phone. */
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable (Modifier) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Echelon.colors.surface1) {
        content(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter).padding(bottom = Spacing.xxl))
    }
}

/** The module sheet over the fitting screen, holding [ModuleOptions]. */
@Composable
private fun ModuleSheet(m: ModuleStats, open: OpenModule, onDismiss: () -> Unit, onState: (String) -> Unit, onRemove: () -> Unit, onSwap: (Long) -> Unit,
    onLoadCharge: () -> Unit, onCharge: (Long?) -> Unit) = Sheet(onDismiss) { ModuleOptions(m, open, onState, onRemove, onSwap, it, onLoadCharge, onCharge) }

/**
 * One module's options: its states as segments (only those it can take), Remove, its charge (load one of those it takes,
 * or unload), and the variants of its group to swap it for, the fitted one marked. Kept apart from the sheet so a
 * snapshot can render it.
 */
@Composable
internal fun ModuleOptions(
    m: ModuleStats, open: OpenModule, onState: (String) -> Unit, onRemove: () -> Unit, onSwap: (Long) -> Unit, modifier: Modifier = Modifier,
    onLoadCharge: () -> Unit = {}, onCharge: (Long?) -> Unit = {},
) {
    val c = Echelon.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            TypeIcon(m.type, size = 40.dp, contentDescription = m.name)
            Column(Modifier.weight(1f)) {
                Text(m.name, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(rackTitle(m.slot), m.charge?.let { "Loaded: ${it.name}" }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // A rig or subsystem has one state, online: no choice to offer. The chips wait while a swap reads its new type,
        // and a tap on the state already shown changes nothing (it would only mark the fit as edited).
        val states = allowedStates(m.canActivate, m.canOverload, m.slot)
        if (states.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            states.forEach { st ->
                val shown = stateLabel(m.state) == stateLabel(st)
                ChoiceChip(stateChoice(st), selected = shown, onClick = { if (!shown && !open.busy) onState(st) }, modifier = Modifier.weight(1f))
            }
        }
        SecondaryButton("Remove from the fit", onRemove, Modifier.fillMaxWidth(), enabled = !open.busy)
        val charges = open.charges
        // Only modules that load something get a charge section; until their charges are read, a loaded one can still go.
        if (m.charge != null || !charges.isNullOrEmpty()) {
            SectionHeader("Charge", trailing = m.charge?.name ?: "None loaded")
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (!charges.isNullOrEmpty()) SecondaryButton(if (open.showCharges) "Hide charges" else "Load charge…", onLoadCharge, Modifier.weight(1f), enabled = !open.busy)
                if (m.charge != null) SecondaryButton("Unload", { onCharge(null) }, Modifier.weight(1f), enabled = !open.busy)
            }
            if (open.showCharges && !charges.isNullOrEmpty()) EchelonCard(padding = false) {
                charges.forEachIndexed { i, ch ->
                    if (i > 0) Hairline()
                    val loaded = ch.type == m.charge?.type
                    ListRow(ch.name, leading = { TypeIcon(ch.type, size = 32.dp, name = ch.name) }, trailing = if (loaded) ({ Tag("Loaded", tone = Tone.Accent) }) else null,
                        onClick = if (loaded || open.busy) null else ({ onCharge(ch.type) }))
                }
            }
        }
        SectionHeader("Swap for…", trailing = open.variants?.size?.takeIf { it > 1 }?.let { "${it - 1} other${if (it == 2) "" else "s"}" })
        open.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.warn) }
        if (open.busy) Text("Reading the module’s data…", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        val variants = open.variants
        when {
            variants == null -> SkeletonRows(rows = 3, label = "Reading the variants…")
            variants.isEmpty() -> Text("EVE’s data couldn’t be read; check the connection.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            variants.size == 1 && variants[0].type == m.type -> Text("This module has no other versions.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            else -> EchelonCard(padding = false) {
                variants.forEachIndexed { i, v ->
                    if (i > 0) Hairline()
                    val fitted = v.type == m.type
                    ListRow(v.name, leading = { TypeIcon(v.type, size = 32.dp, name = v.name) }, trailing = if (fitted) ({ Tag("Fitted", tone = Tone.Accent) }) else null,
                        onClick = if (fitted || open.busy) null else ({ onSwap(v.type) }))
                }
            }
        }
    }
}

/**
 * One drone type's options: how many the fit carries, whether they fly, removing them. [onQty] gets a step (−1, +1).
 * Kept apart from the sheet for a snapshot.
 */
@Composable
internal fun DroneOptions(d: DroneStats, onQty: (Int) -> Unit, onActive: (Boolean) -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            TypeIcon(d.type, size = 40.dp, contentDescription = d.name)
            Column(Modifier.weight(1f)) {
                Text(d.name, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(droneText(d), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(droneQtyText(d), Modifier.weight(1f), style = Echelon.type.num, color = c.text, maxLines = 1)
            SecondaryButton("−", { onQty(-1) }, enabled = d.qty > 1)
            SecondaryButton("+", { onQty(1) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ChoiceChip("In space", selected = d.active, onClick = { onActive(true) }, modifier = Modifier.weight(1f))
            ChoiceChip("In the bay", selected = !d.active, onClick = { onActive(false) }, modifier = Modifier.weight(1f))
        }
        SecondaryButton("Remove from the fit", onRemove, Modifier.fillMaxWidth())
    }
}

/**
 * A picker's content: a search box over the category's groups; a group opens its types, and a type is the pick. While
 * a query is typed the hits replace the groups. Kept apart from the sheet so a snapshot can render it.
 */
@Composable
internal fun PickerContent(p: PickerUi, edit: FitEditActions, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(pickerTitle(p.kind, p.rack), style = MaterialTheme.typography.titleSmall, color = c.text)
        OutlinedTextField(
            p.query, edit.onQuery, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(searchLabel(p.kind)) },
            leadingIcon = { Icon(EchelonIcons.Search, null, Modifier.size(18.dp), tint = c.textMuted) },
            trailingIcon = { if (p.query.isNotEmpty()) IconButton({ edit.onQuery("") }) { Icon(EchelonIcons.Close, "Clear search", Modifier.size(18.dp), tint = c.textMuted) } },
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text),
        )
        p.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.warn) }
        if (p.busy) Text("Checking where it goes…", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        val pick: (Long, String) -> Unit = { id, name -> if (!p.busy) edit.onPick(id, name) }
        val groups = p.groups
        val items = p.items
        when {
            p.searching -> {
                val hits = p.hits
                when {
                    hits == null -> SkeletonRows(rows = 3, label = "Searching…")
                    hits.isEmpty() -> Text("Nothing by that name in what has been read. Open a group first, or type the full name.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    else -> PickList(hits) { h ->
                        if (h.kind == HitKind.Group) ListRow(h.name, supporting = "Group", onClick = { edit.onGroup(h.id.toInt(), h.name) })
                        else ListRow(h.name, supporting = h.context, leading = { TypeIcon(h.id, size = 32.dp, name = h.name) }, onClick = { pick(h.id, h.name) })
                    }
                }
            }
            p.groupId != null -> {
                LinkButton("All groups", edit.onAllGroups)
                SectionHeader(p.groupName ?: "Group", count = items?.size)
                when {
                    items == null -> SkeletonRows(rows = 4, label = "Reading the group…")
                    items.isEmpty() -> Text("This group has nothing EVE lists.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    else -> PickList(items) { t -> ListRow(t.name, leading = { TypeIcon(t.id, size = 32.dp, name = t.name) }, onClick = { pick(t.id, t.name) }) }
                }
            }
            groups == null -> SkeletonRows(rows = 6, label = "Reading EVE’s groups…")
            groups.isEmpty() -> Text(if (p.note == null) "EVE lists nothing here." else "Close this and try again in a moment.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            else -> PickList(groups) { g -> ListRow(g.name, supporting = typeCount(g.typeIds.size), onClick = { edit.onGroup(g.id, g.name) }) }
        }
    }
}

@Composable
private fun <T> PickList(rows: List<T>, row: @Composable (T) -> Unit) = EchelonCard(padding = false) {
    rows.forEachIndexed { i, r -> if (i > 0) Hairline(); row(r) }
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
