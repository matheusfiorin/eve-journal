package com.echelon.eve.plan.starmap

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.model.SolarSystem
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.ListRow
import com.echelon.eve.ui.components.SecurityBadge
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.format.plural
import com.echelon.eve.ui.format.readable
import com.echelon.eve.ui.format.secBand
import com.echelon.eve.ui.format.secColor
import com.echelon.eve.ui.format.secLabel
import com.echelon.eve.ui.format.secText
import com.echelon.eve.ui.motion.rememberHaptics
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing

/** What the Star map shows. [focus] grows each time the map should move to the selected system (search, Locate me, a gate). */
data class StarMapUi(
    val map: RegionMap? = null,
    val systems: Map<Long, SolarSystem> = emptyMap(),
    val regionNames: Map<Long, String> = emptyMap(),
    val selected: Long? = null,
    val here: Long? = null,
    val panel: SystemPanel? = null,
    val query: String = "",
    val hits: List<MapHit> = emptyList(),
    val loading: Boolean = false,
    val problem: String? = null,
    val focus: Int = 0,
) {
    val hereName: String? get() = here?.let { systems[it]?.name }
}

class StarMapActions(
    /** Selects a system on the open map, or clears the selection (null). */
    val select: (Long?) -> Unit = {},
    /** Opens another region, selecting [select] there and moving to it. */
    val openRegion: (region: Long, select: Long?) -> Unit = { _, _ -> },
    val query: (String) -> Unit = {},
    val pick: (MapHit) -> Unit = {},
    /** Opens the pilot's own system; null when where they are is not known. */
    val locate: (() -> Unit)? = null,
    val retry: () -> Unit = {},
)

/** The most a pinch zooms in, in dp per map unit: a grid cell (28 units) about 84 dp wide. */
private const val MAX_DP_PER_UNIT = 3f
/** The zoom a search or Locate me moves to when the map is further out: names and security readable. */
private const val FOCUS_DP_PER_UNIT = 1.2f

/**
 * The Star map's region view, full-bleed: the region drawn on a canvas (pan with one finger, pinch, double-tap to zoom
 * in, tap a system to open its sheet, tap a neighbour's name to go there), a search field on top and two buttons (Locate
 * me, Fit). Everything else waits in the system sheet. Stateless: [StarMapRoute] loads the data.
 */
