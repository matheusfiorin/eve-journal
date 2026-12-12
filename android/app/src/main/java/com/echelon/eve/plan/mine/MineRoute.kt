package com.echelon.eve.plan.mine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.Ship
import com.echelon.eve.core.model.Skills
import com.echelon.eve.core.model.WingPilot
import com.echelon.eve.fly.fly
import com.echelon.eve.fly.timers.Fullerite
import com.echelon.eve.fly.timers.GasSleepers
import com.echelon.eve.fly.timers.MiningProfile
import com.echelon.eve.fly.timers.TimerDraft
import com.echelon.eve.fly.timers.TimerKind
import com.echelon.eve.fly.cockpit.CockpitControl
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.plan.PlanEngine
import com.echelon.eve.plan.explore.EveScout
import com.echelon.eve.plan.PlanJson
import com.echelon.eve.plan.locationOf
import com.echelon.eve.plan.plan
import com.echelon.eve.plan.sendWaypoints
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.format.plural
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A pilot as mine.plan reads them: skills, location, current ship and the 30-day mining ledger (own or shared), and the
 * fitted ship's mining profile from its real fit ([fit], from Fly → Timers' MiningCalc) when one could be worked out.
 */
internal fun minerJson(p: Pilot, state: PilotState?, wing: WingPilot?, fit: MiningProfile? = null, estimated: Boolean = false): JsonObject = buildJsonObject {
    put("name", p.displayName)
    val skills: Skills? = state?.private?.skills ?: state?.public?.skills ?: wing?.skills
    skills?.let { put("skills", PlanJson.encodeToJsonElement(Skills.serializer(), it)) }
    locationOf(state, wing)?.solarSystemId?.let { put("location", it) }
    val ship = state?.private?.op("ship")?.value?.let { runCatching { EchelonJson.decodeFromJsonElement(Ship.serializer(), it) }.getOrNull() } ?: wing?.ship
    ship?.let { put("ship", it.shipTypeId) }
    val own = state?.private?.op("mining")
    when {
        own != null -> put("ledger", buildJsonObject { own.permission?.let { put("permission", it) }; put("value", own.value ?: JsonNull) })
        wing?.mining != null -> put("ledger", buildJsonObject { put("permission", true); put("value", wing.mining) })
    }
    fit?.takeIf { it.perMinute > 0 && it.holdM3 > 0 }?.let {
        put("fit", buildJsonObject { put("kind", it.kind.name.lowercase()); put("ship", it.shipName); put("summary", it.summary); put("perMinute", it.perMinute); put("hold", it.holdM3); if (estimated) put("estimated", true) })
    }
}

suspend fun AppContainer.minePlan(pilot: Pilot, s: MineSettings): MineResult? {
    val bridge = plan.ready() ?: return null
    val args = buildJsonObject {
        put("from", s.from); put("maxJumps", s.maxJumps); put("lowsec", s.lowsec); s.ship?.let { put("ship", it) }
        // The fit's mining profile, read fresh each time (the ship may have changed; dogma is cached on disk): the wormhole gas card times the real fit.
        // With no gas module fitted on a gas hull, the hull with scoops, marked as an estimate (not another ship).
        val mining = fly.mining.load(pilot)
        val fit = mining.profile ?: mining.estimate
        val state = pilots.state(pilot)
        put("me", minerJson(pilot, state, wing.of(pilot), fit, estimated = mining.profile == null && fit != null))
        // EVE-Scout's Thera connections, only when the wormhole gas card shows (J-space or a gas fit): the haul from Thera
        // to Jita. Without an answer the card says the haul is not known rather than picking a market.
        val here = locationOf(state, wing.of(pilot))?.solarSystemId
        if ((here != null && here in 31_000_000L..31_999_999L) || (fit?.kind == com.echelon.eve.fly.timers.Harvest.Gas && fit.perMinute > 0 && fit.holdM3 > 0)) {
            runCatching { EchelonJson.parseToJsonElement(EveScout.signatures(this@minePlan)) }
                .onSuccess { if (it is kotlinx.serialization.json.JsonArray) put("signatures", it) }
                .onFailure { if (it is kotlin.coroutines.cancellation.CancellationException) throw it }
        }
        val mate = pilot.wingmate
        val mateState = pilots.state(mate)
        if (mateState.private != null || mateState.public != null || wing.of(mate) != null) put("mate", minerJson(mate, mateState, wing.of(mate)))
    }
    return EchelonJson.decodeFromJsonElement(MineResult.serializer(), bridge.call("mine.plan", args))
}

