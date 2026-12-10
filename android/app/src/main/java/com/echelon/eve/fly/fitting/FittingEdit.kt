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
