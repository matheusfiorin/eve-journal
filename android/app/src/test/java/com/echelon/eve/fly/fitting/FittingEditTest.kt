package com.echelon.eve.fly.fitting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Edits to a fit (FittingEdit.kt): one module changes, every other stays as it was. */
class FittingEditTest {
    private val gun = FitModule(484, slot = "high", state = "overload", charge = 185)
    private val ab = FitModule(12052, state = "active")
    private val plate = FitModule(11293)
    private val fit = FitSpec(587, listOf(gun, ab, plate))

    @Test fun aStateChangeTouchesOneModule() {
        assertEquals(listOf(gun, ab.copy(state = "offline"), plate), fit.withState(1, "offline").modules)
        assertEquals(fit, fit.withState(1, "active"))
    }

    @Test fun removingShiftsTheModulesAfterIt() {
        assertEquals(listOf(gun, plate), fit.without(1).modules)
        assertEquals(listOf(ab, plate), fit.without(0).modules)
        assertEquals(587L, fit.without(0).ship)
    }

    @Test fun aSwapKeepsRackAndChargeAndTakesTheNewTypesState() {
        // A placement gives the new type's own starting state: a fresh variant is not fitted overheated.
        assertEquals(FitModule(2873, slot = "high", state = "active", charge = 185), fit.replaced(0, 2873, Placement("high", "active", true)).modules[0])
        // Without one the state and charge carry over as they were.
        assertEquals(FitModule(2873, slot = "high", state = "overload", charge = 185), fit.replaced(0, 2873).modules[0])
        // A module whose rack came from its type gets the new type's rack written down only when one is known.
        assertEquals(FitModule(5973, slot = "mid", state = "active"), fit.replaced(1, 5973, Placement("mid", "active")).modules[1])
        assertEquals(FitModule(11295), fit.replaced(2, 11295).modules[2])
        assertEquals(listOf(ab, plate), fit.replaced(0, 2873).modules.drop(1))
    }

    @Test fun chargesLoadAndUnload() {
        assertEquals(gun.copy(charge = 12608), fit.withCharge(0, 12608).modules[0])
        assertEquals(gun.copy(charge = null), fit.withCharge(0, null).modules[0])
    }

    @Test fun anIndexOutsideTheFitChangesNothing() {
        listOf(-1, 3, 99).forEach { i ->
            assertSame(fit, fit.withState(i, "offline")); assertSame(fit, fit.without(i)); assertSame(fit, fit.replaced(i, 2873)); assertSame(fit, fit.withCharge(i, null))
        }
    }

    @Test fun statesCycleSkippingTheOnesAModuleCannotTake() {
        // A gun: every state.
        assertEquals(listOf("online", "active", "overload", "offline"), listOf("offline", "online", "active", "overload").map { nextState(it, canActivate = true, canOverload = true) })
        // An afterburner here cannot overheat: active goes back to offline.
        assertEquals("offline", nextState("active", canActivate = true, canOverload = false))
        // A plate is only ever offline or online.
        assertEquals(listOf("online", "offline"), listOf("offline", "online").map { nextState(it, canActivate = false, canOverload = false) })
        assertEquals("offline", nextState("active", canActivate = false, canOverload = false))
        // The screen's word for overload, and a state the engine never sends, still move on.
        assertEquals("offline", nextState("Overheated", canActivate = true, canOverload = true))
        assertEquals("active", nextState("strange", canActivate = true, canOverload = false))
    }

    @Test fun allowedStatesFollowWhatTheModuleCanDo() {
        assertEquals(listOf("offline", "online", "active", "overload"), allowedStates(canActivate = true, canOverload = true))
        assertEquals(listOf("offline", "online", "active"), allowedStates(canActivate = true, canOverload = false))
        assertEquals(listOf("offline", "online"), allowedStates(canActivate = false, canOverload = true))
        assertEquals(listOf("Offline", "Online", "Active", "Overheat"), MODULE_STATES.map(::stateChoice))
    }
}
