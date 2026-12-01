package com.echelon.eve.core.chain

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import kotlin.time.measureTime

/**
 * The chain's calls over the bundled planners in QuickJS on the JVM (the same quickjs-kt desktop build PlannerBridgeTest uses): the bridge
 * answers equal chain.js and route.js, and the budgets of NFR-03 and D-26 hold. The timings are printed so CI records them (T-S06-06);
 * the limits are the spec's, with the 2x margin on the parse that S06 asks for on CI hardware.
 */
class ChainBridgeTest {
    companion object {
        private lateinit var bridge: PlannerBridge
        private lateinit var engine: BridgeChainEngine
        private const val NOW = 1_800_000_000_000L
        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()); engine = BridgeChainEngine(bridge) }
        @AfterClass @JvmStatic fun close() = bridge.close()

        private fun j(n: Int) = 31_000_000L + n

        /** 300 systems and 600 links (the caps of MC-07): a spine, two kinds of shortcut and three more, as a snapshot in the wire form. */
        fun fullChain(): String {
            val systems = (1..300).joinToString(",") { """{"id":${j(it)},"x":${(it % 20) * 14},"y":${(it / 20) * 6},"at":1,"name":"S$it","labels":["a"]}""" }
            val pairs = (1..299).map { it to it + 1 } + (1..298).map { it to it + 2 } + (1..3).map { it to it + 3 }
            val links = pairs.joinToString(",") { (a, b) -> """{"id":"${j(a)}-${j(b)}-0","a":${j(a)},"b":${j(b)},"type":"wormhole","wh":"C247","born":1,"timeAt":1,"at":1,"mass":"half"}""" }
            val sigs = (1..60).joinToString(",") { s -> """[${j(s)},[${(0 until 10).joinToString(",") { """{"id":"${'A' + it}${'A' + it}${'A'}-${(100 + s)}","kind":"sig","group":"gas","name":"Gas $it","at":1}""" }}]]""" }
            return """{"v":1,"seq":900,"epoch":0,"home":${j(1)},"hv":0,"systems":[$systems],"links":[$links],"sigs":[$sigs],"passages":[],"structs":[],"tomb":{},"ops":[],"pend":{}}"""
        }
    }

    private fun signatureRows(n: Int) = (0 until n).joinToString("\n") { i ->
        val id = "${'A' + i % 26}${'A' + i / 26 % 26}${'A' + i / 676 % 26}-${(100 + i % 900)}"
        "$id\tCosmic Signature\t${if (i % 3 == 0) "Gas Site" else "Wormhole"}\t${if (i % 3 == 0) "Barren Perimeter Reservoir" else "Unstable Wormhole"}\t${i % 100}.${i % 10}%\t${i % 14}.5 AU"
    }

    @Test fun quickJsParseOf500RowsIsUnder100msWithA2xMargin() = runBlocking {
        val text = signatureRows(500)
        val args = buildJsonObject { put("text", text) }
        var rows = 0
        bridge.call("sigs.parse", args) // warm up: the first call compiles the module's regexes
        val best = (1..5).minOf { measureTime { rows = (bridge.call("sigs.parse", args).jsonObject.getValue("rows") as JsonArray).size }.inWholeMicroseconds } / 1000.0
        println("Chain bridge: sigs.parse of 500 rows in QuickJS: %.1f ms (budget 100 ms, CI limit 200 ms)".format(best))
        assertEquals(500, rows)
        assertTrue("parse took $best ms", best < 200)
    }

    @Test fun deltaApplyIsUnder16msAndColdLoadAt300And600IsUnder500ms() = runBlocking {
        val snapshot = fullChain()
        var loaded: ChainLoaded? = null; var view: ChainView? = null
        val cold = measureTime { loaded = engine.load(snapshot, emptyList(), NOW, null); view = engine.view(NOW) }.inWholeMicroseconds / 1000.0
        println("Chain bridge: cold load of 300 systems / 600 links (fromSnapshot, view and the Kotlin decode): %.1f ms (budget 500 ms)".format(cold))
        assertEquals(300, loaded!!.systems); assertEquals(600, loaded!!.links); assertEquals(300, view!!.systems.size); assertEquals(600, view!!.links.size); assertEquals(600, view!!.sigs.size)
        assertTrue("cold load took $cold ms", cold < 500)

        val times = (1..8).map { i ->
            val op = buildJsonObject { put("opId", "r$i"); put("base", 900 + i - 1); put("epoch", 0); put("op", "sys.set"); put("id", j(100 + i)); put("fields", buildJsonObject { put("status", if (i % 2 == 0) "friendly" else "warning") }); put("seq", 900 + i); put("by", 2); put("at", NOW) }
            var d: ChainDelta? = null
            val ms = measureTime { d = engine.apply(listOf(op), emptyList(), NOW) }.inWholeMicroseconds / 1000.0
            assertEquals(listOf(j(100 + i)), d!!.changed.systems.map { it.id }); assertEquals((900 + i).toLong(), d!!.seq)
            ms
        }
        val best = times.min()
        println("Chain bridge: one-op delta round trip (apply, JSON, Kotlin decode): best %.2f ms, worst %.2f ms (budget 16 ms)".format(best, times.max()))
        assertTrue("delta took $best ms", best < 16)
    }

    @Test fun chainRouteBridgeReturnsTheRouteChainRouteResult() = runBlocking {
        // The gate map of PlannerBridgeTest, a J-space document and a chain with one hole from low-sec Tama into J100001.
        bridge.loadUniverse("""{"version":"u1","universe":{"systems":{"30000142":["Jita",0.946,10000002,[30000144],0,[0,0,0],[0,0],20000020],"30000144":["Perimeter",0.95,10000002,[30000142,30003504,30002813],4,[1,0,1],[4,0],20000020],"30003504":["Niarja",0.5,10000043,[30000144,30002187],3,[3,1,4],[8,4],20000322],"30002187":["Amarr",1,10000043,[30003504],0,[5,1,7],[12,6],20000322],"30002813":["Tama",0.3,10000002,[30000144],5,[2,-1,-2],[4,-5],20000021]},"regions":{}},"meta":{}}""")
        bridge.call("jspace.load", buildJsonObject { put("jspace", Json.parseToJsonElement("""{"systems":{"31000001":["J100001"]},"types":{},"version":"v1"}""")) })
        val snapshot = """{"v":1,"seq":1,"epoch":0,"home":null,"hv":0,"systems":[{"id":30002813,"x":0,"y":0,"at":1},{"id":31000001,"x":14,"y":0,"at":1}],"links":[{"id":"30002813-31000001-0","a":30002813,"b":31000001,"type":"wormhole","born":1,"timeAt":1,"at":1}],"sigs":[],"passages":[],"structs":[],"tomb":{},"ops":[],"pend":{}}"""
        engine.load(snapshot, emptyList(), NOW, null)
        // Expected: route.chainRoute(g, jspace, chain, {from: Jita, to: J100001}) under Node (route.js is the source of truth).
        val expected = """{"jumps":3,"path":[{"id":30000142,"name":"Jita"},{"id":30000144,"name":"Perimeter","via":"gate"},{"id":30002813,"name":"Tama","via":"gate"},{"id":31000001,"name":"J100001","via":"wormhole"}]}"""
        val route = bridge.call("chain.route", buildJsonObject { put("from", 30000142); put("to", 31000001) })
        assertEquals(Json.parseToJsonElement(expected), route)
        // The filter is route.js's: avoiding low-sec leaves no way in.
        val avoid = bridge.call("chain.route", buildJsonObject { put("from", 30000142); put("to", 31000001); put("filter", buildJsonObject { put("avoid", buildJsonObject { put("ls", true) }) }) })
        assertEquals(JsonPrimitive(null as String?), avoid)
        // The chain is the engine's: after a link is removed the same call finds nothing.
        engine.apply(listOf(buildJsonObject { put("opId", "x"); put("base", 1); put("epoch", 0); put("op", "link.del"); put("id", "30002813-31000001-0"); put("seq", 2); put("by", 2); put("at", NOW) }), emptyList(), NOW)
        assertEquals(JsonPrimitive(null as String?), bridge.call("chain.route", buildJsonObject { put("from", 30000142); put("to", 31000001) }))
    }

    @Test fun sigsAndSearchAnswerLikeTheirModules() = runBlocking {
        val parsed = bridge.call("sigs.parse", buildJsonObject { put("text", "ABC-123\tCosmic Signature\tWormhole\tUnstable Wormhole\t12.3%\t4.2 AU\nnot a row") }).jsonObject
        assertEquals(1, parsed.getValue("rows").jsonArray.size); assertEquals(JsonPrimitive(1), parsed.getValue("skipped"))
        val merged = bridge.call("sigs.merge", buildJsonObject { put("existing", JsonArray(emptyList())); put("rows", parsed.getValue("rows")) }).jsonObject
        assertEquals(1, merged.getValue("added").jsonArray.size)
        assertEquals(JsonPrimitive("2-1 ABC C247"), bridge.call("sigs.bookmark", buildJsonObject { put("template", "{chain} {sig3} {type}"); put("ctx", buildJsonObject { put("used", JsonArray(listOf(JsonPrimitive(2)))); put("index", 1); put("parentIndex", 2); put("sig", "ABC-123"); put("type", "C247") }) }))
    }
}
