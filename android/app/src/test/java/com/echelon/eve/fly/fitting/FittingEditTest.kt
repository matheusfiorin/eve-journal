package com.echelon.eve.fly.fitting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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

    @Test fun aSwapToATypeThatCannotHoldTheChargeUnloadsIt() {
        // Artillery shares the autocannon's group but not its S ammo: the charge goes, the rest is the swap as usual.
        assertEquals(FitModule(2969, slot = "high", state = "active"), fit.replaced(0, 2969, Placement("high", "active", true), loads = false).modules[0])
        assertEquals(FitModule(5973, slot = "mid", state = "active"), fit.replaced(1, 5973, Placement("mid", "active"), loads = false).modules[1])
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

    @Test fun aPickedModuleGoesInWithItsPlacement() {
        assertEquals(FitSpec(587, listOf(FitModule(12052, "mid", "active"))), FitSpec(587).withModule(12052, Placement("mid", "active")))
        assertEquals(listOf(gun, ab, plate, FitModule(11293, "low", "online")), fit.withModule(11293, Placement("low", "online")).modules)
    }

    @Test fun anEmptySlotTakesOnlyAModuleOfItsRack() {
        assertNull(rackNote("mid", Placement("mid", "active")))
        assertEquals("That module goes in a mid slot.", rackNote("high", Placement("mid", "active")))
        assertEquals("That module goes in a subsystem slot.", rackNote("low", Placement("sub", "online")))
        assertEquals("That isn’t a module that can be fitted.", rackNote("high", null))
    }

    @Test fun dronesAreSetByTypeAndFoldIntoOneStack() {
        val bay = FitSpec(587, drones = listOf(FitDrone(2486, 2), FitDrone(2488, 1), FitDrone(2486, 1, active = false)))
        // Two stacks of one type fold into the first, where it stood.
        assertEquals(listOf(FitDrone(2486, 5), FitDrone(2488, 1)), bay.withDrones(2486, 5).drones)
        assertEquals(listOf(FitDrone(2488, 1)), bay.withDrones(2486, 0).drones)
        assertSame(bay, bay.withDrones(9999, 0))
        // Picking a drone again adds to what is there; a new one goes at the end.
        assertEquals(listOf(FitDrone(2486, 4), FitDrone(2488, 1)), bay.plusDrones(2486).drones)
        assertEquals(FitDrone(2454, 2), bay.plusDrones(2454, 2).drones.last())
        // Sent into space or kept in the bay, a type is one stack too.
        assertEquals(listOf(FitDrone(2486, 3, active = false), FitDrone(2488, 1)), bay.withDronesActive(2486, false).drones)
        assertEquals(listOf(FitDrone(2486, 3), FitDrone(2488, 1)), bay.withDronesActive(2486, true).drones)
        assertSame(bay, bay.withDronesActive(9999, true))
        assertEquals(listOf(FitDrone(2486, 1)), FitSpec(587).plusDrones(2486).drones)
    }

    @Test fun aDroneCountChangesByAStepFromEveryStackOfItsType() {
        // 2 more of a type the bay holds 3 of: one stack of 5, never a second stack nor a count of 2.
        val three = FitSpec(587, drones = listOf(FitDrone(2486, 3, active = false)))
        assertEquals(listOf(FitDrone(2486, 5, active = false)), three.plusDrones(2486, 2).drones)
        // Split over two stacks the step still counts both, whichever the screen's numbers showed first.
        val split = FitSpec(587, drones = listOf(FitDrone(2488, 1), FitDrone(2486, 2), FitDrone(2486, 1, active = false)))
        assertEquals(listOf(FitDrone(2488, 1), FitDrone(2486, 4)), split.plusDrones(2486, 1).drones)
        assertEquals(listOf(FitDrone(2488, 1), FitDrone(2486, 2)), split.plusDrones(2486, -1).drones)
        assertEquals(listOf(FitDrone(2488, 1)), split.plusDrones(2486, -3).drones)
    }

    @Test fun theNumbersDronesShowOneRowPerType() {
        val rows = listOf(DroneStats(2486, "Warrior I", qty = 2, flying = 2), DroneStats(2488, "Hobgoblin I", qty = 1, flying = 1), DroneStats(2486, "Warrior I", qty = 1, active = false))
        assertEquals(listOf(DroneStats(2486, "Warrior I", qty = 3, flying = 2), DroneStats(2488, "Hobgoblin I", qty = 1, flying = 1)), rows.byType())
        assertEquals(emptyList<DroneStats>(), emptyList<DroneStats>().byType())
    }

    @Test fun aPickedSubsystemTakesThePlaceOfTheOneOfItsGroup() {
        // A Tengu with a defensive (group 954) and an offensive (956) subsystem; 957 is propulsion.
        val tengu = FitSpec(29984, listOf(FitModule(45625, "sub", "online"), FitModule(45629, "sub", "online"), FitModule(2048, "low", "online")))
        val groups = mapOf(45625L to 954, 45629L to 956, 45626L to 954, 45631L to 957)
        val sub = Placement("sub", "online")
        assertEquals(listOf(FitModule(45626, "sub", "online"), FitModule(45629, "sub", "online"), FitModule(2048, "low", "online")), tengu.withPicked(45626, sub, 954, groups).modules)
        // A group not yet fitted takes a free slot, as does anything that isn't a subsystem.
        assertEquals(FitModule(45631, "sub", "online"), tengu.withPicked(45631, sub, 957, groups).modules.last())
        assertEquals(4, tengu.withPicked(2048, Placement("low", "online"), 954, groups).modules.size)
        assertEquals(4, tengu.withPicked(45626, sub, null, groups).modules.size)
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

    @Test fun rigsAndSubsystemsOnlySitOnline() {
        // The engine fits them online whatever the fit says, so an offline choice would change nothing.
        listOf("rig", "sub").forEach { slot ->
            assertEquals(listOf("online"), allowedStates(canActivate = false, canOverload = false, slot = slot))
            assertEquals(listOf("online"), allowedStates(canActivate = true, canOverload = true, slot = slot))
            assertEquals("online", nextState("online", canActivate = false, canOverload = false, slot = slot))
            assertEquals("online", nextState("offline", canActivate = false, canOverload = false, slot = slot))
        }
        assertEquals(listOf("offline", "online"), allowedStates(canActivate = false, canOverload = false, slot = "low"))
    }

    @Test fun aFitSetBackToWhatWasReadIsTheSameFit() {
        // As EFT reads it: every module in its rack, the gun and the afterburner without a state (the engine starts them active).
        val read = FitSpec(587, listOf(gun.copy(state = null), ab.copy(slot = "mid", state = null), plate.copy(slot = "low")))
        val stats = FitStats(modules = listOf(ModuleStats(0, 484, "Gun", state = "active"), ModuleStats(1, 12052, "AB", state = "active"), ModuleStats(2, 11293, "Plate", state = "online")))
        val defaults = defaultStates(read, stats)
        assertEquals(mapOf(484L to "active", 12052L to "active", 11293L to "online"), defaults)
        // Set by hand to the state it started in, or there and back again: no change.
        assertTrue(read.withState(1, "active").sameAs(read, defaults))
        assertTrue(read.withState(0, "offline").withState(0, "active").sameAs(read, defaults))
        // A swap back to the type that was there comes in that type's own state.
        assertTrue(read.replaced(1, 5973, Placement("mid", "active")).replaced(1, 12052, Placement("mid", "active")).sameAs(read, defaults))
        assertFalse(read.withState(1, "online").sameAs(read, defaults))
        assertFalse(read.without(2).sameAs(read, defaults))
        // A charge unloaded by a swap and not put back is a change.
        assertFalse(read.replaced(0, 2969, loads = false).replaced(0, 484).sameAs(read, defaults))
    }

    @Test fun allowedStatesFollowWhatTheModuleCanDo() {
        assertEquals(listOf("offline", "online", "active", "overload"), allowedStates(canActivate = true, canOverload = true))
        assertEquals(listOf("offline", "online", "active"), allowedStates(canActivate = true, canOverload = false))
        assertEquals(listOf("offline", "online"), allowedStates(canActivate = false, canOverload = true))
        assertEquals(listOf("Offline", "Online", "Active", "Overheat"), MODULE_STATES.map(::stateChoice))
    }
}
