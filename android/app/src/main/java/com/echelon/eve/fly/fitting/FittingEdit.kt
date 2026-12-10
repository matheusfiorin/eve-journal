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
 * The module at [index] swapped for [type] in the same rack with the same charge: a variant shares its group and charge
 * size (ModuleVariants), so the charge still fits. With the new type's [placement] it starts in that type's own state,
 * as a freshly fitted module does (an overheated gun swapped for a plate would otherwise ask the plate to overheat).
 */
fun FitSpec.replaced(index: Int, type: Long, placement: Placement? = null): FitSpec =
    edit(index) { m -> m.copy(type = type, slot = m.slot ?: placement?.slot, state = placement?.state ?: m.state) }

fun FitSpec.withCharge(index: Int, charge: Long?): FitSpec = edit(index) { it.copy(charge = charge) }

/** The states a module can take: offline and online always, active when it activates, overload when it can also overheat. */
fun allowedStates(canActivate: Boolean, canOverload: Boolean): List<String> =
    MODULE_STATES.filter { it != "active" || canActivate }.filter { it != "overload" || (canActivate && canOverload) }

/** The state after [current] in the cycle offline → online → active → overload, skipping the ones the module can't take. */
fun nextState(current: String, canActivate: Boolean, canOverload: Boolean): String {
    val allowed = allowedStates(canActivate, canOverload)
    // An unknown state reads as online, the engine's default, so the next tap still moves somewhere sensible.
    val at = MODULE_STATES.indexOf(current.lowercase().let { if (it == "overheated") "overload" else it }).takeIf { it >= 0 } ?: 1
    return (1..MODULE_STATES.size).map { MODULE_STATES[(at + it) % MODULE_STATES.size] }.first { it in allowed }
}