/**
 * The Mine's From choices: where the pilot is first, a wormhole included (by [name], or "Thera", or "Wormhole" until its
 * J-code loads), then the trade hubs.
 */
internal fun mineStarts(here: Long?, name: String?): List<Pair<Long, String>> {
    val label = when {
        here == null -> null
        name != null -> name
        here == THERA -> "Thera"
        GasSleepers.isJSpace(here) -> "Wormhole"
        else -> null
    }
    return listOfNotNull(if (here != null && label != null) here to "$label · here" else null) + PlanEngine.HUBS.filter { it.first != here }
}

private const val THERA = 31_000_005L

@Composable
fun MineRoute(ctx: ScreenContext) {
    val c = LocalAppContainer.current
    val pilot = ctx.pilot
    if (pilot == null || c == null) { EmptyState("Choose who is flying at the top of the screen.", title = "No pilot flying", icon = EchelonIcons.Search); return }
    val market by c.market.state.collectAsStateWithLifecycle()
    val pilots by c.pilots.pilots.collectAsStateWithLifecycle()
    val wing by c.wing.wing.collectAsStateWithLifecycle()
    val here = locationOf(c.pilots.state(pilot), c.wing.of(pilot))?.solarSystemId
    // J-space isn't on the map, so a wormhole's name (a J-code) comes from ESI's names.
    val names by c.eveNames.names.collectAsStateWithLifecycle()
    LaunchedEffect(here) { if (here != null && GasSleepers.isJSpace(here)) c.eveNames.resolve(listOf(here)) }
    val starts = remember(here, market.data, names) { mineStarts(here, here?.let { market.data?.systems?.get(it)?.name ?: names[it] }) }
    var settings by remember(pilot) { mutableStateOf(MineSettings(from = starts.first().first)) }
    // After a move (into Thera, out to a hub), or once the map names where they are, the start follows the pilot, unless
    // they had picked another start by hand. Range, low-sec and ship stay as they set them.
    var home by remember(pilot) { mutableStateOf(starts.first().first) }
    val newHome = starts.first().first
    LaunchedEffect(pilot, newHome) { if (newHome != home) { if (settings.from == home) settings = settings.copy(from = newHome); home = newHome } }
    var result by remember(pilot) { mutableStateOf<MineResult?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<Long?>(null) }
    var sent by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pilot, settings, market.data, pilots, wing, tries) {
        problem = c.plan.notReady(market.data, market.universeJson)
        if (problem != null) return@LaunchedEffect
        runCatching { c.minePlan(pilot, settings) }.onSuccess { result = it; problem = if (it == null) "The map is still loading." else null }.onFailure { if (it is kotlin.coroutines.cancellation.CancellationException) throw it; problem = it.message ?: "The planner failed." }
    }
    MineScreen(MineUi(pilot, settings, starts, result, problem, open, c.sessions.has(pilot.id), sent), MineActions(
        settings = { settings = it; sent = null },
        open = { open = it },
        sendTo = { id -> scope.launch { sent = "Sending…"; sent = c.sendWaypoints(pilot, listOf(id)).fold({ "Autopilot set: ${plural(it, "waypoint")}." }, { it.message ?: "EVE did not take the route." }) } },
        retry = { tries++ },
        // A shared Sleeper timer (the wingmate sees it too, as from the cockpit) carrying the site's lead gas and the
        // planner's Sleeper time. A gas timer already counting is kept, so a second tap never starts a second alarm.
        sleeper = { gas, minutes ->
            val store = c.fly.timers
            val fullerite = gas?.let { g -> Fullerite.entries.firstOrNull { it.title == g } }
            val running = CockpitControl.gasTimer(store.timers.value.values, pilot, System.currentTimeMillis())
            sent = if (running != null) {
                fullerite?.let { store.setGas(running.id, it) }
                "Your gas timer is already running${fullerite?.let { ", now with ${it.short}" } ?: ""}. Stop it in Fly → Timers to start again."
            } else {
                store.start(pilot, TimerDraft(TimerKind.Sleeper, (minutes * 60_000).toLong(), shared = true, system = store.here(pilot), warnings = listOf(GasSleepers.WARN_MS), gas = fullerite))
                "Sleeper timer started${fullerite?.let { " with ${it.short}" } ?: ""}. It is in Fly → Timers."
            }
        },
    ))
}