@Composable
fun StarMapScreen(ui: StarMapUi, actions: StarMapActions, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    val sheet = rememberBottomSheetScaffoldState(rememberStandardBottomSheetState(initialValue = SheetValue.PartiallyExpanded, skipHiddenState = true))
    val open = ui.selected != null
    var fits by remember { mutableStateOf(0) }
    BackHandler(enabled = ui.selected != null || ui.query.isNotEmpty()) { if (ui.query.isNotEmpty()) actions.query("") else actions.select(null) }
    LaunchedEffect(ui.selected) { if (ui.selected == null) sheet.bottomSheetState.partialExpand() }
    BottomSheetScaffold(
        sheetContent = {
            when {
                !open -> Spacer(Modifier.height(1.dp))
                ui.panel?.id == ui.selected -> SystemSheet(ui, actions)
                else -> SkeletonRows(Modifier.padding(horizontal = Layout.gutter).padding(bottom = Spacing.xxl), rows = 2, label = null)
            }
        },
        modifier = modifier,
        scaffoldState = sheet,
        sheetPeekHeight = if (open) 152.dp else 0.dp,
        sheetContainerColor = c.surface1,
        sheetContentColor = c.text,
        sheetShape = RoundedCornerShape(topStart = Radii.pop, topEnd = Radii.pop),
        containerColor = c.bg,
    ) { inner: PaddingValues ->
        Box(Modifier.fillMaxSize().padding(bottom = inner.calculateBottomPadding())) {
            when {
                ui.map != null && ui.map.nodes.isNotEmpty() -> RegionCanvas(ui, actions, fits)
                ui.problem != null -> Box(Modifier.padding(Layout.gutter).padding(top = 72.dp)) {
                    ErrorState("The map can't open", ui.problem, action = { LinkButton("Try again", actions.retry) })
                }
                ui.map != null -> Box(Modifier.padding(Layout.gutter).padding(top = 72.dp)) {
                    EmptyState("${ui.map.name.ifEmpty { "This region" }} has no stargates to draw. Search for another region.", title = "No gate map here", icon = EchelonIcons.Route)
                }
                else -> SkeletonRows(Modifier.padding(Layout.gutter).padding(top = 72.dp), rows = 3, label = "Loading the map…")
            }
            MapSearchBar(ui, actions, Modifier.align(Alignment.TopCenter))
            Column(Modifier.align(Alignment.TopEnd).padding(top = 76.dp, end = Layout.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                actions.locate?.let { MapButton("Locate me", it) { Icon(EchelonIcons.Target, null, Modifier.size(Dimens.icon), tint = c.text) } }
                if (ui.map != null && ui.map.nodes.isNotEmpty()) MapButton("Fit the region", { fits++ }) { Text("Fit", style = Echelon.type.chip, color = c.text) }
            }
        }
    }
}

/** [fits] counts taps on Fit: the canvas answers them, since it knows the view size; a counter, so two taps in a row both fit. */
@Composable
private fun RegionCanvas(ui: StarMapUi, actions: StarMapActions, fits: Int) {
    val map = ui.map ?: return
    val c = Echelon.colors
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    var view by remember { mutableStateOf(IntSize.Zero) }
    var cam by remember(map.region) { mutableStateOf<MapCamera?>(null) }
    val maxScale = MAX_DP_PER_UNIT * density.density
    val pad = with(density) { 40.dp.toPx() }
    fun fit() = MapCamera.fit(map.width, map.height, view.width.toFloat(), view.height.toFloat(), pad, maxScale)
    fun focusSelected() {
        val n = ui.selected?.let { map.byId[it] } ?: return
        cam = (cam ?: fit()).centerOn(n.x, n.y, view.width.toFloat(), view.height.toFloat(), FOCUS_DP_PER_UNIT * density.density)
    }
    LaunchedEffect(view, map.region) { if (view.width > 0 && cam == null) { cam = fit(); if (ui.focus > 0) focusSelected() } }
    LaunchedEffect(ui.focus) { if (view.width > 0 && ui.focus > 0) focusSelected() }
    LaunchedEffect(fits) { if (fits > 0 && view.width > 0) cam = fit() }

    // Labels are measured once per region, not per frame.
    val nameStyle = Echelon.type.label.copy(color = c.textMuted)
    val secStyle = Echelon.type.numSmall
    val exitStyle = Echelon.type.label.copy(color = c.textFaint)
    val names: Map<Long, TextLayoutResult> = remember(map, ui.systems, nameStyle) { map.nodes.associate { it.id to measurer.measure(ui.systems[it.id]?.name ?: "${it.id}", nameStyle) } }
    val secs: Map<Long, TextLayoutResult> = remember(map, ui.systems, secStyle, c.bg) {
        map.nodes.associate { n -> val s = ui.systems[n.id]?.sec ?: 0.0; n.id to measurer.measure(secLabel(s), secStyle.copy(color = readable(secText(s), c.bg))) }
    }
    val exitNames: Map<Long, TextLayoutResult> = remember(map, ui.regionNames, exitStyle) {
        map.exits.filter { it.label }.associate { e -> e.to to measurer.measure("${ui.systems[e.to]?.name ?: ""} › ${ui.regionNames[e.region].orEmpty()}".trim(' ', '›'), exitStyle) }
    }
    val current by rememberUpdatedState(ui)
    val act by rememberUpdatedState(actions)
    val dot = with(density) { 5.dp.toPx() }
    val ring = with(density) { 11.dp.toPx() }
    val hereRing = with(density) { 15.dp.toPx() }
    val hit = with(density) { (Spacing.touch / 2).toPx() }
    val stroke = with(density) { 1.5.dp.toPx() }
    val dash = remember(density) { PathEffect.dashPathEffect(floatArrayOf(with(density) { 4.dp.toPx() }, with(density) { 4.dp.toPx() })) }
    val describe = remember(map, ui.selected, ui.systems) {
        val sel = ui.selected?.let { ui.systems[it] }
        "Map of ${map.name}, ${plural(map.nodes.size, "system")}." + (sel?.let { " Selected: ${it.name}, ${secLabel(it.sec)} ${secBand(it.sec).label}." } ?: " Search to find a system.")
    }

    Canvas(
        Modifier.fillMaxSize()
            .onSizeChanged { view = it }
            .semantics { contentDescription = describe }
            .pointerInput(map.region) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    cam = cam?.zoom(zoom, centroid.x, centroid.y)?.pan(pan.x, pan.y)
                }
            }
            .pointerInput(map.region) {
                detectTapGestures(
                    onDoubleTap = { p -> cam = cam?.zoom(2f, p.x, p.y) },
                    onTap = { p ->
                        val k = cam ?: return@detectTapGestures
                        val node = k.nearest(map.nodes, p.x, p.y, hit)
                        val exit = if (node == null) k.nearestExit(map.exits, p.x, p.y, hit * 1.4f) else null
                        when {
                            node != null -> { haptics.select(); act.select(node.id) }
                            exit != null -> { haptics.tick(); act.openRegion(exit.region, exit.to) }
                            current.selected != null -> act.select(null)
                        }
                    },
                )
            },
    ) {
        val k = cam ?: return@Canvas
        val lod = MapLod.of(k.scale / density.density)
        fun visible(x: Float, y: Float, margin: Float = 80f) = x > -margin && y > -margin && x < size.width + margin && y < size.height + margin
        // Gates: solid inside a constellation, dashed between constellations; stubs toward neighbouring regions.
        for (e in map.edges) {
            val a = map.byId[e.a] ?: continue; val b = map.byId[e.b] ?: continue
            val pa = Offset(k.screenX(a.x), k.screenY(a.y)); val pb = Offset(k.screenX(b.x), k.screenY(b.y))
            if (!visible(pa.x, pa.y, 4000f) && !visible(pb.x, pb.y, 4000f)) continue
            drawLine(c.lineStrong, pa, pb, stroke, pathEffect = if (e.cross) dash else null)
        }
        for (e in map.exits) {
            val a = map.byId[e.from] ?: continue
            val pa = Offset(k.screenX(a.x), k.screenY(a.y)); val pe = Offset(k.screenX(e.x), k.screenY(e.y))
            drawLine(c.tick, pa, pe, stroke, pathEffect = dash)
            val t = exitNames[e.to]
            if (e.label && t != null && lod != MapLod.Min && visible(pe.x, pe.y)) drawText(t, topLeft = Offset(pe.x - t.size.width / 2f, pe.y - t.size.height - 2f))
        }
        // Where the pilot is, then the selection, under the dots.
        current.here?.let { map.byId[it] }?.let { n -> drawCircle(c.ok, hereRing, Offset(k.screenX(n.x), k.screenY(n.y)), style = Stroke(stroke)) }
        current.selected?.let { map.byId[it] }?.let { n ->
            val p = Offset(k.screenX(n.x), k.screenY(n.y))
            drawCircle(c.accentSoft, ring, p); drawCircle(c.accent, ring, p, style = Stroke(stroke * 1.4f))
        }
        for (n in map.nodes) {
            val p = Offset(k.screenX(n.x), k.screenY(n.y))
            if (!visible(p.x, p.y)) continue
            drawCircle(secColor(current.systems[n.id]?.sec ?: 0.0), dot, p)
            if (lod == MapLod.Min) continue
            names[n.id]?.let { t -> drawText(t, topLeft = Offset(p.x - t.size.width / 2f, p.y + ring + 2f)) }
            if (lod == MapLod.Full) secs[n.id]?.let { t -> drawText(t, topLeft = Offset(p.x + ring + 2f, p.y - t.size.height / 2f)) }
        }
    }
}

