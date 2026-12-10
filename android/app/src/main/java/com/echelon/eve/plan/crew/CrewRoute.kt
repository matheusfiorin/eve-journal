package com.echelon.eve.plan.crew

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EmptyState
import kotlin.coroutines.cancellation.CancellationException

/**
 * Plan › Crew wired to the app: both pilots' data (CrewLoader) through crew.plan, again whenever the pilots, the wing
 * summary or the market change. Not registered in navigation yet; a later change adds its SubScreen (key "crew").
 */
@Composable
fun CrewRoute(ctx: ScreenContext) {
    val c = LocalAppContainer.current
    if (c == null) { EmptyState("The crew map needs the app's data.", title = "Crew", icon = EchelonIcons.Wing); return }
    val market by c.market.state.collectAsStateWithLifecycle()
    val pilots by c.pilots.pilots.collectAsStateWithLifecycle()
    val wing by c.wing.wing.collectAsStateWithLifecycle()
    val wingProblem by c.wing.problem.collectAsStateWithLifecycle()
    val names by c.eveNames.names.collectAsStateWithLifecycle()
    val me = ctx.pilot
    var ui by remember { mutableStateOf(CrewUi(loading = true)) }
    var tries by remember { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(me, pilots, wing, market.data, tries) {
        ui = ui.copy(loading = true)
        ui = try {
            val data = CrewLoader(c).load(me)
            ui.copy(plan = data.plan, pricesMissing = data.pricesMissing, loading = false, problem = null)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // A plan already on screen stays; the failure only shows when there is nothing to show.
            ui.copy(loading = false, problem = e.message ?: "The crew map didn't load.")
        }
    }
    val plan = ui.plan
    val status = plan?.let { crewStatus(it.live, market.data?.let { d -> d.snapshot.meta?.updatedAt }, System.currentTimeMillis(), marketFailed = market.problem != null && market.data == null) }
    val outage = wingProblem ?: pilots.firstNotNullOfOrNull { it.problem }
    CrewScreen(ui.copy(names = names, me = me?.displayName, status = status, outage = outage, open = open, showAll = showAll), CrewActions(
        go = { d -> crewTarget(d)?.let { t -> open = null; ctx.open(t.destination, t.key, t.arg) } },
        select = { open = it },
        showAll = { showAll = !showAll },
        retry = { tries++ },
    ))
}
