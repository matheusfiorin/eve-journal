package com.echelon.eve.plan.starmap

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * The Star map's List view without drawing: `map.list` through the bridge, decoded into rows, in each sort the table
 * offers. Expected values are what the same calls print under Node on the bundle (tests/android-map.test.js pins
 * `map.list` to the website's listRows and sortRows).
 */
class StarMapListTest {
    companion object {
        // StarMapLogicTest's fixture map: The Forge (Jita, Perimeter, Tama) and Domain (Niarja, Amarr).
        private const val UNIVERSE = """{"systems":{"30000142":["Jita",0.946,10000002,[30000144],0,[0,0,0],[0,0],20000020],"30000144":["Perimeter",0.95,10000002,[30000142,30003504,30002813],4,[1,0,1],[4,0],20000020],"30003504":["Niarja",0.5,10000043,[30000144,30002187],3,[3,1,4],[8,4],20000322],"30002187":["Amarr",1,10000043,[30003504],0,[5,1,7],[12,6],20000322],"30002813":["Tama",0.3,10000002,[30000144],5,[2,-1,-2],[4,-5],20000021]},"regions":{"10000002":"The Forge","10000043":"Domain"},"constellations":{"20000020":["Kimotoro",10000002]},"stations":[[60003760,30000142,7,"Jita IV - Moon 4 - Caldari Navy Assembly Plant"],[60000001,30000144,4,"Perimeter station"]]}"""
        // Kills over a day and a week for Jita, Tama and Niarja; none for Perimeter, so its kills24 is unknown.
        private const val META = """{"risk":{"at":1795278914922,"since":1795019714922,"s":{"30000142":[2,9],"30002813":[7,30],"30003504":[12,40]}}}"""
        private const val LIVE = """{"at":1795000000000,"failed":["fw"],"kills":[{"system_id":30002813,"ship_kills":4,"pod_kills":1,"npc_kills":30},{"system_id":30000142,"ship_kills":1,"pod_kills":0,"npc_kills":0}],"jumps":[{"system_id":30000142,"ship_jumps":900},{"system_id":30000144,"ship_jumps":400}],"sov":[{"system_id":30002813,"alliance_id":99000001}],"fw":[],"incursions":[{"state":"established","influence":0.5,"infested_solar_systems":[30003504]}]}"""
        private const val COST = """{"rows":[{"solar_system_id":30000142,"cost_indices":[{"activity":"manufacturing","cost_index":0.05}]}]}"""
        private const val FORGE = 10000002L
        private const val DOMAIN = 10000043L
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    private suspend fun ready() {
        bridge.loadUniverse(UNIVERSE)
        bridge.callRaw("market.meta", "{\"meta\":$META}")
        bridge.callRaw("map.live", LIVE)
        bridge.callRaw("map.costIndices", COST)
    }

    private suspend fun list(region: Long, sort: String = MapListSort.DEFAULT, dir: Int = 0): List<MapListRow> =
        MapListRow.parseAll(Json.parseToJsonElement(bridge.callRaw("map.list", MapListSort.args(region, sort, dir))))

    private fun names(rows: List<MapListRow>) = rows.map { it.name }

    @Test fun decodesTheRowsTheBridgeGivesMostKillsFirst() = runTest {
        ready()
        val rows = list(FORGE)
        assertEquals(listOf("Tama", "Jita", "Perimeter"), names(rows))
        val tama = rows[0]
        assertEquals(30002813L, tama.id); assertEquals(0.3, tama.sec, 1e-12); assertEquals(4, tama.shipKills)
        assertEquals(7.0, tama.kills24!!, 1e-12); assertEquals(30.0, tama.kills7!!, 1e-12)
        assertEquals(5, tama.belts); assertEquals(0, tama.stations); assertEquals("", tama.services); assertNull(tama.industry)
        val jita = rows[1]
        assertEquals(900, jita.jumps); assertEquals(1, jita.stations)
        assertEquals("Factory, Lab, Market", jita.services)
        assertEquals(0.05, jita.industry!!, 1e-12)
        val perimeter = rows[2]
        // No risk figures for Perimeter: the web leaves them undefined, the row holds null.
        assertNull(perimeter.kills24); assertNull(perimeter.kills7)
        assertEquals(400, perimeter.jumps); assertEquals("Market", perimeter.services); assertEquals("", perimeter.special)

        val domain = list(DOMAIN)
        assertEquals(listOf("Amarr", "Niarja"), names(domain))
        assertEquals("Incursion (established)", domain[1].special)
        assertEquals(12.0, domain[1].kills24!!, 1e-12)
    }

    @Test fun sortsByEachKeyAsTheWebDoes() = runTest {
        ready()
        assertEquals(listOf("Jita", "Perimeter", "Tama"), names(list(FORGE, MapListSort.NAME)))
        assertEquals(listOf("Tama", "Perimeter", "Jita"), names(list(FORGE, MapListSort.NAME, -1)))
        // Unknown figures sort last on the way down and first on the way up.
        assertEquals(listOf("Tama", "Jita", "Perimeter"), names(list(FORGE, MapListSort.KILLS24)))
        assertEquals(listOf("Perimeter", "Jita", "Tama"), names(list(FORGE, MapListSort.KILLS24, 1)))
        assertEquals(listOf("Jita", "Perimeter", "Tama"), names(list(FORGE, MapListSort.JUMPS)))
        assertEquals(listOf("Jita", "Perimeter", "Tama"), names(list(FORGE, MapListSort.STATIONS)))
        assertEquals(listOf("Perimeter", "Jita", "Tama"), names(list(FORGE, MapListSort.SEC)))
        assertEquals(listOf("Jita", "Perimeter", "Tama"), names(list(FORGE, MapListSort.INDUSTRY)))
        // A key the rows don't have leaves the region's own order.
        assertEquals(listOf("Jita", "Perimeter", "Tama"), names(list(FORGE, "nope")))
    }

    @Test fun headersFlipTheSortedColumnAndStartOthersInTheirOwnOrder() = runTest {
        ready()
        val rows = list(FORGE)
        assertEquals(-1, MapListSort.effectiveDir(rows, MapListSort.SHIP_KILLS, 0))
        assertEquals(1, MapListSort.effectiveDir(rows, MapListSort.NAME, 0))
        assertEquals(1, MapListSort.effectiveDir(rows, MapListSort.SPECIAL, 0))
        assertEquals(-1, MapListSort.effectiveDir(rows, MapListSort.KILLS24, 0))
        assertEquals(1, MapListSort.effectiveDir(rows, MapListSort.SHIP_KILLS, 1))
        assertEquals(-1, MapListSort.effectiveDir(rows, MapListSort.INDUSTRY, 0))
        // Domain has no cost index: with no number to go by the web sorts ascending.
        assertEquals(1, MapListSort.effectiveDir(list(DOMAIN), MapListSort.INDUSTRY, 0))

        assertEquals(MapListSort.SHIP_KILLS to 1, MapListSort.tap(rows, MapListSort.SHIP_KILLS, 0, MapListSort.SHIP_KILLS))
        assertEquals(MapListSort.SHIP_KILLS to -1, MapListSort.tap(rows, MapListSort.SHIP_KILLS, 1, MapListSort.SHIP_KILLS))
        assertEquals(MapListSort.NAME to -1, MapListSort.tap(rows, MapListSort.NAME, 0, MapListSort.NAME))
        assertEquals(MapListSort.NAME to 0, MapListSort.tap(rows, MapListSort.SHIP_KILLS, -1, MapListSort.NAME))

        // A tap's answer, sent back to the bridge, gives the flipped order.
        val (sort, dir) = MapListSort.tap(rows, MapListSort.SHIP_KILLS, 0, MapListSort.SHIP_KILLS)
        assertEquals(listOf("Perimeter", "Jita", "Tama"), names(list(FORGE, sort, dir)))
    }

    @Test fun labelsKeysAndArgsMatchTheWebTable() {
        assertEquals(10, MapListSort.COLUMNS.size)
        assertEquals("Kills 1 h", MapListSort.label(MapListSort.SHIP_KILLS))
        assertEquals("NPC stations", MapListSort.label(MapListSort.STATIONS))
        assertEquals("other", MapListSort.label("other"))
        assertTrue(MapListSort.PHONE.all { key -> MapListSort.COLUMNS.any { it.first == key } })
        assertEquals("""{"region":10000002,"sort":"kills24","dir":-1}""", MapListSort.args(FORGE, MapListSort.KILLS24, -1))
        assertEquals("5.00%", industryText(0.05))
        assertEquals("0.13%", industryText(0.00125))
        assertTrue(MapListRow.parseAll(Json.parseToJsonElement("""{"error":"x"}""")).isEmpty())
    }
}
