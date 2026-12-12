package com.echelon.eve.core.map

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** The live feeds' cache and failure rules, as the website's mapLive() keeps them, on a fake ESI and the real bridge. */
class MapLiveTest {
    companion object {
        private const val UNIVERSE = """{"systems":{"30000142":["Jita",0.946,10000002,[30000144],0,[0,0,0],[0,0],20000020],"30000144":["Perimeter",0.95,10000002,[30000142,30002813],4,[1,0,1],[4,0],20000020],"30002813":["Tama",0.3,10000002,[30000144],5,[2,-1,-2],[4,-5],20000021]},"regions":{"10000002":"The Forge"}}"""
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    private class FakeEsi {
        val calls = mutableListOf<String>()
        var down = setOf<String>()
        val bodies = mutableMapOf(
            "universe/system_kills" to """[{"system_id":30002813,"ship_kills":4,"pod_kills":1,"npc_kills":30},{"system_id":30000142,"ship_kills":2,"pod_kills":0,"npc_kills":0}]""",
            "universe/system_jumps" to """[{"system_id":30000142,"ship_jumps":900}]""",
            "sovereignty/map" to "[]", "fw/systems" to "[]",
            "incursions" to """[{"state":"established","influence":0.5,"infested_solar_systems":[30002813]}]""",
            "industry/systems" to """[{"solar_system_id":30000142,"cost_indices":[{"activity":"manufacturing","cost_index":0.05}]}]""")
        suspend fun get(path: String): String? { calls += path; return if (path in down) null else bodies[path] }
    }

    @Test fun loadsTheFiveFeedsAndKeepsThemTenMinutes() = runTest {
        bridge.loadUniverse(UNIVERSE)
        val esi = FakeEsi(); var t = 1_795_000_000_000L
        val live = MapLive(bridge, esi::get) { t }
        assertEquals(MapLive.Status(t, emptyList(), 6, 900, 1), live.ensure())
        assertEquals(6, esi.calls.size) // five feeds and the cost indices
        t += 9 * 60_000L
        live.ensure()
        assertEquals(6, esi.calls.size)
        t += 2 * 60_000L
        live.ensure()
        assertEquals(11, esi.calls.size) // the feeds again; cost indices stay for the hour
        val industry = Json.parseToJsonElement(bridge.callRaw("map.overlay", """{"overlay":"industry","region":10000002,"now":$t}""")).jsonObject
        assertEquals(0.05, industry.getValue("value").jsonObject.getValue("30000142").jsonPrimitive.double, 1e-12)
    }

    @Test fun aFailedFeedIsNamedAndRetriedAfterAMinute() = runTest {
        bridge.loadUniverse(UNIVERSE)
        val esi = FakeEsi().apply { down = setOf("fw/systems"); bodies["sovereignty/map"] = "{\"error\":\"timeout\"}" }
        var t = 1_795_000_000_000L
        val live = MapLive(bridge, esi::get) { t }
        assertEquals(listOf("sov", "fw"), live.ensure().failed)
        val fw = Json.parseToJsonElement(bridge.callRaw("map.overlay", """{"overlay":"fw","region":10000002,"now":$t}""")).jsonObject
        assertEquals("fw", fw.getValue("down").jsonPrimitive.content)
        t += 30_000L
        live.ensure()
        assertEquals(6, esi.calls.size)
        esi.down = emptySet(); esi.bodies["sovereignty/map"] = "[]"
        t += 31_000L
        assertEquals(emptyList<String>(), live.ensure().failed)
    }

    @Test fun theMapWorksWhenCostIndicesFail() = runTest {
        bridge.loadUniverse(UNIVERSE)
        val esi = FakeEsi().apply { down = setOf("industry/systems") }
        var t = 1_795_000_000_000L
        val live = MapLive(bridge, esi::get) { t }
        assertEquals(emptyList<String>(), live.ensure().failed)
        t += 11 * 60_000L
        live.ensure()
        assertEquals(2, esi.calls.count { it == "industry/systems" }) // not loaded yet, so asked again with the feeds
    }
}
