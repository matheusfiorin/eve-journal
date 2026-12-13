package com.echelon.eve.plan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EchelonStripes
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.motion.pressScale
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing
import kotlinx.coroutines.launch

// The planner layout shared by Explore, Mine, Build and Trade: the answer first, the inputs summarised in a bar.
//
//   ParamBar      56 dp, pinned above the list: one ParamPill per main input, then "Adjust". A tap opens the AdjustSheet.
//   AdjustSheet   a bottom sheet holding the screen's full set of controls (the form that used to open the page).
//   content       a lazy column: the verdict (a compact PrimaryPanel), the list, then CollapsibleSections.
//   detail        a row's details open in a PlanDetailSheet instead of expanding inside the list.
//
// Paparazzi's tall pages (scroll = false) can't measure a lazy list, so the same items then go in a plain column, and
// the sheets (which Paparazzi can't draw as windows) draw as cards where they are called.

/** One input as its ParamPill shows it: [value] on the pill, "[label]: [value]" read aloud; [changed] from its default. */
@Immutable
data class Param(val label: String, val value: String, val changed: Boolean = false)

/** What a [PlannerScaffold]'s content adds: its blocks, top to bottom, each with a stable [key] where it has one. */
interface PlannerScope {
    fun item(key: String? = null, content: @Composable () -> Unit)
}

private class LazyPlannerScope(private val list: LazyListScope) : PlannerScope {
    override fun item(key: String?, content: @Composable () -> Unit) = list.item(key = key) { content() }
}

private class ColumnPlannerScope : PlannerScope {
    val items = ArrayList<Pair<String?, @Composable () -> Unit>>()
    override fun item(key: String?, content: @Composable () -> Unit) { items += key to content }
}

/** The pinned bar's height. */
private val ParamBarHeight = 56.dp

/**
 * A planner screen: the [ParamBar] of [params] pinned on top (with an Adjust pill that counts [adjustChanged] settings
 * moved from their defaults among those not on the bar), a 2 dp progress line under it while [busy], then [content]
 * in a lazy column. Every pill opens the [AdjustSheet] titled [adjustTitle] with [adjust] in it; [onReset] adds a
 * Reset action there. [sheets] is where the screen puts its [PlanDetailSheet].
 */
@Composable
fun PlannerScaffold(
    params: List<Param>,
    modifier: Modifier = Modifier,
    scroll: Boolean = true,
    adjustTitle: String = "Adjust",
    adjustChanged: Int = 0,
    onReset: (() -> Unit)? = null,
    busy: Boolean = false,
    adjust: @Composable ColumnScope.() -> Unit,
    sheets: @Composable () -> Unit = {},
    content: PlannerScope.() -> Unit,
) {
    var adjusting by rememberSaveable { mutableStateOf(false) }
    val pad = PaddingValues(start = Layout.gutter, end = Layout.gutter, top = Layout.pageTop, bottom = Layout.pageBottom)
    Column(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))) {
        ParamBar(params, adjustChanged, onOpen = { adjusting = true })
        // A fixed 2 dp slot, so the list doesn't shift when a recalculation starts or ends. Reduced motion gets a still line.
        Box(Modifier.fillMaxWidth().height(2.dp), contentAlignment = Alignment.BottomCenter) {
            when {
                !busy -> Hairline()
                Echelon.reduceMotion -> Box(Modifier.fillMaxSize().background(Echelon.colors.accent))
                else -> LinearProgressIndicator(Modifier.fillMaxSize(), color = Echelon.colors.accent, trackColor = Color.Transparent)
            }
        }
        if (scroll) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(Layout.blockGap)) {
                LazyPlannerScope(this).content()
            }
        } else {
            val items = ColumnPlannerScope().also { it.content() }.items
            Column(Modifier.fillMaxWidth().padding(pad), verticalArrangement = Arrangement.spacedBy(Layout.blockGap)) {
                items.forEach { (k, block) -> key(k) { block() } }
            }
        }
        sheets()
    }
    if (adjusting) AdjustSheet(adjustTitle, onDismiss = { adjusting = false }, onReset = onReset, content = adjust)
}

/** The planner's inputs at a glance: a row of [ParamPill]s that scrolls sideways, then the Adjust pill. */
@Composable
fun ParamBar(params: List<Param>, adjustChanged: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = ParamBarHeight).background(Echelon.colors.bg).horizontalScroll(rememberScrollState()).padding(horizontal = Layout.gutter),
        horizontalArrangement = Arrangement.spacedBy(Layout.itemGap), verticalAlignment = Alignment.CenterVertically,
    ) {
        params.forEach { p -> ParamPill(p.label, p.value, onOpen, changed = p.changed) }
        ParamPill("Adjust", "Adjust", onOpen, icon = EchelonIcons.Settings, badge = adjustChanged, description = if (adjustChanged > 0) "Adjust, $adjustChanged more changed" else "Adjust")
    }
}

/**
 * One input on the [ParamBar]: its value on a 32 dp plate (48 dp to the touch) with a down chevron. Steel-edged on
 * the accent's soft fill when [changed] from the default, so a moved setting shows without opening the sheet. With
 * [icon] it shows the icon instead of the chevron, and [badge] (when above 0) after the value.
 */