@Composable
private fun MapSearchBar(ui: StarMapUi, actions: StarMapActions, modifier: Modifier) {
    val c = Echelon.colors
    Column(modifier.fillMaxWidth().widthIn(max = Spacing.maxContent).padding(horizontal = Layout.gutter, vertical = Spacing.sm)) {
        OutlinedTextField(
            ui.query, actions.query, Modifier.fillMaxWidth().heightIn(min = Dimens.searchField), singleLine = true,
            placeholder = { Text(ui.map?.name?.takeIf { it.isNotEmpty() }?.let { "$it · find a system or region" } ?: "Find a system or region", color = c.textFaint) },
            leadingIcon = { Icon(EchelonIcons.Search, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint) },
            trailingIcon = if (ui.query.isEmpty()) null else { { Box(Modifier.size(Spacing.touch).clickable(onClickLabel = "Clear the search", role = Role.Button) { actions.query("") }, contentAlignment = Alignment.Center) { Icon(EchelonIcons.Close, null, Modifier.size(Dimens.iconSmall), tint = c.textMuted) } } },
            shape = RoundedCornerShape(Radii.control),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text,
                focusedContainerColor = c.surface1, unfocusedContainerColor = c.surface1, cursorColor = c.accent),
        )
        if (ui.query.trim().length >= 2) {
            Column(Modifier.fillMaxWidth().padding(top = Spacing.xs).clip(RoundedCornerShape(Radii.pop)).background(c.surface2).border(1.dp, c.line, RoundedCornerShape(Radii.pop))) {
                if (ui.hits.isEmpty()) Text("No system or region by that name.", Modifier.padding(Layout.rowPaddingH), style = Echelon.type.bodyDense, color = c.textMuted)
                ui.hits.forEachIndexed { i, h ->
                    if (i > 0) Hairline()
                    val sec = h.sec
                    ListRow(h.name, supporting = if (sec == null) "Region" else h.regionName, onClick = { actions.pick(h) },
                        trailing = if (sec == null) null else { { SecurityBadge(sec) } })
                }
            }
        }
    }
}

