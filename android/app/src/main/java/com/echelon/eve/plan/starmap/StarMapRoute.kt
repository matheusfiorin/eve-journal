package com.echelon.eve.plan.starmap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.plan.locationOf
import com.echelon.eve.plan.plan
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EmptyState
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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

    val selected = place?.selected
    LaunchedEffect(selected, here, data) {
        if (selected == null) { ui = ui.copy(panel = null); return@LaunchedEffect }
        try {
            val bridge = c.plan.ready() ?: return@LaunchedEffect
            val panel = EchelonJson.decodeFromJsonElement(SystemPanel.serializer(), bridge.call("map.panel", buildJsonObject {
                put("system", selected); here?.let { put("here", it) }
            }))
            ui = ui.copy(panel = panel.takeIf { it.error == null })
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            ui = ui.copy(panel = null)
        }
    }

    val hits = remember(ui.query, systems, regionNames) { MapSearch.find(ui.query, systems.values, regionNames) }
    fun go(region: Long, sel: Long?) {
        place = MapPlace(region, sel)
        ui = ui.copy(query = "", focus = ui.focus + if (sel != null) 1 else 0, map = if (region == ui.map?.region) ui.map else null)
    }
    val shown = ui.copy(systems = systems, regionNames = regionNames, selected = selected, here = here, hits = hits)
    StarMapScreen(shown, StarMapActions(
        select = { id -> place = place?.copy(selected = id) },
        openRegion = { r, s -> go(r, s) },
        query = { q -> ui = ui.copy(query = q) },
        pick = { h -> if (h.isRegion) go(h.region, null) else go(h.region, h.id) },
        locate = here?.let { h -> { systems[h]?.let { go(it.region, h) } } },
        retry = { tries++ },
    ))
}
