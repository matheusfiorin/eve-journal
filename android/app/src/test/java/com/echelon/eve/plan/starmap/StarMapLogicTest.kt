package com.echelon.eve.plan.starmap

import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.model.SolarSystem
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** The Star map screen's logic without drawing: the camera, search, the opening place, and reading the bridge's answers. */
class StarMapLogicTest {
    companion object {
        // MapBridgeTest's fixture map: The Forge (Jita, Perimeter, Tama) and Domain (Niarja, Amarr).
        private const val UNIVERSE = """{"systems":{"30000142":["Jita",0.946,10000002,[30000144],0,[0,0,0],[0,0],20000020],"30000144":["Perimeter",0.95,10000002,[30000142,30003504,30002813],4,[1,0,1],[4,0],20000020],"30003504":["Niarja",0.5,10000043,[30000144,30002187],3,[3,1,4],[8,4],20000322],"30002187":["Amarr",1,10000043,[30003504],0,[5,1,7],[12,6],20000322],"30002813":["Tama",0.3,10000002,[30000144],5,[2,-1,-2],[4,-5],20000021]},"regions":{"10000002":"The Forge","10000043":"Domain"},"constellations":{"20000020":["Kimotoro",10000002]},"stations":[[60003760,30000142,7,"Jita IV - Moon 4 - Caldari Navy Assembly Plant"],[60000001,30000144,4,"Perimeter station"]]}"""
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    @Test fun fitCentresTheRegionAndLetsAPinchGoHalfFurtherOut() {
        val cam = MapCamera.fit(200f, 100f, 1000f, 1000f, pad = 100f, maxScale = 10f)
        assertEquals(4f, cam.scale, 1e-6f)
        assertEquals(500f, cam.screenX(100f), 1e-4f)
        assertEquals(500f, cam.screenY(50f), 1e-4f)
        assertEquals(2f, cam.min, 1e-6f)
        assertEquals(10f, cam.max, 1e-6f)
        // A tiny region is never blown up past maxScale.
        assertEquals(10f, MapCamera.fit(10f, 10f, 1000f, 1000f, 0f, 10f).scale, 1e-6f)
    }

    @Test fun zoomKeepsThePointUnderTheFingersAndStaysInBounds() {
        val cam = MapCamera(2f, 10f, 20f, min = 1f, max = 8f)
        val mx = cam.mapX(300f); val my = cam.mapY(400f)
        val z = cam.zoom(3f, 300f, 400f)
        assertEquals(6f, z.scale, 1e-6f)
        assertEquals(300f, z.screenX(mx), 1e-3f)
        assertEquals(400f, z.screenY(my), 1e-3f)
        assertEquals(8f, z.zoom(10f, 0f, 0f).scale, 1e-6f)
        assertEquals(1f, cam.zoom(0.01f, 0f, 0f).scale, 1e-6f)
        val c = cam.centerOn(50f, 50f, 400f, 200f, atLeast = 4f)
        assertEquals(200f, c.screenX(50f), 1e-4f); assertEquals(100f, c.screenY(50f), 1e-4f); assertEquals(4f, c.scale, 1e-6f)
        // Centring never zooms out.
        assertEquals(6f, z.centerOn(0f, 0f, 100f, 100f, atLeast = 4f).scale, 1e-6f)
    }

    @Test fun tapsFindTheNearestSystemOrLabelledExitWithinReach() {
        val cam = MapCamera(2f)
        val nodes = listOf(MapNode(1, 10f, 10f), MapNode(2, 30f, 10f))
        assertEquals(2L, cam.nearest(nodes, 58f, 22f, 24f)?.id)
        assertNull(cam.nearest(nodes, 200f, 200f, 24f))
        val exits = listOf(MapExit(2, 9, 50f, 10f, label = false, region = 7), MapExit(2, 8, 50f, 30f, label = true, region = 6))
        assertNull(cam.nearestExit(exits, 100f, 20f, 10f))
        assertEquals(8L, cam.nearestExit(exits, 100f, 58f, 10f)?.to)
        assertEquals(MapLod.Min, MapLod.of(0.5f)); assertEquals(MapLod.Low, MapLod.of(0.7f)); assertEquals(MapLod.Full, MapLod.of(1.2f))
    }

    @Test fun searchPutsExactAndPrefixMatchesFirstAndSystemsBeforeRegions() {
        val systems = listOf(
            SolarSystem(1, "Amamake", 0.4, 10, emptyList(), 0, null),
            SolarSystem(2, "Amarr", 1.0, 20, emptyList(), 0, null),
            SolarSystem(3, "Sarum Prime", 1.0, 20, emptyList(), 0, null),
            SolarSystem(4, "J123456", -1.0, 11_000_001, emptyList(), 0, null),
        )
        val regions = mapOf(10L to "Heimatar", 20L to "Domain", 30L to "Amarr Space")
        assertEquals(listOf("Amamake", "Amarr", "Amarr Space"), MapSearch.find("ama", systems, regions).map { it.name })
        assertEquals("Domain", MapSearch.find("amarr", systems, regions).first().regionName)
        assertEquals(listOf("Sarum Prime"), MapSearch.find("rum", systems, regions).map { it.name })
        assertTrue(MapSearch.find("J12", systems, regions).isEmpty())
        assertTrue(MapSearch.find("a", systems, regions).isEmpty())
        assertTrue(MapSearch.find("dom", systems, regions).single().isRegion)
    }

    @Test fun placeReadsTheSitesQueryOrABareSystem() {
        assertEquals(MapPlace(10000002, 30000142), MapPlace.parse("r=10000002&s=30000142"))
        assertEquals(MapPlace(10000043, null), MapPlace.parse("#r=10000043"))
        assertEquals(MapPlace(null, 30000142), MapPlace.parse("30000142"))
        assertEquals(MapPlace(), MapPlace.parse(null))
        assertEquals(MapPlace(), MapPlace.parse("r=abc"))
        assertEquals("r=10000002&s=30000142", MapPlace(10000002, 30000142).query())
    }

    @Test fun readsTheRegionAndPanelTheBridgeGives() = runTest {
        bridge.loadUniverse(UNIVERSE)
        val map = RegionMap.parse(Json.parseToJsonElement(bridge.callRaw("map.region", """{"region":10000002}""")))
        assertEquals("The Forge", map.name)
        assertEquals(196f, map.width, 1e-4f)
        assertEquals(listOf(30000142L, 30000144L, 30002813L), map.nodes.map { it.id })
        assertEquals(126f, map.byId.getValue(30002813).y, 1e-4f)
        assertTrue(map.edges.any { it.cross })
        val exit = map.exits.single()
        assertEquals(30003504L, exit.to); assertEquals(10000043L, exit.region); assertEquals(162.8f, exit.x, 1e-3f)

        val panel = EchelonJson.decodeFromJsonElement(SystemPanel.serializer(), Json.parseToJsonElement(bridge.callRaw("map.panel", """{"system":30000142,"here":30002187}""")))
        assertEquals("Jita", panel.name); assertEquals("Kimotoro", panel.constellation); assertEquals("The Forge", panel.regionName)
        assertEquals(listOf(30000144L), panel.gates.map { it.id })
        assertEquals(listOf("Factory", "Lab", "Market"), panel.stations.single().services)
        assertEquals(3, panel.route?.jumps)
        assertNull(panel.error)
        assertEquals("unknown-system", EchelonJson.decodeFromJsonElement(SystemPanel.serializer(), Json.parseToJsonElement(bridge.callRaw("map.panel", """{"system":1}"""))).error)
    }
}
