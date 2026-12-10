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
        const val RIFTER = 587L; const val AUTOCANNON = 484L; const val EMP_S = 185L; const val AB = 12052L; const val PLATE = 11293L; const val WARRIOR = 2486L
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
