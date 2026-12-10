package com.echelon.eve.fly.fitting

import com.echelon.eve.AppContainer
import com.echelon.eve.core.js.PlannerBridge
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.WeakHashMap

/*
 * The fitting simulator's engine as the app sees it: the web's dogma.js and fitstats.js running in the planner bridge
 * (android/js/planners.js, `fitting.*`), fed with the dogma pack DogmaPackLoader reads from public ESI. The bridge keeps
 * what it was sent, so a fit only sends the types the engine has not seen. Every skill counts at level V unless a fit
 * names its own levels. Plain data in, plain data out: FittingEngineTest runs it on the JVM.
 */

/** A module as fitted: its rack (from its type when left out), state (offline, online, active, overload) and charge. */
@Serializable data class FitModule(val type: Long, val slot: String? = null, val state: String? = null, val charge: Long? = null)
@Serializable data class FitDrone(val type: Long, val qty: Int = 1, val active: Boolean = true)
/** A fit for the engine. [skills] null means every skill at V. */
@Serializable data class FitSpec(
    val ship: Long? = null,
    val modules: List<FitModule> = emptyList(),
    val drones: List<FitDrone> = emptyList(),
    val implants: List<Long> = emptyList(),
    val skills: Map<Long, Int>? = null,
) {
    /** Every type the engine needs to know for this fit. */
    fun typeIds(): Set<Long> = buildSet {
        ship?.let(::add)
        modules.forEach { add(it.type); it.charge?.let(::add) }
        drones.forEach { add(it.type) }
        addAll(implants)
    }
}

// ---- what fitstats.stats answers ------------------------------------------------------------------------------------

@Serializable data class Use(val used: Double = 0.0, val total: Double = 0.0) { val over: Boolean get() = used > total + 1e-9 }
@Serializable data class Slots(val high: Use = Use(), val mid: Use = Use(), val low: Use = Use(), val rig: Use = Use(), val sub: Use = Use(), val turret: Use = Use(), val launcher: Use = Use())
@Serializable data class Resources(val cpu: Use = Use(), val power: Use = Use(), val calibration: Use = Use(), val bandwidth: Use = Use(), val droneBay: Use = Use())
/** One value per damage type, EVE's order: EM, thermal, kinetic, explosive. */
@Serializable data class ByDamage(val em: Double = 0.0, val therm: Double = 0.0, val kin: Double = 0.0, val exp: Double = 0.0) {
    val total: Double get() = em + therm + kin + exp
}
/** A tank layer; [ehp] is null when the layer takes no damage at all (every resist at 100%). */
@Serializable data class Layer(val hp: Double = 0.0, val resist: ByDamage = ByDamage(), val ehp: Double? = null)
@Serializable data class Rate(val hp: Double = 0.0, val ehp: Double = 0.0)
@Serializable data class Repairs(val shield: Rate = Rate(), val armor: Rate = Rate(), val hull: Rate = Rate())
@Serializable data class Tank(
    val shield: Layer = Layer(), val armor: Layer = Layer(), val hull: Layer = Layer(),
    val ehp: Double? = null, val hp: Double = 0.0, val repair: Repairs = Repairs(), val passiveShield: Rate = Rate(),
)
@Serializable data class WeaponGroup(val count: Int = 0, val dps: Double = 0.0, val volley: Double = 0.0)
@Serializable data class Damage(
    val turrets: WeaponGroup = WeaponGroup(), val missiles: WeaponGroup = WeaponGroup(), val drones: WeaponGroup = WeaponGroup(),
    val dps: Double = 0.0, val volley: Double = 0.0, val split: ByDamage = ByDamage(),
)
/** The capacitor: stable at [stableAt] (0–1) of [capacity], or empty after [lasts] seconds. [recharge] is in seconds. */
@Serializable data class Capacitor(
    val capacity: Double = 0.0, val recharge: Double = 0.0, val peak: Double = 0.0, val use: Double = 0.0, val delta: Double = 0.0,
    val stable: Boolean = true, val stableAt: Double = 1.0, val lasts: Double? = null,
)
/** Speed in m/s, mass in kg, align in seconds, signature in m, warp in AU/s. */
@Serializable data class Navigation(val speed: Double = 0.0, val mass: Double = 0.0, val agility: Double = 0.0, val align: Double = 0.0, val sig: Double = 0.0, val warp: Double = 0.0)
@Serializable data class Sensor(val kind: String? = null, val strength: Double = 0.0)
@Serializable data class Targeting(val range: Double = 0.0, val scanRes: Double = 0.0, val maxTargets: Double = 0.0, val sensor: Sensor = Sensor())
@Serializable data class TypeRef(val type: Long, val name: String)
@Serializable data class ModuleStats(
    val index: Int = 0, val type: Long, val name: String, val slot: String? = null, val state: String = "online", val charge: TypeRef? = null,
    val cpu: Double = 0.0, val power: Double = 0.0, val capPerSecond: Double = 0.0, val canActivate: Boolean = false, val canOverload: Boolean = false,
)
@Serializable data class DroneStats(val type: Long, val name: String, val qty: Int = 0, val active: Boolean = true, val flying: Int = 0)
@Serializable data class FitStats(
    val ship: TypeRef? = null,
    val slots: Slots = Slots(),
    val resources: Resources = Resources(),
    val tank: Tank = Tank(),
    val damage: Damage = Damage(),
    val capacitor: Capacitor = Capacitor(),
    val navigation: Navigation = Navigation(),
    val targeting: Targeting = Targeting(),
    val modules: List<ModuleStats> = emptyList(),
    val drones: List<DroneStats> = emptyList(),
    /** Plain sentences: "CPU over by 12", "Too many turret hardpoints used". */
    val problems: List<String> = emptyList(),
    /** Types the engine could not read; their modules are left out of the numbers. */
    val missing: List<Long> = emptyList(),
)

