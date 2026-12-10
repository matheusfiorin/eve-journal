package com.echelon.eve.plan.planets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * Plan › Planets: reads both pilots' colonies from what the app already synced (PlanetsLoader) and rebuilds when a sync
 * or the wing changes. [ScreenContext.arg] is a planet id from the extractor alert (Plan/planets/<id>): that colony
 * starts open and scrolls into view.
 */
@Composable
fun PlanetsRoute(ctx: ScreenContext) {
    val c = LocalAppContainer.current
    val focus = ctx.arg?.toLongOrNull()
    var ui by remember { mutableStateOf(PlanetsUi(focus = focus)) }
    if (c == null) { PlanetsScreen(ui, PlanetsNames(), PlanetsActions()); return }
    val pilots by c.pilots.pilots.collectAsStateWithLifecycle()
    val wing by c.wing.wing.collectAsStateWithLifecycle()
    val market by c.market.state.collectAsStateWithLifecycle()
    val types by c.eveNames.names.collectAsStateWithLifecycle()
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(pilots, wing, tries) {
        runCatching { PlanetsLoader(c).load() }
            .onSuccess { ui = ui.copy(data = it, problem = null) }
            .onFailure { if (it is CancellationException) throw it; ui = ui.copy(problem = it.message ?: "The colonies could not be read.") }
    }
    val systems = remember(market.data) { market.data?.systems?.mapValues { (_, s) -> s.name to s.sec }.orEmpty() }
    PlanetsScreen(ui, PlanetsNames(systems, types), PlanetsActions(
        query = { ui = ui.copy(query = it) },
        attention = { ui = ui.copy(attentionOnly = it) },
        toggle = { id, open -> ui = ui.copy(toggled = ui.toggled + (id to open)) },
        retry = { ui = ui.copy(problem = null); tries++ },
    ))
}
