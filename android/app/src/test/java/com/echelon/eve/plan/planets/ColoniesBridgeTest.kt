package com.echelon.eve.plan.planets

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * colonies.js through the bundle, against the answers colonies.js printed under Node for the same planets (the web e2e's
 * lava and barren colonies from e2e/fixtures.js, plus one whose pins are not read yet), at a fixed now.
 */
class ColoniesBridgeTest {
    companion object {
        const val NOW = 1_795_000_000_000L
        val PLANETS: JsonArray = Json.parseToJsonElement("""[
            {"id":40000001,"type":"lava","system":30000142,"level":3,"num":9,"updated":"2026-11-17T05:06:40.000Z","pins":{"ext":[[2268,"2026-11-18T06:06:40.000Z",2,600,1800],[2268,"2026-11-18T21:06:40.000Z",1,300,1800]],"fac":[121],"store":[[2268,300]],"links":4,"cap":12000,"vault":[[2268,300]]}},
            {"id":40000002,"type":"barren","system":30000144,"level":5,"num":14,"updated":"2026-11-18T09:06:40.000Z","pins":{"ext":[[2268,"2026-11-21T11:06:40.000Z",3,900,3600]],"fac":[],"store":[],"links":6}},
            {"id":40000004,"type":"gas_giant","system":30000144,"level":1,"num":3,"updated":"2026-11-18T10:06:40.000Z"}
        ]""").jsonArray
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    @Test fun matchesTheWebColonies() = runTest {
        val rows = bridge.colonies(PLANETS, NOW, mapOf(2268L to 0.01))
        assertEquals(listOf(40000001L, 40000002L, 40000004L), rows.map { it.id }) // expired first, then by planet type
        val lava = rows[0]
        assertEquals("Lava", lava.name)
        assertEquals(3, lava.level)
        assertEquals(9, lava.pinCount)
        assertEquals(1, lava.factories)
        assertEquals(4, lava.links)
        assertEquals(ExtractorState.Expired, lava.worst)
        assertEquals(listOf(ExtractorState.Expired, ExtractorState.Soon), lava.ext.map { it.state }) // soonest expiry first
        assertEquals(listOf(1_794_982_000_000L, 1_795_036_000_000L), lava.ext.map { it.end })
        assertEquals(listOf(1200.0, 600.0), lava.ext.map { it.perHour })
        assertEquals(1800.0, lava.perHour, 0.0)
        assertTrue(lava.hasRates)
        assertEquals(ColonyStorage(cap = 12000.0, held = 3.0, fill = 0.00025), lava.storage)
        assertEquals(1_794_892_000_000L, lava.updated)
        assertFalse(lava.pending)

        val barren = rows[1]
        assertEquals(ExtractorState.Ok, barren.worst)
        assertEquals(900.0, barren.perHour, 0.0)
        assertNull(barren.storage)

        val gas = rows[2]
        assertEquals("Gas giant", gas.name)
        assertTrue(gas.pending)
        assertNull(gas.worst)
        assertNull(gas.links)
        assertTrue(gas.ext.isEmpty())
    }

    @Test fun storageFillWaitsForEveryVolume() = runTest {
        val lava = bridge.colonies(PLANETS, NOW).first()
        assertEquals(ColonyStorage(cap = 12000.0, held = null, fill = null), lava.storage)
    }

    @Test fun noPlanetsNoColonies() = runTest {
        assertTrue(bridge.colonies(JsonArray(emptyList()), NOW).isEmpty())
    }
}
