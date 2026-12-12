package com.echelon.eve.core.js

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.time.measureTime

/**
 * The bundled web planners running in QuickJS on the JVM (quickjs-kt's desktop build). Expected answers are the web's
 * own: the fixture map is e2e/fixtures.js UNIVERSE, and the paths were printed by route.js under Node.
 */
class PlannerBridgeTest {
    companion object {
        // Jita - Perimeter - Niarja - Amarr in high-sec, with low-sec Tama off Perimeter (e2e/fixtures.js).
        private const val FIXTURE = """{"version":"u1","universe":{"systems":{"30000142":["Jita",0.946,10000002,[30000144],0,[0,0,0],[0,0],20000020],"30000144":["Perimeter",0.95,10000002,[30000142,30003504,30002813],4,[1,0,1],[4,0],20000020],"30003504":["Niarja",0.5,10000043,[30000144,30002187],3,[3,1,4],[8,4],20000322],"30002187":["Amarr",1,10000043,[30003504],0,[5,1,7],[12,6],20000322],"30002813":["Tama",0.3,10000002,[30000144],5,[2,-1,-2],[4,-5],20000021]},"regions":{"10000002":"The Forge","10000043":"Domain"}},"meta":{}}"""
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    @Test fun exposesEveryPlannerModule() = runTest {
        val modules = bridge.modules()
        assertEquals(setOf("route", "exploration", "industry", "mining", "market", "hauling", "sell", "fit", "jobs", "orders", "planets", "dogma", "fitstats"), modules.keys)
        assertTrue("rankSystems" in modules.getValue("exploration"))
        assertTrue("planSell" in modules.getValue("sell"))
        assertTrue("route.path" in bridge.names())
    }

    @Test fun routesOnTheFixtureMapLikeTheWeb() = runTest {
        assertEquals(5, bridge.loadUniverse(FIXTURE))
        assertEquals(listOf(30000142L, 30000144L, 30003504L, 30002187L), bridge.path(30000142, 30002187))
        assertEquals(listOf(30002187L, 30003504L, 30000144L, 30002813L), bridge.path(30002187, 30002813, safe = false))
        assertEquals(mapOf(30000142L to 0, 30000144L to 1, 30003504L to 2, 30002813L to 2), bridge.within(30000142, 2))
        assertNull(bridge.path(30000142, 31000005)) // not on the map
    }

    // The cases of tests/model.test.js ("pilot titles combine an SP rank with the strongest non-flight role"), plus no title
    // without skills or before the skill groups are known, as ui/state.js summary() shows it.
    @Test fun pilotTitleMatchesTheWebsite() = runTest {
        val groups = """[{"name":"Gunnery","types":[3300]},{"name":"Spaceship Command","types":[3327]},{"name":"Production","types":[3380]},{"name":"Science","types":[3402]}]"""
        suspend fun title(skills: String) = Json.parseToJsonElement(bridge.callRaw("pilot.title", """{"skills":$skills,"groups":$groups}""")).jsonObject
        assertEquals("Rookie Warrior", title("""{"total_sp":125000,"skills":[{"skill_id":3300,"skillpoints_in_skill":90000},{"skill_id":3327,"skillpoints_in_skill":200000}]}""")["title"]!!.jsonPrimitive.content)
        val veteran = title("""{"total_sp":30000000,"skills":[{"skill_id":3380,"skillpoints_in_skill":5000000},{"skill_id":3402,"skillpoints_in_skill":4000000},{"skill_id":3300,"skillpoints_in_skill":6000000}]}""")
        assertEquals("Veteran Industrialist", veteran["title"]!!.jsonPrimitive.content)
        val lead = veteran["roles"]!!.jsonArray.first().jsonObject // model.js pilotRoles under Node: industry, 9M SP, 0.6 of all
        assertEquals("industry", lead["role"]!!.jsonPrimitive.content)
        assertEquals(9_000_000.0, lead["sp"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(0.6, lead["share"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals("Seasoned Pilot", title("""{"total_sp":6000000,"skills":[{"skill_id":3327,"skillpoints_in_skill":6000000}]}""")["title"]!!.jsonPrimitive.content)
        assertEquals("Rookie Capsuleer", title("""{"total_sp":0,"skills":[]}""")["title"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, title("null")["title"])
        val noGroups = Json.parseToJsonElement(bridge.callRaw("pilot.title", """{"skills":{"total_sp":30000000,"skills":[{"skill_id":3300,"skillpoints_in_skill":6000000}]},"groups":[]}""")).jsonObject
        assertEquals(JsonNull, noGroups["title"])
    }

    @Test fun aNewEdenSizedMapLoadsAndRoutesQuickly() = runTest {
        // 8,000 systems (New Eden has about 8,400 with gates): a ring of constellations with long chords.
        val n = 8000
        val systems = (0 until n).joinToString(",") { i ->
            val links = listOf((i + 1) % n, (i + n - 1) % n) + if (i % 10 == 0) listOf((i + 500) % n, (i + n - 500) % n) else emptyList()
            "\"${30000000 + i}\":[\"S$i\",${if (i % 7 == 0) 0.3 else 0.8},${10000000 + i / 100},[${links.joinToString(",") { "${30000000 + it}" }}],0]"
        }
        val doc = "{\"version\":\"big\",\"universe\":{\"systems\":{$systems}},\"meta\":{}}"
        var loaded = 0
        val load = measureTime { loaded = bridge.loadUniverse(doc) }
        var path: List<Long>? = null
        val route = measureTime { path = bridge.path(30000000, 30004000, safe = false) }
        println("Planner bridge: ${doc.length / 1024} kB universe loaded in $load, a cross-map route in $route (${path?.size} systems)")
        assertEquals(n, loaded)
        assertEquals(8, path!!.size - 1) // 4,000 systems round the ring: eight 500-system chords (route.js under Node agrees)
        assertTrue("loading took $load", load.inWholeSeconds < 10)
        bridge.loadUniverse(FIXTURE)
    }

    /**
     * The Crew map (android/js/plan/crew.js): plan-fixture.json holds four crew.plan calls (two pilots sharing everything;
     * a wingmate who doesn't share; no market loaded; one pilot) with what the bundle answers under Node, and
     * tests/android-crew.test.js pins those answers to the website's own Crew map. Each runs in a fresh engine with
     * what its case has loaded: the fixture map, and for "market" its meta and order book too.
     */
    @Test fun crewMapAnswersLikeTheWebsite() = runTest {
        val fixture = Json.parseToJsonElement(File("src/test/resources/plan-fixture.json").readText()).jsonObject
        val calls = fixture.getValue("crew").jsonArray
        assertEquals(4, calls.size)
        for (c in calls) {
            val o = c.jsonObject
            val label = o.getValue("label").jsonPrimitive.content
            PlannerBridge(File("src/main/assets/planners.js").readText()).use { engine ->
                engine.callRaw("universe.load", "{\"universe\":${fixture.getValue("universe")}}")
                if (o.getValue("load").jsonPrimitive.content == "market") {
                    engine.callRaw("market.meta", "{\"meta\":${fixture.getValue("meta")}}")
                    engine.callRaw("market.book", "{\"regions\":${fixture.getValue("regions")}}")
                }
                assertJson(label, o.getValue("expected"), engine.call("crew.plan", o.getValue("args")))
            }
        }
    }

    /** Same JSON; numbers may differ in the last bits (QuickJS's Math and V8's can round apart), text and shape may not. */
    private fun assertJson(path: String, expected: JsonElement, actual: JsonElement) {
        when (expected) {
            is JsonObject -> {
                assertTrue("$path: expected an object, got $actual", actual is JsonObject)
                val a = actual as JsonObject
                assertEquals("$path: keys", expected.keys, a.keys)
                for ((k, v) in expected) assertJson("$path.$k", v, a.getValue(k))
            }
            is JsonArray -> {
                assertTrue("$path: expected an array, got $actual", actual is JsonArray)
                val a = actual as JsonArray
                assertEquals("$path: size", expected.size, a.size)
                expected.forEachIndexed { i, v -> assertJson("$path[$i]", v, a[i]) }
            }
            is JsonPrimitive -> {
                val a = actual as? JsonPrimitive
                if (!expected.isString && expected.doubleOrNull != null && a != null && !a.isString && a.doubleOrNull != null) {
                    assertEquals(path, expected.double, a.double, 1e-9 * maxOf(1.0, abs(expected.double)))
                } else assertEquals(path, expected, actual)
            }
        }
    }
}
