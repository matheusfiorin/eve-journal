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
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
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
import com.echelon.eve.core.map.MapLive
import com.echelon.eve.core.model.SolarSystem
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.KeyValueRow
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
    val overlays: List<OverlayInfo> = emptyList(),
    val overlay: String = MapOverlays.SECURITY,
    /** The overlay's values over the open region; null while it loads (and for security, which draws no halos). */
    val frame: OverlayFrame? = null,
    val ships: List<JumpShip> = emptyList(),
    val jump: String? = null,
    /** Low- and null-sec systems within [jump]'s range of the selected system, nearest first. */
    val range: List<RangeHit> = emptyList(),
    /** Alliance and faction names known so far (sov, faction warfare). */
    val names: Map<Long, String> = emptyMap(),
    /** The live feeds' last read, null until the first one; its `failed` names the feeds that didn't answer. */
    val live: MapLive.Status? = null,
    /** Which view of the region is shown: [MapView.MAP], [MapView.LIST] or [MapView.THREE_D]. */
    val view: String = MapView.MAP,
    /** The List view's rows, sorted by [listSort] and [listDir]; null while they load. */
    val list: List<MapListRow>? = null,
    val listSort: String = MapListSort.DEFAULT,
    val listDir: Int = -1,
    /** The List view's rows didn't load for the open region. */
    val listFailed: Boolean = false,
    /** The 3D view's positions (map.positions) for the open region; null while they load. The same list until the region changes. */
    val positions: List<Placed>? = null,
    /** The 3D view's positions didn't load for the open region. */
    val positionsFailed: Boolean = false,
) {
    val hereName: String? get() = here?.let { systems[it]?.name }
    val overlayInfo: OverlayInfo? get() = overlays.firstOrNull { it.key == overlay }
    val ship: JumpShip? get() = jump?.let { j -> ships.firstOrNull { it.key == j } }
    val rangeIds: Set<Long> get() = range.mapTo(HashSet()) { it.id }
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
    val overlay: (String) -> Unit = {},
    /** Turns jump range on for a ship key, or off (null). */
    val jump: (String?) -> Unit = {},
    /** Switches between the region's views ([MapView]). */
    val view: (String) -> Unit = {},
    /** A tap on a List view header: sorts by that column, or flips the order of the sorted one. */
    val sort: (String) -> Unit = {},
    /** A tap on a List view row: shows that system on the map, selected. */
    val open: (Long) -> Unit = {},
)

/** The views of the open region, in the order the switch shows them. */
object MapView {
    const val MAP = "map"
    const val LIST = "list"
    const val THREE_D = "3d"
    val ALL = listOf(MAP to "Map", LIST to "List", THREE_D to "3D")
}

/** The most a pinch zooms in, in dp per map unit: a grid cell (28 units) about 84 dp wide. */
private const val MAX_DP_PER_UNIT = 3f
/** The zoom a search or Locate me moves to when the map is further out: names and security readable. */
private const val FOCUS_DP_PER_UNIT = 1.2f

/**
 * The Star map's region view, full-bleed: the region drawn on a canvas (pan with one finger, pinch, double-tap to zoom
 * in, tap a system to open its sheet, tap a neighbour's name to go there), a search field on top with the Map / List
 * switch under it, and two buttons (Locate me, Fit). The List view is the region as a sortable table ([StarMapList]); a
 * row opens its system on the map. The 3D view is the region in 3D ([Region3D]) under the same search field and buttons,
 * with the same system sheet. Everything else waits in the system sheet. Stateless: [StarMapRoute] loads the data.
 */