/** Where a type goes when picked: its rack, the state it starts in, whether it can overheat. */
@Serializable data class Placement(val slot: String, val state: String, val canOverload: Boolean = false)

// ---- EFT import -----------------------------------------------------------------------------------------------------

@Serializable data class EftModule(val name: String, val charge: String? = null, val offline: Boolean = false, val slotGroup: Int = 0)
@Serializable data class EftStack(val name: String, val qty: Int = 1)
@Serializable data class EftProblem(val line: Int = 0, val text: String = "", val reason: String = "")
@Serializable data class ParsedEft(
    val ship: String, val title: String, val modules: List<EftModule> = emptyList(), val drones: List<EftStack> = emptyList(),
    val cargo: List<EftStack> = emptyList(), val problems: List<EftProblem> = emptyList(), val names: List<String> = emptyList(),
)
@Serializable data class FitCargo(val type: Long, val qty: Int = 1)
@Serializable private data class FromEft(val fit: FitSpec, val cargo: List<FitCargo> = emptyList(), val unknown: List<String> = emptyList())

/** An EFT text read into a fit. [unknown] names were not found (misspelt, or not in EVE); [problems] are lines it could not read. */
data class ImportedFit(val title: String, val fit: FitSpec, val cargo: List<FitCargo>, val unknown: List<String>, val problems: List<EftProblem>)

sealed interface EftResult {
    data class Read(val fit: ImportedFit) : EftResult
    /** The text has no "[Ship, title]" line. */
    data object NotEft : EftResult
    /** The ship's name is not a ship EVE knows. */
    data class UnknownShip(val name: String) : EftResult
    /** EVE's data could not be read (offline, or ESI down). */
    data object Offline : EftResult
}

