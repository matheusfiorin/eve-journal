package com.echelon.eve.plan.planets

import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.model.Operation
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.PrivatePilot
import com.echelon.eve.core.model.WingPilot
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** Which colonies each pilot shows, and the web's words when there are none (ui/screens/planets.js section()). */
class PlanetsDataTest {
    companion object {
        private const val NOW = ColoniesBridgeTest.NOW
        private val OWN = Json.parseToJsonElement("""{"pending":false,"planets":${ColoniesBridgeTest.PLANETS}}""")
        private val STORM = Json.parseToJsonElement("""{"pending":false,"planets":[{"id":40000003,"type":"storm","system":30002187,"level":4,"num":7,"updated":"2026-11-18T04:06:40.000Z","pins":{"ext":[[2268,"2026-11-19T06:06:40.000Z",2,450,1800]],"fac":[],"store":[],"links":2}}]}""")
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()

        fun own(pilot: Pilot, op: Operation?) = PilotState(pilot, connected = true,
            private = PrivatePilot(pilot.id, pilot.displayName, expires = NOW + 86_400_000L, operations = op?.let { mapOf("planets" to it) } ?: emptyMap()))
        fun outside(pilot: Pilot) = PilotState(pilot)
        fun wing(pilot: Pilot, level: Int, planets: JsonElement? = STORM, sharing: Boolean = true, error: String? = null) =
            WingPilot(pilot.id, pilot.displayName, sharing = sharing, shareLevel = level, lastError = error, planets = if (level >= 3) planets else null)
    }

    @Test fun ownColoniesAndTheWingmatesAtLevelThree() = runTest {
        val lists = listOf(pilotPlanets(own(Pilot.Fiofka, Operation(permission = true, value = OWN)), null), pilotPlanets(outside(Pilot.Decxus), wing(Pilot.Decxus, 3)))
        assertEquals(listOf(PlanetsSource.Own, PlanetsSource.Wing), lists.map { it.source })
        assertEquals(setOf(2268L), storedTypes(lists))
        val data = buildPlanets(lists, bridge, NOW, mapOf(2268L to 0.01))
        assertEquals(listOf(40000001L, 40000002L, 40000004L), data.pilots[0].colonies.map { it.id })
        assertEquals(listOf(40000003L), data.pilots[1].colonies.map { it.id })
        assertTrue(data.pilots[0].pending) // the gas giant's pins are not read yet
        // The lava colony has one extractor stopped; the storm colony's only extractor stops within a day.
        assertEquals(PlanetsSummary(colonies = 4, expired = 1, soon = 1), data.summary)
        assertEquals(Pilot.Decxus to data.pilots[1].colonies[0], data.find(40000003L))
        assertNull(data.find(1L))
        assertEquals(setOf(30000142L, 30000144L, 30002187L, 2268L), namedIds(data))
    }

    @Test fun theConnectedPilotWinsOverWhatTheWingShares() {
        val p = pilotPlanets(own(Pilot.Decxus, Operation(permission = true, value = OWN)), wing(Pilot.Decxus, 3))
        assertEquals(PlanetsSource.Own, p.source)
        assertEquals(3, p.planets!!.size)
    }

    @Test fun aMissingScopeAsksToReconnect() {
        val p = pilotPlanets(own(Pilot.Fiofka, Operation(permission = false)), null)
        assertNull(p.planets)
        assertEquals("Fiofka has not allowed Echelon to read planetary colonies. Reconnect them in Settings to grant it.", p.note)
    }

    @Test fun notSyncedEmptyAndAnswerless() {
        assertEquals("Not synced yet.", pilotPlanets(own(Pilot.Fiofka, null), null).note)
        assertEquals("No colonies found.", pilotPlanets(own(Pilot.Fiofka, Operation(permission = true, value = Json.parseToJsonElement("""{"pending":false,"planets":[]}"""))), null).note)
        assertEquals("EVE did not answer for planetary colonies: 502", pilotPlanets(own(Pilot.Fiofka, Operation(permission = true, error = "502")), null).note)
        // Old colonies stay listed when the last read failed.
        assertNull(pilotPlanets(own(Pilot.Fiofka, Operation(permission = true, value = OWN, error = "502")), null).note)
    }

    @Test fun aWingmateWhoSharesLessIsLeftOut() {
        val two = pilotPlanets(outside(Pilot.Decxus), wing(Pilot.Decxus, 2))
        assertEquals(PlanetsSource.None, two.source)
        assertNull(two.planets)
        assertEquals("Decxus’s colonies are not shared with the wing. Decxus shares ship, location, jobs and mining. To share the fit, blueprints and planets too, Decxus reconnects once and ticks the third box.", two.note)
        assertTrue(pilotPlanets(outside(Pilot.Decxus), wing(Pilot.Decxus, 1)).note!!.contains("both wing boxes ticked"))
        assertEquals("Decxus’s colonies are not shared with the wing.", pilotPlanets(outside(Pilot.Decxus), null).note)
        assertEquals("Decxus’s colonies are not shared with the wing.", pilotPlanets(outside(Pilot.Decxus), wing(Pilot.Decxus, 3, sharing = false)).note)
    }

    @Test fun aWingmateWithNoColoniesOrAFailedSync() {
        assertEquals("No colonies found.", pilotPlanets(outside(Pilot.Decxus), wing(Pilot.Decxus, 3, planets = Json.parseToJsonElement("""{"planets":[]}"""))).note)
        assertEquals("Decxus’s last sync failed: token expired", pilotPlanets(outside(Pilot.Decxus), wing(Pilot.Decxus, 3, planets = null, error = "token expired")).note)
    }

    @Test fun planetListTakesTheWorkerObjectOrABareList() {
        assertEquals(3, planetList(OWN)!!.size)
        assertEquals(3, planetList(ColoniesBridgeTest.PLANETS)!!.size)
        assertNull(planetList(null))
        assertNull(planetList(Json.parseToJsonElement("\"x\"")))
    }
}
