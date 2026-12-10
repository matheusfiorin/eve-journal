package com.echelon.eve.plan.starmap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.plan.locationOf
import com.echelon.eve.plan.plan
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EmptyState
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException

/** Where the map opens with no argument and no known pilot location: The Forge, with Jita selected. */
internal val DEFAULT_PLACE = MapPlace(region = 10000002L, selected = 30000142L)

/**
 * The Star map (region view). Opens on [ScreenContext.arg] (the website's `r=…&s=…`, or a bare system id), else the
 * flying pilot's system, else Jita. Every number comes from the planner bridge (map.region, map.panel), so it matches
 * the website.
 */
@Composable
fun StarMapRoute(ctx: ScreenContext) {
    val c = LocalAppContainer.current
    if (c == null) { EmptyState("The map needs the app's data.", title = "No map yet", icon = EchelonIcons.Route); return }
    val market by c.market.state.collectAsStateWithLifecycle()
    val pilots by c.pilots.pilots.collectAsStateWithLifecycle()
    val wing by c.wing.wing.collectAsStateWithLifecycle()
    val names by c.eveNames.names.collectAsStateWithLifecycle()
    val pilot = ctx.pilot
    val here = remember(pilot, pilots, wing) {
        pilot?.let { p -> runCatching { locationOf(c.pilots.state(p), c.wing.of(p))?.solarSystemId }.getOrNull() }
    }
    val data = market.data
    val systems = data?.systems.orEmpty()
    val regionNames = remember(data) { MapSearch.regions(data?.gateMap) }

    var ui by remember { mutableStateOf(StarMapUi()) }
    var place by remember { mutableStateOf<MapPlace?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    var overlay by rememberSaveable { mutableStateOf(MapOverlays.SECURITY) }
    var jump by rememberSaveable { mutableStateOf<String?>(null) }
    var overlays by remember { mutableStateOf<List<OverlayInfo>>(emptyList()) }
    var ships by remember { mutableStateOf<List<JumpShip>>(emptyList()) }
    var live by remember { mutableStateOf<com.echelon.eve.core.map.MapLive.Status?>(null) }
    var frame by remember { mutableStateOf<OverlayFrame?>(null) }
    var frameRegion by remember { mutableStateOf<Long?>(null) }
    var range by remember { mutableStateOf<List<RangeHit>>(emptyList()) }
    var view by rememberSaveable { mutableStateOf(MapView.MAP) }
    var listSort by rememberSaveable { mutableStateOf(MapListSort.DEFAULT) }
    var listDir by rememberSaveable { mutableIntStateOf(-1) }
    // The open region's rows for the List view, and the region they are for; null until the first answer.
    var listRows by remember { mutableStateOf<Pair<Long, List<MapListRow>>?>(null) }
    var listFailed by remember { mutableStateOf<Long?>(null) }
    // The open region's 3D positions, and the region they are for. Loaded once per region and kept as the same list,
    // since a new list reframes the 3D camera.
    var positions by remember { mutableStateOf<Pair<Long, List<Placed>>?>(null) }
    var positionsFailed by remember { mutableStateOf<Long?>(null) }

    // Where to open: the argument, else the pilot's system, else Jita. Chosen once the systems are known.
    LaunchedEffect(systems.isNotEmpty()) {
        if (place != null || systems.isEmpty()) return@LaunchedEffect
        val asked = MapPlace.parse(ctx.arg)
        val sel = asked.selected?.takeIf { it in systems } ?: here?.takeIf { asked.region == null && it in systems }
        place = when {
            sel != null -> MapPlace(systems.getValue(sel).region, sel)
            asked.region != null -> MapPlace(asked.region, null)
            else -> DEFAULT_PLACE
        }
        ui = ui.copy(focus = if (place?.selected != null) 1 else 0)
    }

    val region = place?.region
    LaunchedEffect(region, data, tries) {
        val problem = c.plan.notReady(data, market.universeJson)
        if (problem != null) { ui = ui.copy(problem = problem, loading = false); return@LaunchedEffect }
        if (region == null) return@LaunchedEffect
        ui = ui.copy(loading = true, problem = null)
        try {
            val bridge = c.plan.ready() ?: return@LaunchedEffect
            val map = RegionMap.parse(bridge.call("map.region", buildJsonObject { put("region", region) }))
            ui = ui.copy(map = map, loading = false)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            ui = ui.copy(problem = e.message ?: "The region's map didn't load.", loading = false)
        }
    }

    // The overlay list and the jump ships, once.
    LaunchedEffect(data != null, tries) {
        if (data == null) return@LaunchedEffect
        try {
            val bridge = c.plan.ready() ?: return@LaunchedEffect
            if (overlays.isEmpty()) overlays = OverlayInfo.parseAll(bridge.call("map.overlays"))
            if (ships.isEmpty()) ships = EchelonJson.decodeFromJsonElement(ListSerializer(JumpShip.serializer()), bridge.call("map.jumpShips"))
        } catch (e: CancellationException) { throw e } catch (_: Exception) { /* the map works without overlays */ }
    }
    // While the map is on screen: ensure() reads ESI only when its copy is stale (10 minutes, 1 after a failure),
    // so asking each minute is cheap. A failed read doesn't end the loop; the legend names the feed that failed.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(data != null, lifecycle) {
        if (data == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try { live = c.mapLive.ensure() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                delay(60_000)
            }
        }
    }

    // The overlay over this region, again when the feeds or the owners' names arrive. Owner names are looked up after.
    val ownerIds = frame?.owner?.values?.toSet().orEmpty()
    val ownerNames = remember(names, ownerIds) { names.filterKeys { it in ownerIds } }
    LaunchedEffect(overlay, region, live, ownerNames, data) {
        if (region == null || data == null) return@LaunchedEffect
        if (overlay == MapOverlays.SECURITY) { frame = OverlayFrame(); frameRegion = region; return@LaunchedEffect }
        try {
            val bridge = c.plan.ready() ?: return@LaunchedEffect
            val f = OverlayFrame.parse(bridge.call("map.overlay", buildJsonObject {
                put("overlay", overlay); put("region", region); put("now", System.currentTimeMillis())
                putJsonObject("names") { ownerNames.forEach { (id, n) -> put(id.toString(), JsonPrimitive(n)) } }
            }))
            frame = f; frameRegion = region
            val missing = f.owner.values.toSet() - ownerNames.keys
            if (missing.isNotEmpty()) c.eveNames.resolve(missing)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { frame = null }
    }

    // The List view's rows, again when the sort, the region or the live feeds change. Only while the list is shown.
    LaunchedEffect(view, region, listSort, listDir, live, data, tries) {
        if (view != MapView.LIST || region == null || data == null) return@LaunchedEffect
        listFailed = null
        try {
            val bridge = c.plan.ready() ?: return@LaunchedEffect
            listRows = region to MapListRow.parseAll(EchelonJson.parseToJsonElement(bridge.callRaw("map.list", MapListSort.args(region, listSort, listDir))))
            listFailed = null
        } catch (e: CancellationException) { throw e } catch (_: Exception) { listFailed = region }
    }

    // The 3D view's positions, once per region. Only while the 3D view is shown.
    LaunchedEffect(view, region, data, tries) {
        if (view != MapView.THREE_D || region == null || data == null) return@LaunchedEffect
        if (positions?.first == region) return@LaunchedEffect
        positionsFailed = null
        try {
            val bridge = c.plan.ready() ?: return@LaunchedEffect
            positions = region to Placed.parseAll(bridge.call("map.positions", buildJsonObject { put("region", region) }))
            positionsFailed = null
        } catch (e: CancellationException) { throw e } catch (_: Exception) { positionsFailed = region }
    }

    val selected = place?.selected
    LaunchedEffect(jump, selected, data) {
        val ship = jump
        if (ship == null || selected == null || data == null) { range = emptyList(); return@LaunchedEffect }
        try {
            val bridge = c.plan.ready() ?: return@LaunchedEffect
            range = EchelonJson.decodeFromJsonElement(ListSerializer(RangeHit.serializer()), bridge.call("map.range", buildJsonObject { put("from", selected); put("ship", ship) }))
        } catch (e: CancellationException) { throw e } catch (_: Exception) { range = emptyList() }
    }
    LaunchedEffect(selected, here, data, live) {
        if (selected == null) { ui = ui.copy(panel = null); return@LaunchedEffect }
        try {
            val bridge = c.plan.ready() ?: return@LaunchedEffect
            val panel = EchelonJson.decodeFromJsonElement(SystemPanel.serializer(), bridge.call("map.panel", buildJsonObject {
                put("system", selected); here?.let { put("here", it) }
            }))
            ui = ui.copy(panel = panel.takeIf { it.error == null })
            listOfNotNull(panel.live?.sov, panel.live?.fw?.occupier).filter { it !in c.eveNames.names.value }.takeIf { it.isNotEmpty() }?.let { c.eveNames.resolve(it) }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            ui = ui.copy(panel = null)
        }
    }

    val hits = remember(ui.query, systems, regionNames) { MapSearch.find(ui.query, systems.values, regionNames) }
    fun go(region: Long, sel: Long?) {
        place = MapPlace(region, sel)
        ui = ui.copy(query = "", focus = ui.focus + if (sel != null) 1 else 0, map = if (region == ui.map?.region) ui.map else null)
    }
    val shown = ui.copy(systems = systems, regionNames = regionNames, selected = selected, here = here, hits = hits,
        overlays = overlays, overlay = overlay, frame = frame?.takeIf { it.overlay == overlay && frameRegion == region }, ships = ships, jump = jump, range = range, names = names, live = live,
        view = view, list = listRows?.takeIf { it.first == region }?.second, listSort = listSort, listDir = listDir,
        listFailed = listFailed != null && listFailed == region,
        positions = positions?.takeIf { it.first == region }?.second,
        positionsFailed = positionsFailed != null && positionsFailed == region)
    StarMapScreen(shown, StarMapActions(
        select = { id -> place = place?.copy(selected = id) },
        openRegion = { r, s -> go(r, s) },
        query = { q -> ui = ui.copy(query = q) },
        pick = { h -> if (h.isRegion) go(h.region, null) else go(h.region, h.id) },
        locate = here?.let { h -> { systems[h]?.let { go(it.region, h) } } },
        retry = { tries++ },
        overlay = { overlay = it },
        jump = { jump = it },
        view = { view = it },
        sort = { key -> val (s, d) = MapListSort.tap(listRows?.second.orEmpty(), listSort, listDir, key); listSort = s; listDir = d },
        open = { id -> view = MapView.MAP; region?.let { go(it, id) } },
    ))
}