@Composable
private fun MapButton(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val c = Echelon.colors
    val shape = RoundedCornerShape(Radii.control)
    Box(
        Modifier.size(Spacing.touch).clip(shape).background(c.surface2).border(1.dp, c.lineStrong, shape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The selected system: name and security, where it is, the route from the pilot, then gates and NPC stations. */
@Composable
private fun SystemSheet(ui: StarMapUi, actions: StarMapActions) {
    val p = ui.panel ?: return
    val c = Echelon.colors
    val map = ui.map
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Layout.gutter).padding(bottom = Spacing.xxl)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(p.name, style = Echelon.type.screenTitle, color = c.text)
            SecurityBadge(p.sec)
        }
        Text(listOf(p.constellation, p.regionName).filter { it.isNotEmpty() }.joinToString(" · "), style = Echelon.type.bodyDense, color = c.textMuted)
        Spacer(Modifier.height(Spacing.sm))
        when {
            ui.here == p.id -> Tag("You are here", tone = Tone.Ok)
            p.route != null && ui.hereName != null -> {
                val risky = p.route.risky
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text("${plural(p.route.jumps, "jump")} from ${ui.hereName}", style = Echelon.type.bodyDense, color = c.text)
                    if (risky > 0) Tag("${plural(risky, "system")} outside high-sec", tone = Tone.Warn)
                }
            }
            ui.here == null -> Text("Where you are is not known, so there is no route yet.", style = Echelon.type.bodyDense, color = c.textFaint)
        }
        SectionHeader("Gates", count = p.gates.size)
        p.gates.forEachIndexed { i, g ->
            if (i > 0) Hairline()
            val outside = g.region != p.region
            ListRow(g.name, supporting = if (outside) ui.regionNames[g.region] ?: "Another region" else null,
                trailing = { SecurityBadge(g.sec) },
                onClick = { if (outside || map?.byId?.containsKey(g.id) != true) actions.openRegion(g.region, g.id) else actions.select(g.id) })
        }
        SectionHeader("NPC stations", count = p.stations.size)
        if (p.stations.isEmpty()) Text("No NPC stations.", style = Echelon.type.bodyDense, color = c.textMuted)
        p.stations.take(8).forEachIndexed { i, st ->
            if (i > 0) Hairline()
            ListRow(st.name, supporting = st.services.joinToString(", ").ifEmpty { "No industry or market services" }, supportingLines = 2)
        }
        if (p.stations.size > 8) Text("and ${plural(p.stations.size - 8, "more station")}", Modifier.padding(top = Spacing.xs), style = Echelon.type.label, color = c.textFaint)
        if (p.belts > 0) Text(plural(p.belts, "asteroid belt"), Modifier.padding(top = Layout.blockGap), style = Echelon.type.bodyDense, color = c.textMuted)
    }
}
