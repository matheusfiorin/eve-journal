package com.echelon.eve.plan.nextup

import com.echelon.eve.AppContainer
import com.echelon.eve.core.data.MarketRepository
import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.IndustryJob
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.SkillQueueItem
import com.echelon.eve.core.model.WingPilot
import com.echelon.eve.core.nextup.NextUpMarket
import com.echelon.eve.core.nextup.NextUpState
import com.echelon.eve.core.nextup.nextUp
import com.echelon.eve.plan.PlanJson
import com.echelon.eve.plan.crew.CrewLoader
import com.echelon.eve.plan.goals.goals
import com.echelon.eve.plan.plan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.coroutines.cancellation.CancellationException

// Next up's inputs, as the website's Bridge gathers them (ui/screens/bridge.js nextUp): the flying pilot's queue, every
// pilot's industry jobs, the saved Haul plan's stops, the wing's goals, and the market picks and wing readiness that
// crew.plan already works out (CrewData.nextUp). nextup.steps (android/js/plan/nextup.js) builds the rows.

/** A pilot's key as the website's capabilities() names them (bridge.js keyOf): the lower-case name. */
internal fun nextUpKey(p: Pilot): String = p.displayName.lowercase()

/**
 * What nextup.steps should know of [state]'s pilot. The queue: their own snapshot's, else the public sheet's, null
 * when neither is known (then no training row). The jobs: their own snapshot's when the scope allows, else what they
 * share with the wing, null when neither (a wingmate who doesn't share simply adds no jobs).
 */
internal fun nextUpPilot(state: PilotState, wing: WingPilot?): NextUpPilot {
    val own = state.private
    val queue: List<SkillQueueItem>? = if (own != null) own.queue.ifEmpty { state.public?.queue.orEmpty() } else state.public?.queue
    val jobs = own?.op("jobs")?.takeIf { it.permission != false && it.hasValue }?.value as? JsonArray
        ?: wing?.jobs?.let { PlanJson.encodeToJsonElement(ListSerializer(IndustryJob.serializer()), it) as JsonArray }
    return NextUpPilot(nextUpKey(state.pilot), state.pilot.displayName,
        queue = queue?.let { PlanJson.encodeToJsonElement(ListSerializer(SkillQueueItem.serializer()), it) as JsonArray }, jobs = jobs)
}

/** The flying pilot can have a list: their own snapshot is on this phone, or they share with the wing. */
internal fun nextUpConnected(state: PilotState, wing: WingPilot?): Boolean = state.private != null || wing != null

/** Whether the missing picks are coming: the market loaded, failed with nothing to show, or is still on its way. */
internal fun nextUpMarket(state: MarketRepository.State): NextUpMarket = when {
    state.data != null -> NextUpMarket.Ready
    state.problem != null && !state.loading -> NextUpMarket.Failed
    else -> NextUpMarket.Loading
}

/** The product types of [pilots]' jobs, for the "Hobgoblin I job finishes soon" row. */
internal fun jobProducts(pilots: List<NextUpPilot>): Set<Long> = pilots.flatMap { p ->
    p.jobs.orEmpty().mapNotNull { j -> ((j as? JsonObject)?.get("product_type_id") as? JsonPrimitive)?.longOrNull }
}.toSet()

/**
 * Builds Next up for the flying pilot. The rows without the market (queue, jobs, haul, goals) come whatever else fails;
 * the market picks and the training row come with crew.plan's answer, when it has them.
 */
class NextUpLoader(private val c: AppContainer, private val clock: () -> Long = System::currentTimeMillis) {
    suspend fun load(me: Pilot?): NextUpState = withContext(Dispatchers.Default) {
        val market = nextUpMarket(c.market.state.value)
        if (me == null) return@withContext NextUpState(market = market, connected = false, loaded = true)
        val mine = c.pilots.state(me)
        if (!nextUpConnected(mine, c.wing.of(me))) return@withContext NextUpState(market = market, connected = false, pilot = me.displayName, loaded = true)
        val pilots = Pilot.entries.map { p -> nextUpPilot(c.pilots.state(p), c.wing.of(p)) }
        // Each lookup that fails only drops its rows: no picks, no haul, no goal.
        val crew = quietly { CrewLoader(c).load(me).nextUp }
        val haul = quietly { c.plan.haul.read(me).stops }.orEmpty()
        val goals = quietly { c.goals.goals.value }.orEmpty().map { it.record }
        val products = jobProducts(pilots)
        quietly { c.eveNames.resolve(products) }
        val up = c.planners.nextUp(nextUpKey(me), pilots, clock(), haulStops = haul, goals = JsonArray(goals),
            names = c.eveNames.names.value.filterKeys { it in products },
            opportunities = crew?.get("opportunities") as? JsonObject, caps = crew?.get("caps") as? JsonArray)
        NextUpState(up.steps, up.pricing, market, connected = true, pilot = me.displayName, loaded = true)
    }

    private suspend fun <T> quietly(work: suspend () -> T): T? = try { work() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}

/**
 * Plan fills the app's Next up (core.nextup.NextUpBoard): again whenever the flying pilot, either pilot's data, the
 * wing, the market or the goals change, and on every pull-to-refresh. The board only runs it while a screen shows it.
 */
fun startNextUp(c: AppContainer) {
    val board = c.nextUp
    board.install { NextUpLoader(c).load(c.selectedPilot.value) }
    c.scope.launch { combine(c.selectedPilot, c.pilots.pilots, c.wing.wing, c.market.state, c.goals.goals) { _, _, _, _, _ -> Unit }.collect { board.refresh() } }
    c.sync.addRefresher { board.refresh() }
}
