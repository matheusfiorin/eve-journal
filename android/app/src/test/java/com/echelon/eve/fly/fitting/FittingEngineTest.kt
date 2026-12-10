package com.echelon.eve.fly.fitting

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * The fitting engine end to end on the JVM: the bundled planners.js in QuickJS, fed the synthetic dogma pack the web's
 * tests use (tests/fixtures/dogma-pack.js, written out as src/test/resources/dogma-pack.json). The numbers are the web
 * engine's own under Node for the same fit, so this checks the bridge and the Kotlin models, not EVE's rules.
 */
class FittingEngineTest {
    companion object {
        const val RIFTER = 587L; const val AUTOCANNON = 484L; const val EMP_S = 185L; const val AB = 12052L; const val PLATE = 11293L; const val WARRIOR = 2486L; const val MWD = 5973L
        private lateinit var bridge: PlannerBridge
        private val pack: JsonObject = Json.parseToJsonElement(File("src/test/resources/dogma-pack.json").readText()).jsonObject
        private val names: Map<String, Long> = pack.getValue("types").jsonObject.entries.associate { (id, t) -> t.jsonObject.getValue("name").jsonPrimitive.content to id.toLong() }

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    private var packCalls = 0
    private fun engine(online: Boolean = true) = FittingEngine(
        bridge,
        packOf = { packCalls++; if (online) pack else null },
        idsOf = { wanted -> if (!online) emptyMap() else wanted.mapNotNull { n -> names[n]?.let { n to it } }.toMap() },
    )

    @Test fun statsOfAFitMatchTheWebEngine() = runTest {
        val stats = engine().stats(FitSpec(RIFTER, listOf(FitModule(AUTOCANNON, charge = EMP_S), FitModule(AB))))!!
        assertEquals("Rifter", stats.ship?.name)
        assertEquals(24.36296296296296, stats.damage.dps, 1e-9)
        assertEquals(743.75, stats.navigation.speed, 1e-9)
        assertEquals(1890.8427212596023, stats.tank.ehp!!, 1e-6)
        assertEquals(Use(1.0, 4.0), stats.slots.high)
        assertEquals("EMP S", stats.modules[0].charge?.name)
        assertTrue(stats.modules[0].canOverload)
        assertTrue(stats.capacitor.stable)
        assertNull(stats.capacitor.lasts)
        assertTrue(stats.problems.isEmpty())
    }

    @Test fun overfittingShowsAsProblems() = runTest {
        val stats = engine().stats(FitSpec(RIFTER, listOf(FitModule(PLATE)), drones = listOf(FitDrone(WARRIOR, 2))))!!
        assertTrue(stats.resources.droneBay.over)
        assertEquals(listOf("Drone bay over capacity"), stats.problems)
        assertEquals(1, stats.drones.single().flying)
    }

    @Test fun thePackIsSentOnlyOnce() = runTest {
        val e = engine()
        assertTrue(e.prepare(listOf(RIFTER, AB)))
        e.stats(FitSpec(RIFTER, listOf(FitModule(AB))))
        assertEquals(1, packCalls)
    }

    @Test fun offlineGivesNoNumbers() = runTest {
        // A fresh bridge: the shared one already holds the pack, and the engine would not need to ask.
        PlannerBridge(File("src/main/assets/planners.js").readText()).use { b ->
            val e = FittingEngine(b, { null }, { emptyMap() })
            assertNull(e.stats(FitSpec(RIFTER)))
            assertFalse(e.prepare(listOf(RIFTER)))
        }
    }

    @Test fun placesModulesInTheirRacks() = runTest {
        val placed = engine().place(listOf(AB, AUTOCANNON, EMP_S))
        assertEquals(Placement("mid", "active", false), placed[AB])
        assertEquals("high", placed[AUTOCANNON]?.slot)
        assertNull(placed[EMP_S])
    }

    @Test fun editsChangeTheNumbers() = runTest {
        val e = engine()
        val fit = FitSpec(RIFTER, listOf(FitModule(AUTOCANNON, charge = EMP_S), FitModule(AB)))
        // An afterburner set offline no longer pushes the hull: back to the Rifter's own speed.
        assertEquals(350.0, e.stats(fit.withState(1, "offline"))!!.navigation.speed, 1e-9)
        // Without the autocannon nothing deals damage, and the afterburner moves up to index 0.
        val bare = e.stats(fit.without(0))!!
        assertEquals(0.0, bare.damage.dps, 1e-9)
        assertEquals(listOf(0 to AB), bare.modules.map { it.index to it.type })
        // Overheating the gun raises its damage; the numbers are the web engine's for the same fit.
        assertEquals(28.66230936819172, e.stats(fit.withState(0, "overload"))!!.damage.dps, 1e-9)
    }

    @Test fun aSwapTakesTheNewTypesPlacement() = runTest {
        val e = engine()
        val fit = FitSpec(RIFTER, listOf(FitModule(AUTOCANNON, charge = EMP_S), FitModule(AB, state = "offline")))
        val mwd = fit.replaced(1, MWD, e.place(listOf(MWD))[MWD])
        assertEquals(FitModule(MWD, slot = "mid", state = "active"), mwd.modules[1])
        val stats = e.stats(mwd)!!
        assertEquals(2100.0, stats.navigation.speed, 1e-9)
        assertEquals(210.0, stats.navigation.sig, 1e-9)
        assertEquals(24.36296296296296, stats.damage.dps, 1e-9)
        assertEquals(EMP_S, stats.modules[0].charge?.type)
    }

    @Test fun aChargeLoadsOnlyInAModuleThatTakesIt() = runTest {
        val e = engine()
        assertTrue(e.canLoad(AUTOCANNON, EMP_S))
        assertFalse(e.canLoad(PLATE, EMP_S))
        assertFalse(e.canLoad(AB, EMP_S))
        // What the screen's swap does: the gun swapped for a plate leaves its ammo behind, and the plate's numbers come through.
        val fit = FitSpec(RIFTER, listOf(FitModule(AUTOCANNON, charge = EMP_S), FitModule(AB)))
        val plated = fit.replaced(0, PLATE, e.place(listOf(PLATE))[PLATE], loads = e.canLoad(PLATE, EMP_S))
        assertEquals(FitModule(PLATE, slot = "low", state = "online"), plated.modules[0])
        val stats = e.stats(plated)!!
        assertNull(stats.modules[0].charge)
        assertEquals(0.0, stats.damage.dps, 1e-9)
    }

    @Test fun aNewFitFillsFromEmpty() = runTest {
        val e = engine()
        val empty = FitSpec(RIFTER)
        val bare = e.stats(empty)!!
        // An empty hull: every slot free, nothing used, its own speed and tank.
        assertEquals(Use(0.0, 4.0), bare.slots.high)
        assertEquals(Use(0.0, 3.0), bare.slots.mid)
        assertEquals(listOf(4, 3, 3), rackSections(bare).take(3).map { it.empty })
        assertEquals(Use(0.0, 130.0), bare.resources.cpu)
        assertEquals(350.0, bare.navigation.speed, 1e-9)
        assertEquals(1890.8427212596023, bare.tank.ehp!!, 1e-6)
        // A gun picked for an empty high slot: placed there, active, using CPU and grid, but with no charge no damage yet.
        val placement = e.place(listOf(AUTOCANNON))[AUTOCANNON]!!
        assertNull(rackNote("high", placement))
        assertEquals("That module goes in a high slot.", rackNote("mid", placement))
        val armed = empty.withModule(AUTOCANNON, placement)
        val gun = e.stats(armed)!!
        assertEquals(Use(1.0, 4.0), gun.slots.high)
        assertEquals(Use(9.0, 130.0), gun.resources.cpu)
        assertEquals(Use(4.0, 41.0), gun.resources.power)
        assertEquals(0.0, gun.damage.dps, 1e-9)
        assertEquals(3, rackSections(gun)[0].empty)
        // Loading EMP S gives it its damage: the same number as the web engine for the same fit.
        val loaded = e.stats(armed.withCharge(0, EMP_S))!!
        assertEquals(24.36296296296296, loaded.damage.dps, 1e-9)
        assertEquals(TypeRef(EMP_S, "EMP S"), loaded.modules[0].charge)
        assertEquals(0.0, e.stats(armed.withCharge(0, EMP_S).withCharge(0, null))!!.damage.dps, 1e-9)
    }

    @Test fun dronesAddedInSpaceOrInTheBay() = runTest {
        val e = engine()
        val one = e.stats(FitSpec(RIFTER).plusDrones(WARRIOR))!!
        assertEquals(4.5, one.damage.dps, 1e-9)
        assertEquals(Use(5.0, 5.0), one.resources.bandwidth)
        assertEquals(Use(5.0, 5.0), one.resources.droneBay)
        val kept = e.stats(FitSpec(RIFTER).plusDrones(WARRIOR).withDronesActive(WARRIOR, false))!!
        assertEquals(0.0, kept.damage.dps, 1e-9)
        assertEquals(Use(0.0, 5.0), kept.resources.bandwidth)
        assertEquals("Kept in the bay", droneText(kept.drones.single()))
    }

    @Test fun writesTheFitAsEft() = runTest {
        val e = engine()
        val fit = FitSpec(RIFTER, listOf(FitModule(AUTOCANNON, charge = EMP_S), FitModule(AB)), drones = listOf(FitDrone(WARRIOR, 2)))
        val eft = e.eft(e.stats(fit)!!, "Brawler")
        assertEquals("[Rifter, Brawler]\n1MN Afterburner I\n\n150mm Light AutoCannon I, EMP S\n\nWarrior I x2", eft)
        // What it writes reads back as the same fit.
        val back = e.importEft(eft!!) as EftResult.Read
        // EFT lists mids before highs, so the afterburner now comes first.
        assertEquals(listOf(AB, AUTOCANNON), back.fit.fit.modules.map { it.type })
        assertEquals(EMP_S, back.fit.fit.modules[1].charge)
        assertEquals(listOf(FitDrone(WARRIOR, 2)), back.fit.fit.drones)
        assertEquals("[Rifter, Rifter]", e.eft(e.stats(FitSpec(RIFTER))!!))
    }

    @Test fun anOfflineModuleIsCopiedOfflineAndReadBackSo() = runTest {
        val e = engine()
        val fit = FitSpec(RIFTER, listOf(FitModule(AUTOCANNON, charge = EMP_S, state = "offline"), FitModule(AB, state = "offline"), FitModule(PLATE)))
        val stats = e.stats(fit)!!
        val eft = e.eft(stats, "Cold")!!
        assertTrue(eft, eft.contains("\n1MN Afterburner I /OFFLINE\n"))
        assertTrue(eft, eft.contains("\n150mm Light AutoCannon I, EMP S /OFFLINE"))
        // A module left online is written as it always was.
        assertTrue(eft, stats.modules.first { it.type == PLATE }.name in eft.lines())
        val back = (e.importEft(eft) as EftResult.Read).fit.fit.modules.associate { it.type to it.state }
        assertEquals(mapOf(PLATE to null, AB to "offline", AUTOCANNON to "offline"), back)
    }

    @Test fun readsAnEftFit() = runTest {
        val eft = "[Rifter, Brawler]\n150mm Light AutoCannon I, EMP S\n\n1MN Afterburner I\n\nWarrior I x2\nNot A Real Module x5"
        val read = engine().importEft(eft) as EftResult.Read
        assertEquals("Brawler", read.fit.title)
        assertEquals(RIFTER, read.fit.fit.ship)
        assertEquals(listOf(AUTOCANNON, AB), read.fit.fit.modules.map { it.type })
        assertEquals(EMP_S, read.fit.fit.modules[0].charge)
        assertEquals(listOf(FitDrone(WARRIOR, 2)), read.fit.fit.drones)
        assertEquals(listOf("Not A Real Module"), read.fit.unknown)
    }

    @Test fun eftThatIsNotAFitOrNotAShip() = runTest {
        assertEquals(EftResult.NotEft, engine().importEft("hello"))
        assertEquals(EftResult.UnknownShip("Titanic"), engine().importEft("[Titanic, x]\n1MN Afterburner I"))
        assertEquals(EftResult.Offline, engine(online = false).importEft("[Rifter, x]\n1MN Afterburner I"))
    }
}