@Composable
fun ParamPill(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    changed: Boolean = false,
    icon: ImageVector? = null,
    badge: Int = 0,
    description: String = "$label: $value",
    clickLabel: String = "Adjust",
) {
    val c = Echelon.colors
    val shape = RoundedCornerShape(Radii.control)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.defaultMinSize(minHeight = Dimens.touch)
            .clickable(interactionSource = interaction, indication = null, onClickLabel = clickLabel, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.pressScale(interaction, .94f).height(Dimens.chip).clip(shape).background(if (changed) c.accentSoft else c.surface2)
                .border(1.dp, if (changed) c.accent else c.lineStrong, shape).indication(interaction, ripple(color = c.text)).padding(horizontal = Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(PillIcon), tint = c.textMuted)
            Text(value, style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 1)
            if (badge > 0) Text("$badge", style = Echelon.type.numSmall, color = c.accentStrong)
            if (icon == null) Icon(EchelonIcons.Chevron, null, Modifier.size(PillIcon).rotate(90f), tint = c.textFaint)
        }
    }
}

private val PillIcon = 14.dp

/**
 * The planner's full set of controls in a bottom sheet: [title], an optional Reset, the controls, and Done. Opens
 * fully (a form is no use half shown). Two actions at most: Reset and Done. In previews and screenshots (no window for
 * a sheet) it draws its body on the sheet's surface where it is called.
 */
@Composable
fun AdjustSheet(title: String, onDismiss: () -> Unit, onReset: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    if (LocalInspectionMode.current) {
        Box(Modifier.fillMaxWidth().background(Echelon.colors.surface1).padding(top = Spacing.lg)) { AdjustBody(title, onReset, onDismiss, scroll = false, content = content) }
        return
    }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Echelon.colors.surface1) {
        AdjustBody(title, onReset, close, scroll = true, content = content)
    }
}

@Composable
private fun AdjustBody(title: String, onReset: (() -> Unit)?, onDone: () -> Unit, scroll: Boolean, content: @Composable ColumnScope.() -> Unit) {
    // A screenshot lays it out at full height, where a scroll would have no bound.
    Column(
        Modifier.fillMaxWidth().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = Layout.gutter).padding(bottom = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Layout.blockGap),
    ) {
        SheetTitle(title) { if (onReset != null) LinkButton("Reset", onReset, tone = Tone.Neutral) }
        content()
        PrimaryButton("Done", onDone, Modifier.fillMaxWidth().padding(top = Spacing.sm))
    }
}

/**
 * A row's details in a bottom sheet that opens half way and drags to full: [title], an optional [subtitle] line, then
 * [content]. In previews and screenshots (no window for a sheet) it draws as a card where it is called.
 */
@Composable
fun PlanDetailSheet(title: String, onDismiss: () -> Unit, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Echelon.colors
    if (LocalInspectionMode.current) {
        EchelonCard(Modifier.fillMaxWidth().padding(horizontal = Layout.gutter, vertical = Layout.blockGap)) {
            DetailHead(title, subtitle)
            content()
        }
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false), containerColor = c.surface1) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Layout.gutter).padding(bottom = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            DetailHead(title, subtitle)
            content()
        }
    }
}

@Composable
private fun DetailHead(title: String, subtitle: String?) {
    Column(Modifier.padding(bottom = Spacing.xs)) {
        SheetTitle(title)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Echelon.colors.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SheetTitle(title: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = Dimens.touch), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = Echelon.type.screenTitle, color = Echelon.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}

/** A labelled group of chips in an [AdjustSheet]: the label, then the chips wrapping 8 dp apart. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceGroup(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Text(label, style = Echelon.type.label, color = Echelon.colors.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) { content() }
    }
}

/** An on/off setting whose whole row is the touch target (56 dp), with an optional supporting line. */
@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, supporting: String? = null) {
    val c = Echelon.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.text)
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        Switch(checked, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = c.accent))
    }
}

/** A list's sort order as a pill ("Profit per jump ▾") that opens a menu of [options] (key to label). */
@Composable
fun SortPill(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ParamPill("Sort", options.firstOrNull { it.first == selected }?.second ?: options.firstOrNull()?.second ?: "", { open = true }, clickLabel = "Change sort")
        DropdownMenu(open, { open = false }) {
            options.forEach { (k, label) ->
                val chosen = k == selected
                DropdownMenuItem(
                    text = { Text(label, style = MaterialTheme.typography.bodyMedium) },
                    onClick = { open = false; onSelect(k) },
                    modifier = Modifier.semantics { this.selected = chosen },
                    trailingIcon = if (chosen) ({ Icon(EchelonIcons.Check, null, Modifier.size(Dimens.iconSmall), tint = Echelon.colors.accent) }) else null,
                )
            }
        }
    }
}

/**
 * A secondary block, closed until asked for: a 48 dp header (the echelon stripes, [title], [count], a chevron) that
 * opens and closes [content]. Whether it is open is kept per [title] while the screen lives.
 */
@Composable
fun CollapsibleSection(title: String, modifier: Modifier = Modifier, count: Int? = null, initiallyOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = Echelon.colors
    var open by rememberSaveable(title) { mutableStateOf(initiallyOpen) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.touch)
                .clickable(onClickLabel = if (open) "Collapse" else "Expand", role = Role.Button) { open = !open }
                .semantics { heading(); stateDescription = if (open) "Expanded" else "Collapsed" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EchelonStripes(height = 9.dp)
            Spacer(Modifier.width(Spacing.sm))
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count != null) Text("$count", Modifier.padding(horizontal = Spacing.sm), style = Echelon.type.numSmall, color = c.textFaint)
            Icon(EchelonIcons.Chevron, null, Modifier.size(Dimens.iconSmall).rotate(if (open) 270f else 90f), tint = c.textFaint)
        }
        AnimatedVisibility(open) {
            Column(Modifier.fillMaxWidth().padding(top = Layout.headerGap), verticalArrangement = Arrangement.spacedBy(Layout.blockGap), content = content)
        }
    }
}

/** The pill text for a start system: its label among [starts], or "Elsewhere". */
internal fun startLabel(starts: List<Pair<Long, String>>, id: Long): String = starts.firstOrNull { it.first == id }?.second ?: "Elsewhere"
