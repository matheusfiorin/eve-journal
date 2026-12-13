package com.echelon.eve.core.js

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * The Star map's data through the bridge (android/js/plan/map.js) on the e2e fixture map. Expected values are what the
 * same calls print under Node (tests/android-map.test.js pins those to the website's map modules).
 */
class MapBridgeTest {
    companion object {
        private const val UNIVERSE = """{"systems":{"30000142":["Jita",0.946,10000002,[30000144],0,[0,0,0],[0,0],20000020],"30000144":["Perimeter",0.95,10000002,[30000142,30003504,30002813],4,[1,0,1],[4,0],20000020],"30003504":["Niarja",0.5,10000043,[30000144,30002187],3,[3,1,4],[8,4],20000322],"30002187":["Amarr",1,10000043,[30003504],0,[5,1,7],[12,6],20000322],"30002813":["Tama",0.3,10000002,[30000144],5,[2,-1,-2],[4,-5],20000021]},"regions":{"10000002":"The Forge","10000043":"Domain"},"constellations":{"20000020":["Kimotoro",10000002]},"stations":[[60003760,30000142,7,"Jita IV - Moon 4 - Caldari Navy Assembly Plant"],[60000001,30000144,4,"Perimeter station"]]}"""
        private const val META = """{"traffic":{"at":1795278914922,"since":1794827200000,"s":{"30000142":50000,"30000144":20000,"30002187":40000,"30002813":900,"30003504":300}},"risk":{"at":1795278914922,"since":1795019714922,"s":{"30003504":[12,40]}},"activity":{"30000144":[0,0,1500],"30003504":[3,10,120]}}"""
        private const val NOW = 1_795_000_000_000L
        private const val LIVE = """{"at":$NOW,"failed":["fw"],"kills":[{"system_id":30002813,"ship_kills":4,"pod_kills":1,"npc_kills":30},{"system_id":30000142,"ship_kills":1,"pod_kills":0,"npc_kills":0}],"jumps":[{"system_id":30000142,"ship_jumps":900},{"system_id":30000144,"ship_jumps":400}],"sov":[{"system_id":30002813,"alliance_id":99000001}],"fw":[],"incursions":[{"state":"established","influence":0.5,"infested_solar_systems":[30003504]}]}"""
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    private suspend fun call(name: String, args: String = "{}") = Json.parseToJsonElement(bridge.callRaw(name, args))
    private suspend fun ready() {
        bridge.loadUniverse(UNIVERSE)
        bridge.callRaw("market.meta", "{\"meta\":$META}")
        bridge.callRaw("map.live", LIVE)
        bridge.callRaw("map.costIndices", """{"rows":[{"solar_system_id":30000142,"cost_indices":[{"activity":"manufacturing","cost_index":0.05}]}]}""")
    }
    private fun ids(a: JsonArray) = a.map { it.jsonPrimitive.long }

    @Test fun lists15OverlaysAnd4JumpShipsLikeTheWeb() = runTest {
        val overlays = call("map.overlays").jsonArray.map { it.jsonObject }
        assertEquals(15, overlays.size)
        assertEquals("security", overlays.first()["key"]!!.jsonPrimitive.content)
        assertEquals("Danger to haulers", overlays[1]["label"]!!.jsonPrimitive.content)
        assertEquals(listOf(8, 10, 7, 6), call("map.jumpShips").jsonArray.map { it.jsonObject["ly"]!!.jsonPrimitive.int })
    }

    @Test fun laysOutARegionWithItsExitAndRouteRun() = runTest {
        ready()
        val r = call("map.region", """{"region":10000002,"layers":[{"ids":[30002187,30003504,30000144,30000142]}]}""").jsonObject
        assertEquals("The Forge", r["name"]!!.jsonPrimitive.content)
        assertEquals(196, r["width"]!!.jsonPrimitive.int)
        assertEquals(listOf(listOf(30000142L, 70L, 70L), listOf(30000144L, 126L, 70L), listOf(30002813L, 126L, 126L)), r["nodes"]!!.jsonArray.map { ids(it.jsonArray) })
        // Perimeter–Tama crosses constellations; Perimeter has one gate out of the region, to Niarja.
        assertEquals("true", r["edges"]!!.jsonArray[1].jsonArray[2].jsonPrimitive.content)
        val exit = r["exits"]!!.jsonArray.single().jsonObject
        assertEquals(30003504L, exit["to"]!!.jsonPrimitive.long)
        assertEquals(162.8, exit["x"]!!.jsonPrimitive.double, 1e-9)
        val run = r["runs"]!!.jsonArray.single().jsonArray.single().jsonObject
        assertEquals(listOf(30000144L, 30000142L), ids(run["ids"]!!.jsonArray))
        assertEquals(30003504L, run["from"]!!.jsonPrimitive.long)
    }

    @Test fun overlaysGiveTheWebsValuesHalosAndWords() = runTest {
        ready()
        val kills = call("map.overlay", """{"overlay":"shipKills","region":10000002,"now":$NOW}""").jsonObject
        assertEquals(mapOf("30000142" to 1.0, "30002813" to 4.0), kills["value"]!!.jsonObject.mapValues { it.value.jsonPrimitive.double })
        assertEquals(0.5, kills["strength"]!!.jsonObject["30000142"]!!.jsonPrimitive.double, 1e-12)
        val danger = call("map.overlay", """{"overlay":"danger","region":null,"camps":{"30003504":{"kills":3,"gateKills":2,"gates":{"30000144":{"n":2,"last":${NOW - 600_000}}}}},"now":$NOW}""").jsonObject
        assertEquals(0.34810420183927415, danger["value"]!!.jsonObject["30003504"]!!.jsonPrimitive.double, 1e-12)
        assertEquals("35% per pass · live gate camp", danger["text"]!!.jsonObject["30003504"]!!.jsonPrimitive.content)
        assertEquals("0.5% per pass", danger["text"]!!.jsonObject["30002813"]!!.jsonPrimitive.content)
        assertEquals(1, (danger["legend"] as JsonObject)["campCount"]!!.jsonPrimitive.int)
        // The faction warfare feed failed, so the legend can say so.
        assertEquals("fw", call("map.overlay", """{"overlay":"fw","region":10000002,"now":$NOW}""").jsonObject["down"]!!.jsonPrimitive.content)
    }

    @Test fun rangeListAndPanelMatchTheWeb() = runTest {
        ready()
        val range = call("map.range", """{"from":30000142,"ship":"jf"}""").jsonArray.single().jsonObject
        assertEquals(30002813L, range["id"]!!.jsonPrimitive.long); assertEquals(3.0, range["ly"]!!.jsonPrimitive.double, 1e-9)
        val list = call("map.list", """{"region":10000002}""").jsonArray.map { it.jsonObject }
        assertEquals(listOf("Tama", "Jita", "Perimeter"), list.map { it["name"]!!.jsonPrimitive.content })
        assertEquals("Factory, Lab, Market", list[1]["services"]!!.jsonPrimitive.content)
        val panel = call("map.panel", """{"system":30000142,"here":30002187}""").jsonObject
        assertEquals("Kimotoro", panel["constellation"]!!.jsonPrimitive.content)
        assertEquals(listOf("Factory", "Lab", "Market"), panel["stations"]!!.jsonArray.single().jsonObject["services"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(3, panel["route"]!!.jsonObject["jumps"]!!.jsonPrimitive.int)
        assertEquals(900, panel["live"]!!.jsonObject["jumps"]!!.jsonPrimitive.int)
        assertEquals("unknown-system", call("map.panel", """{"system":1}""").jsonObject["error"]!!.jsonPrimitive.content)
    }

    @Test fun keepsAtMostFourLayers() = runTest {
        var layers = "[]"
        repeat(6) { i -> layers = bridge.callRaw("map.layers.add", """{"layers":$layers,"layer":{"label":"R$i","ids":[${i + 1}]}}""") }
        assertEquals(listOf("R2", "R3", "R4", "R5"), Json.parseToJsonElement(layers).jsonArray.map { it.jsonObject["label"]!!.jsonPrimitive.content })
    }
}
