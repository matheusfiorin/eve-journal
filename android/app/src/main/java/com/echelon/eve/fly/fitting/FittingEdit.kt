package com.echelon.eve.fly.fitting

/*
 * Edits to a fit, as plain functions on FitSpec so FittingEditTest runs them without the engine. Modules are addressed
 * by their index in FitSpec.modules (ModuleStats.index); an index out of range leaves the fit as it was, since a tap
 * on numbers worked out for an older fit must not edit some other module.
 */

/** EVE's module states, in the order a tap cycles through them. */
val MODULE_STATES = listOf("offline", "online", "active", "overload")

private fun FitSpec.edit(index: Int, f: (FitModule) -> FitModule?): FitSpec =
    if (index !in modules.indices) this else copy(modules = modules.mapIndexedNotNull { i, m -> if (i == index) f(m) else m })

fun FitSpec.withState(index: Int, state: String): FitSpec = edit(index) { it.copy(state = state) }

fun FitSpec.without(index: Int): FitSpec = edit(index) { null }

/**
 * The module at [index] swapped for [type] in the same rack. The loaded charge stays only when [loads] says the new type
 * takes it (FittingEngine.canLoad): sharing a group says nothing, artillery and autocannons share one and Tech II guns
 * take ammo Tech I ones don't. With the new type's [placement] it starts in that type's own state, as a freshly fitted
 * module does (an overheated gun swapped for a plate would otherwise ask the plate to overheat).
 */
fun FitSpec.replaced(index: Int, type: Long, placement: Placement? = null, loads: Boolean = true): FitSpec =
    edit(index) { m -> m.copy(type = type, slot = m.slot ?: placement?.slot, state = placement?.state ?: m.state, charge = m.charge.takeIf { loads }) }

fun FitSpec.withCharge(index: Int, charge: Long?): FitSpec = edit(index) { it.copy(charge = charge) }

/**
 * The states a module can take: offline and online always, active when it activates, overload when it can also overheat.
 * Rigs and subsystems only ever sit online: the engine ignores any other state for them ([slot] "rig" or "sub").
 */
fun allowedStates(canActivate: Boolean, canOverload: Boolean, slot: String? = null): List<String> =
    if (slot == "rig" || slot == "sub") listOf("online")
    else MODULE_STATES.filter { it != "active" || canActivate }.filter { it != "overload" || (canActivate && canOverload) }

/** The state after [current] in the cycle offline → online → active → overload, skipping the ones the module can't take. */
fun nextState(current: String, canActivate: Boolean, canOverload: Boolean, slot: String? = null): String {
    val allowed = allowedStates(canActivate, canOverload, slot)
    // An unknown state reads as online, the engine's default, so the next tap still moves somewhere sensible.
    val at = MODULE_STATES.indexOf(current.lowercase().let { if (it == "overheated") "overload" else it }).takeIf { it >= 0 } ?: 1
    return (1..MODULE_STATES.size).map { MODULE_STATES[(at + it) % MODULE_STATES.size] }.first { it in allowed }
}

/**
 * The state the engine gave each type that [fit] leaves without one, from the fit's numbers: what "no state" stands for
 * there. A read fit names only the states EFT does (offline); the rest start in their type's own.
 */
fun defaultStates(fit: FitSpec, stats: FitStats): Map<Long, String> = fit.modules.withIndex().filter { it.value.state == null }
    .mapNotNull { (i, m) -> stats.modules.firstOrNull { it.index == i }?.let { m.type to it.state } }.toMap()

/** Whether two fits are the same once a module without a state takes its type's default ([defaults]): set by hand to the state it had anyway is no change. */
fun FitSpec.sameAs(other: FitSpec, defaults: Map<Long, String>): Boolean {
    fun FitSpec.settled() = copy(modules = modules.map { m -> if (m.state == null) m.copy(state = defaults[m.type]) else m })
    return settled() == other.settled()
}

/** [type] fitted into a free slot, in the rack and state [placement] gives (the engine's place()). */
fun FitSpec.withModule(type: Long, placement: Placement): FitSpec = copy(modules = modules + FitModule(type, placement.slot, placement.state))

/**
 * A module picked for an empty slot. A hull holds one subsystem of each group (offensive, defensive, core, propulsion),
 * so a subsystem of [group] takes the place of the one of that group already fitted ([groups]: fitted types' groups);
 * anything else goes into a free slot.
 */
fun FitSpec.withPicked(type: Long, placement: Placement, group: Int?, groups: Map<Long, Int>): FitSpec {
    val at = if (placement.slot != "sub" || group == null) -1 else modules.indexOfFirst { groups[it.type] == group }
    return if (at < 0) withModule(type, placement) else replaced(at, type, placement, loads = false)
}

/*
 * Drones are addressed by type, not by position: the engine drops a drone it cannot read from its list, so a position in
 * the numbers can point past the fit's own list, and EFT gives one stack per type anyway. An edit folds every stack of
 * the type into the first one, and the screen shows one row per type (byType) so what it shows is what an edit changes.
 */

/** [qty] of [type] in the drone bay, where its first stack was (or at the end); 0 or less takes them out. */
fun FitSpec.withDrones(type: Long, qty: Int): FitSpec {
    val at = drones.indexOfFirst { it.type == type }
    if (qty <= 0) return if (at < 0) this else copy(drones = drones.filter { it.type != type })
    if (at < 0) return copy(drones = drones + FitDrone(type, qty))
    val first = drones[at].copy(qty = qty)
    return copy(drones = drones.mapIndexedNotNull { i, d -> if (i == at) first else d.takeIf { it.type != type } })
}

/**
 * [qty] more of [type] (fewer when negative), counted from every stack of it in the fit: picked again, a drone already in
 * the bay adds to its stack. A change is a step from the fit, not a count read off the numbers, which may lag behind it.
 */
fun FitSpec.plusDrones(type: Long, qty: Int = 1): FitSpec = withDrones(type, drones.filter { it.type == type }.sumOf { it.qty } + qty)

/** Every drone of [type] in space ([active]) or kept in the bay, as one stack. */
fun FitSpec.withDronesActive(type: Long, active: Boolean): FitSpec {
    val n = drones.filter { it.type == type }.sumOf { it.qty }
    return if (n == 0) this else withDrones(type, n).let { f -> f.copy(drones = f.drones.map { if (it.type == type) it.copy(active = active) else it }) }
}

/** The numbers' drones one row per type, as an edit sees them: the stacks' counts added up, in the place and state of the first. */
fun List<DroneStats>.byType(): List<DroneStats> = groupBy { it.type }.values.map { s -> s[0].copy(qty = s.sumOf { it.qty }, flying = s.sumOf { it.flying }) }

/** Why a picked type can't go in the empty [rack] slot that was tapped, or null when it can ([placement] null: not a module). */
fun rackNote(rack: String, placement: Placement?): String? = when {
    placement == null -> "That isn’t a module that can be fitted."
    placement.slot != rack -> "That module goes in a ${slotWord(placement.slot)}."
    else -> null
}

/** A rack's one slot in words: "high slot", "subsystem slot". */
fun slotWord(rack: String): String = when (rack) { "sub" -> "subsystem slot"; "high", "mid", "low", "rig" -> "$rack slot"; else -> "slot" }