@Composable
fun StarMapScreen(ui: StarMapUi, actions: StarMapActions, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    val sheet = rememberBottomSheetScaffoldState(rememberStandardBottomSheetState(initialValue = SheetValue.PartiallyExpanded, skipHiddenState = true))
    val open = ui.selected != null
    var fits by remember { mutableStateOf(0) }
    var options by remember { mutableStateOf(false) }
    val listing = ui.view == MapView.LIST
    val threeD = ui.view == MapView.THREE_D
    // The focus count when 3D was opened: Region3D flies to later picks, even one that loads another region first.
    val focusFrom = remember(threeD) { ui.focus }
    // Back clears the search, then leaves the List view for the map, then clears the selection, then leaves 3D for the map.
    BackHandler(enabled = ui.selected != null || ui.query.isNotEmpty() || listing || threeD) {
        when {
            ui.query.isNotEmpty() -> actions.query("")
            listing -> actions.view(MapView.MAP)
            ui.selected != null -> actions.select(null)
            else -> actions.view(MapView.MAP)
        }
    }
    LaunchedEffect(ui.selected, listing) { if (ui.selected == null || listing) sheet.bottomSheetState.partialExpand() }
    BottomSheetScaffold(
        sheetContent = {
            when {
                !open || listing -> Spacer(Modifier.height(1.dp))
                ui.panel?.id == ui.selected -> SystemSheet(ui, actions)
                else -> SkeletonRows(Modifier.padding(horizontal = Layout.gutter).padding(bottom = Spacing.xxl), rows = 2, label = null)
            }
        },
        modifier = modifier,
        scaffoldState = sheet,
        // The list marks its selected row itself; the sheet belongs to the map.
        sheetPeekHeight = if (open && !listing) 152.dp else 0.dp,
        sheetContainerColor = c.surface1,
        sheetContentColor = c.text,
        sheetShape = RoundedCornerShape(topStart = Radii.pop, topEnd = Radii.pop),
        containerColor = c.bg,
    ) { inner: PaddingValues ->
        if (ui.view == MapView.LIST) Column(Modifier.fillMaxSize().padding(bottom = inner.calculateBottomPadding())) {
            MapSearchBar(ui, actions, Modifier)
            val rows = ui.list
            when {
                ui.listFailed -> Box(Modifier.padding(Layout.gutter)) {
                    ErrorState("The list can't open", "The region's systems didn't load.", action = { LinkButton("Try again", actions.retry) })
                }
                rows == null -> SkeletonRows(Modifier.padding(Layout.gutter), rows = 4, label = "Loading the list…")
                else -> StarMapList(rows, ui.listSort, ui.listDir, actions.sort, actions.open, Modifier.weight(1f), selected = ui.selected)
            }
        } else Box(Modifier.fillMaxSize().padding(bottom = inner.calculateBottomPadding())) {
            val positions = ui.positions
            when {
                threeD && ui.positionsFailed -> Box(Modifier.padding(Layout.gutter).padding(top = 124.dp)) {
                    ErrorState("The 3D view can't open", "The region's positions didn't load.", action = { LinkButton("Try again", actions.retry) })
                }
                threeD && ui.problem != null && (positions.isNullOrEmpty() || ui.map == null) -> Box(Modifier.padding(Layout.gutter).padding(top = 124.dp)) {
                    ErrorState("The map can't open", ui.problem, action = { LinkButton("Try again", actions.retry) })
                }
                threeD && (positions == null || ui.map == null) -> SkeletonRows(Modifier.padding(Layout.gutter).padding(top = 124.dp), rows = 3, label = "Loading the 3D view…")
                threeD && positions.isNullOrEmpty() -> Box(Modifier.padding(Layout.gutter).padding(top = 124.dp)) {
                    EmptyState("${ui.map?.name?.takeIf { it.isNotEmpty() } ?: "This region"} has no systems to draw. Search for another region.", title = "Nothing to show in 3D", icon = EchelonIcons.Route)
                }
                threeD -> Region3D(
                    systems = positions.orEmpty(), edges = ui.map?.edges.orEmpty(), known = ui.systems, selected = ui.selected, here = ui.here,
                    onSelect = actions.select, fits = fits, focus = ui.focus, focusFrom = focusFrom, description = describe3D(ui, positions.orEmpty().size),
                )
                ui.map != null && ui.map.nodes.isNotEmpty() -> RegionCanvas(ui, actions, fits)
                ui.problem != null -> Box(Modifier.padding(Layout.gutter).padding(top = 124.dp)) {
                    ErrorState("The map can't open", ui.problem, action = { LinkButton("Try again", actions.retry) })
                }
                ui.map != null -> Box(Modifier.padding(Layout.gutter).padding(top = 124.dp)) {
                    EmptyState("${ui.map.name.ifEmpty { "This region" }} has no stargates to draw. Search for another region.", title = "No gate map here", icon = EchelonIcons.Route)
                }
                else -> SkeletonRows(Modifier.padding(Layout.gutter).padding(top = 124.dp), rows = 3, label = "Loading the map…")
            }
            MapSearchBar(ui, actions, Modifier.align(Alignment.TopCenter))
            Column(Modifier.align(Alignment.TopEnd).padding(top = 128.dp, end = Layout.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                actions.locate?.let { MapButton("Locate me", it) { Icon(EchelonIcons.Target, null, Modifier.size(Dimens.icon), tint = c.text) } }
                val drawn = if (threeD) !ui.positions.isNullOrEmpty() && ui.map != null else ui.map != null && ui.map.nodes.isNotEmpty()
                if (drawn) MapButton("Fit the region", { fits++ }) { Text("Fit", style = Echelon.type.chip, color = c.text) }
            }
            // Overlays are not drawn in 3D, so its legend is left out there.
            if (!threeD && ui.map != null && ui.map.nodes.isNotEmpty()) LegendChip(ui, { options = true }, Modifier.align(Alignment.BottomStart).padding(Layout.gutter))
        }
    }
    if (options) {
        ModalBottomSheet(onDismissRequest = { options = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface1) {
            MapOptions(ui, actions)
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
    val describe = remember(map, ui.selected, ui.systems, ui.overlayInfo) {
        val sel = ui.selected?.let { ui.systems[it] }
        "Map of ${map.name}, ${plural(map.nodes.size, "system")}, showing ${ui.overlayInfo?.label?.lowercase() ?: "security"}." +
            (sel?.let { " Selected: ${it.name}, ${secLabel(it.sec)} ${secBand(it.sec).label}." } ?: " Search to find a system.")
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
        // The overlay's halos (√ scale, as the web), then jump range rings.
        val f = current.frame
        if (f != null && f.strength.isNotEmpty()) {
            val base = current.overlayInfo?.color ?: c.accent
            for (n in map.nodes) {
                val s = f.strength[n.id] ?: continue
                val p = Offset(k.screenX(n.x), k.screenY(n.y))
                val r = MapOverlays.haloRadius(s) * k.scale
                if (!visible(p.x, p.y, r)) continue
                drawCircle((f.color[n.id] ?: base).copy(alpha = MapOverlays.haloAlpha(s)), r, p)
            }
        }
        val inRange = current.rangeIds
        if (inRange.isNotEmpty()) for (n in map.nodes) {
            if (n.id !in inRange) continue
            drawCircle(c.info, maxOf(MapOverlays.RANGE_RING * k.scale, ring * 1.2f), Offset(k.screenX(n.x), k.screenY(n.y)), style = Stroke(stroke))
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

/** What a screen reader hears for the 3D view: the region, its size, and the selected system. */
private fun describe3D(ui: StarMapUi, count: Int): String {
    val sel = ui.selected?.let { ui.systems[it] }
    return "Region in 3D: ${ui.map?.name?.takeIf { it.isNotEmpty() } ?: "this region"}, ${plural(count, "system")}." +
        (sel?.let { " Selected: ${it.name}, ${secLabel(it.sec)} ${secBand(it.sec).label}." } ?: " Search to find a system.")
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
        if (ui.query.trim().length < 2) Row(Modifier.padding(top = Spacing.xs).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            MapView.ALL.forEach { (key, label) -> ChoiceChip(label, ui.view == key, { actions.view(key) }) }
        }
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
        val info = ui.overlayInfo
        val value = ui.frame?.text?.get(p.id)
        if (info != null && info.key != MapOverlays.SECURITY && !value.isNullOrEmpty()) KeyValueRow(info.label, value)
        p.live?.let { LiveFacts(it, ui.names, ui.live) }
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
        val ship = ui.ship
        if (ship != null && ui.range.isNotEmpty()) {
            SectionHeader("In jump range", subtitle = "${ship.name} · ${ship.ly} ly", count = ui.range.size)
            ui.range.take(12).forEachIndexed { i, h ->
                if (i > 0) Hairline()
                val sys = ui.systems[h.id]
                ListRow(sys?.name ?: "${h.id}", supporting = listOfNotNull("%.2f ly".format(java.util.Locale.US, h.ly), sys?.let { ui.regionNames[it.region] }).joinToString(" · "),
                    trailing = if (sys == null) null else { { SecurityBadge(sys.sec) } },
                    onClick = if (sys == null) null else { { actions.openRegion(sys.region, sys.id) } })
            }
        }
    }
}

/** The system's last hour from ESI, its ~24 h kills, and who holds it. Only what has something to say. */
@Composable
private fun LiveFacts(l: PanelLive, names: Map<Long, String>, live: MapLive.Status?) {
    // Before the first read, or when a feed failed, its zeros mean nothing: leave those rows out.
    val kills = live != null && "kills" !in live.failed
    val jumps = live != null && "jumps" !in live.failed
    if (kills || jumps) SectionHeader("Last hour")
    if (kills) {
        KeyValueRow("Ship kills", "${l.shipKills}", numeric = true)
        if (l.podKills > 0) KeyValueRow("Pod kills", "${l.podKills}", numeric = true)
        if (l.npcKills > 0) KeyValueRow("NPC kills", "${l.npcKills}", numeric = true)
    }
    if (jumps) KeyValueRow("Jumps", "${l.jumps}", numeric = true)
    l.kills24?.let { KeyValueRow("Ship kills (~24 h)", "~${Math.round(it)}", numeric = true) }
    l.sov?.let { KeyValueRow("Sovereignty", names[it] ?: "Alliance $it") }
    l.fw?.let { f -> KeyValueRow("Faction warfare", listOfNotNull(f.occupier?.let { names[it] ?: "Faction $it" }, if (f.contested == "uncontested") "uncontested" else "${f.contested} ${Math.round(f.share * 100)}%").joinToString(" · ")) }
    l.incursion?.let { KeyValueRow("Incursion", it.state.ifEmpty { "active" }) }
    l.industry?.manufacturing?.let { KeyValueRow("Manufacturing index", "%.2f%%".format(java.util.Locale.US, it * 100), numeric = true) }
}

/** The legend as one tappable line over the map: the overlay and what matters about it here. Opens the options sheet. */
@Composable
private fun LegendChip(ui: StarMapUi, onClick: () -> Unit, modifier: Modifier) {
    val c = Echelon.colors
    val shape = RoundedCornerShape(Radii.control)
    val info = ui.overlayInfo
    val text = if (ui.live == null && info?.feed != null) "${info.label} · loading live data"
        else MapOverlays.summary(info, ui.frame, ui.map?.name.orEmpty(), ui.ship?.takeIf { ui.selected != null }?.let { it to ui.range.size }) { ui.names[it] }
    Row(
        modifier.widthIn(max = 320.dp).heightIn(min = Spacing.touch).clip(shape).background(c.surface2).border(1.dp, c.lineStrong, shape)
            .clickable(onClickLabel = "Change the overlay and jump range", role = Role.Button, onClick = onClick).padding(horizontal = Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Swatches(ui)
        Text(text, style = Echelon.type.label, color = if (ui.frame?.down.isNullOrEmpty()) c.text else c.warn, maxLines = 2)
        Icon(EchelonIcons.More, null, Modifier.size(Dimens.iconSmall), tint = c.textMuted)
    }
}

@Composable
private fun Swatches(ui: StarMapUi) {
    val c = Echelon.colors
    val colors = when (ui.overlay) {
        MapOverlays.SECURITY -> listOf(1.0, 0.4, -0.5).map(::secColor)
        "sov" -> ui.frame?.legend?.let { lg -> lg.owners.take(3).mapNotNull { lg.ownerColors[it.first] } }.orEmpty().ifEmpty { listOf(c.textFaint) }
        else -> listOf(ui.overlayInfo?.color ?: c.accent)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { colors.forEach { Box(Modifier.size(9.dp).clip(RoundedCornerShape(99.dp)).background(it)) } }
}

/** Everything that changes what the map shows, in one sheet: the full legend, the 15 overlays in groups, jump range. */
@Composable
private fun MapOptions(ui: StarMapUi, actions: StarMapActions) {
    val c = Echelon.colors
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Layout.gutter).padding(bottom = Spacing.xxl)) {
        Text("Map options", style = Echelon.type.screenTitle, color = c.text)
        LegendDetail(ui)
        if (ui.overlays.isNotEmpty()) {
            SectionHeader("Overlay")
            MapOverlays.GROUPS.forEach { (group, keys) ->
                Text(group, Modifier.padding(top = Spacing.sm, bottom = Spacing.xs), style = Echelon.type.label, color = c.textMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Layout.itemGap)) {
                    keys.mapNotNull { k -> ui.overlays.firstOrNull { it.key == k } }.forEach { o -> ChoiceChip(o.label, o.key == ui.overlay, { actions.overlay(o.key) }) }
                }
            }
        }
        if (ui.ships.isNotEmpty()) {
            SectionHeader("Jump range", subtitle = "Low-sec and null-sec systems a jump drive reaches from the selected system")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Layout.itemGap)) {
                ChoiceChip("Off", ui.jump == null, { actions.jump(null) })
                ui.ships.forEach { sh -> ChoiceChip("${sh.name} · ${sh.ly} ly", sh.key == ui.jump, { actions.jump(sh.key) }) }
            }
            if (ui.jump != null && ui.selected == null) Text("Select a system on the map to see its range.", Modifier.padding(top = Spacing.xs), style = Echelon.type.bodyDense, color = c.textMuted)
        }
    }
}

/** The legend in full, as the website draws it under the map. */
@Composable
private fun LegendDetail(ui: StarMapUi) {
    val c = Echelon.colors
    val info = ui.overlayInfo
    val f = ui.frame
    @Composable fun Swatch(color: Color, size: Int = 10) = Box(Modifier.size(size.dp).clip(RoundedCornerShape(99.dp)).background(color))
    @Composable fun Line(text: String, color: Color = c.textMuted) = Text(text, style = Echelon.type.bodyDense, color = color)
    Column(Modifier.padding(top = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(info?.label ?: "Security", style = Echelon.type.overline, color = c.textMuted)
        when (ui.overlay) {
            MapOverlays.SECURITY -> listOf("High 0.5+" to listOf(1.0, 0.8, 0.5), "Low 0.1–0.4" to listOf(0.4, 0.3, 0.1), "Null" to listOf(-0.5)).forEach { (label, values) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) { values.forEach { Swatch(secColor(it)) }; Spacer(Modifier.size(Spacing.xs)); Line(label, c.text) }
            }
            "sov" -> {
                val lg = f?.legend
                lg?.owners?.forEach { (o, n) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Swatch(lg.ownerColors[o] ?: c.textFaint); Line("${ui.names[o] ?: "Alliance $o"} · ${plural(n, "system")}", c.text)
                    }
                }
                val more = (f?.legend?.ownerCount ?: 0) - (f?.legend?.owners?.size ?: 0)
                if (more > 0) Line("and ${plural(more, "more owner")}")
            }
            "incursion" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) { Swatch(info?.color ?: c.accent); Line("Infested system", c.text) }
            "fw" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Line("uncontested"); Swatch((info?.color ?: c.accent).copy(alpha = .45f), 8); Swatch(info?.color ?: c.accent, 16); Line("close to flipping")
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Line("0"); Swatch((info?.color ?: c.accent).copy(alpha = .3f), 8); Swatch(info?.color ?: c.accent, 18)
                    Line("max ${f?.legend?.maxText?.ifEmpty { "0" } ?: "…"}", c.text)
                }
                Line("Halo size on a √ scale")
            }
        }
        if (ui.overlay == "danger") Line("For a T1 industrial carrying 100M ISK. Live gate camps are not on the app's map yet.")
        when {
            f == null || ui.overlay == MapOverlays.SECURITY -> Unit
            f.down.isNotEmpty() -> Tag("${MapOverlays.FEED_NAMES[f.down] ?: "Feed"} unavailable", tone = Tone.Warn)
            f.legend.empty -> Line("No ${info?.noun ?: "values"} in ${ui.map?.name?.ifEmpty { null } ?: "this region"} right now")
        }
        val ship = ui.ship
        if (ship != null && ui.selected != null) Line(
            "${if (ui.range.isEmpty()) "No low-sec or null-sec systems" else plural(ui.range.size, "system")} within ${ship.ly} ly (${ship.name})", c.text)
    }
}