class FittingEngine(
    private val bridge: PlannerBridge,
    private val packOf: suspend (Collection<Long>) -> JsonObject?,
    private val idsOf: suspend (Collection<String>) -> Map<String, Long>,
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }
    private val mutex = Mutex()

    /** Sends the engine the data a set of types needs, when it lacks any of them. False when the data could not be read. */
    suspend fun prepare(typeIds: Collection<Long>): Boolean = mutex.withLock {
        val ask = buildJsonObject { put("types", JsonArray(typeIds.map { JsonPrimitive(it) })) }
        val lacking = bridge.call("fitting.has", ask).jsonArray.mapNotNull { it.jsonPrimitive.longOrNull }
        if (lacking.isEmpty() && loaded) return@withLock true
        val pack = packOf(typeIds) ?: return@withLock false
        bridge.call("fitting.load", buildJsonObject { put("pack", pack) })
        loaded = true
        true
    }
    private var loaded = false

    /** The fit's numbers, or null when EVE's data could not be read. */
    suspend fun stats(fit: FitSpec, profile: ByDamage? = null): FitStats? {
        if (!prepare(fit.typeIds())) return null
        val args = buildJsonObject {
            put("fit", json.encodeToJsonElement(fit))
            profile?.let { put("profile", json.encodeToJsonElement(it)) }
        }
        return json.decodeFromString<FitStats>(bridge.callRaw("fitting.stats", args.toString()))
    }

    /** Where each type would be fitted (null for types that are not modules: charges, drones). */
    suspend fun place(typeIds: Collection<Long>): Map<Long, Placement?> {
        if (!prepare(typeIds)) return emptyMap()
        val out = bridge.callRaw("fitting.place", buildJsonObject { put("types", JsonArray(typeIds.map { JsonPrimitive(it) })) }.toString())
        return json.decodeFromString<Map<String, Placement?>>(out).mapKeys { it.key.toLong() }
    }

    /**
     * Whether [module] takes [charge]: the charge's group is one the module lists and, for a sized module, its size
     * matches (dogma.canLoad). False too when EVE's data for either could not be read.
     */
    suspend fun canLoad(module: Long, charge: Long): Boolean {
        if (!prepare(listOf(module, charge))) return false
        return bridge.callRaw("fitting.canLoad", buildJsonObject { put("module", module); put("charge", charge) }.toString()) == "true"
    }

    /**
     * The fit as EFT text ("[Ship, title]", lows, mids, highs, rigs, subsystems, drones), written by the web's fit.eft from
     * the numbers worked out for it, so the names are the engine's; null without a hull. An offline module gets EFT's
     * " /OFFLINE"; EFT has no word for the other states. Cargo is not part of a FitSpec and items the engine couldn't read
     * are not in its numbers, so neither is written.
     */
    suspend fun eft(stats: FitStats, title: String? = null): String? {
        val args = eftArgs(stats, title) ?: return null
        return bridge.call("fit.eft", args).jsonPrimitive.content
    }

    /** Reads an EFT text (EVE's or pyfa's "copy to clipboard"): names are looked up in EVE, slots come from each item's data. */
    suspend fun importEft(text: String): EftResult {
        val parsedText = bridge.callRaw("fitting.parseEft", buildJsonObject { put("text", text) }.toString())
        if (parsedText == "null") return EftResult.NotEft
        val parsed = json.decodeFromString<ParsedEft>(parsedText)
        // The loader answers an empty map when ESI cannot be reached, so "nothing found at all" reads as offline.
        val ids = runCatching { idsOf(parsed.names) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return EftResult.Offline
        val ship = ids.entries.firstOrNull { it.key.equals(parsed.ship, ignoreCase = true) }?.value ?: return EftResult.UnknownShip(parsed.ship)
        if (!prepare(ids.values.toSet() + ship)) return EftResult.Offline
        val args = buildJsonObject {
            put("parsed", json.parseToJsonElement(parsedText))
            put("ids", JsonObject(ids.entries.associate { (name, id) -> name to JsonPrimitive(id) } + ids.entries.associate { (name, id) -> name.lowercase() to JsonPrimitive(id) }))
        }
        val read = json.decodeFromString<FromEft>(bridge.callRaw("fitting.fromEft", args.toString()))
        if (read.fit.ship == null) return EftResult.UnknownShip(parsed.ship)
        return EftResult.Read(ImportedFit(parsed.title, read.fit, read.cargo, read.unknown, parsed.problems))
    }
}

private val FLAGS = mapOf("high" to "HiSlot", "mid" to "MedSlot", "low" to "LoSlot", "rig" to "RigSlot", "sub" to "SubSystemSlot")

/**
 * fit.eft's input for a fit's numbers: the item rows a ship's contents come in ([type, location flag, quantity]), a
 * loaded charge on its module's flag, with the names, the charge types and the flags of offline modules. Modules in no
 * known rack are left out, since EFT places a module by its block. Null without a hull.
 */
fun eftArgs(stats: FitStats, title: String? = null): JsonObject? {
    val ship = stats.ship ?: return null
    val names = mutableMapOf(ship.type to ship.name)
    val charges = mutableSetOf<Long>()
    val offline = mutableListOf<String>()
    val rows = buildList {
        stats.modules.filter { it.slot in FLAGS }.groupBy { it.slot }.forEach { (slot, list) ->
            list.sortedBy { it.index }.forEachIndexed { n, m ->
                val flag = "${FLAGS.getValue(slot!!)}$n"
                add(listOf(JsonPrimitive(m.type), JsonPrimitive(flag), JsonPrimitive(1))); names[m.type] = m.name
                if (m.state == "offline") offline += flag
                m.charge?.let { ch -> add(listOf(JsonPrimitive(ch.type), JsonPrimitive(flag), JsonPrimitive(1))); names[ch.type] = ch.name; charges += ch.type }
            }
        }
        stats.drones.filter { it.qty > 0 }.forEach { d -> add(listOf(JsonPrimitive(d.type), JsonPrimitive("DroneBay"), JsonPrimitive(d.qty))); names[d.type] = d.name }
    }
    return buildJsonObject {
        put("ship", ship.type)
        title?.takeIf { it.isNotBlank() }?.let { put("title", it) }
        put("items", JsonArray(rows.map(::JsonArray)))
        put("charges", JsonArray(charges.map { JsonPrimitive(it) }))
        put("offline", JsonArray(offline.map { JsonPrimitive(it) }))
        put("names", JsonObject(names.entries.associate { (id, n) -> id.toString() to JsonPrimitive(n) }))
    }
}

private val engines = WeakHashMap<AppContainer, FittingEngine>()

/** One engine per app, over the shared planner bridge and dogma pack loader. */
val AppContainer.fittingEngine: FittingEngine get() = synchronized(engines) {
    engines.getOrPut(this) { dogmaPackLoader.let { loader -> FittingEngine(planners, loader::pack, loader::idsByName) } }
}
