package com.echelon.eve.plan

import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.timers.Harvest
import com.echelon.eve.fly.timers.MiningGroup
import com.echelon.eve.fly.timers.MiningProfile
import com.echelon.eve.plan.mine.MineResult
import com.echelon.eve.plan.mine.WhSell
import com.echelon.eve.plan.mine.mineStarts
import com.echelon.eve.plan.mine.minerJson
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.test.runTest
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** Plan → Mine through the bridge on the fixture market; expected values are Node's for the same call. */
class MineTest {
    companion object {
        private lateinit var bridge: PlannerBridge
        @BeforeClass @JvmStatic fun load() = runTest { bridge = PlanFixture.bridge() }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    @Test fun ranksBeltsLikeTheWeb() = runTest {
        val args = """{"from":30000142,"maxJumps":5,"lowsec":true,
            "me":{"name":"Fiofka","skills":{"skills":[{"skill_id":3386,"active_skill_level":4,"trained_skill_level":4},{"skill_id":32918,"active_skill_level":1,"trained_skill_level":1}]},
                "location":30000142,"ship":32880,"ledger":{"permission":true,"value":[{"date":"2026-11-20","quantity":1000,"solar_system_id":30000144,"type_id":1230}]}},
            "mate":{"name":"Decxus","location":30002813}}"""
        val r = EchelonJson.decodeFromString(MineResult.serializer(), bridge.callRaw("mine.plan", args))
        val me = r.me!!
        assertTrue(r.priced)
        assertFalse(r.ice.ready); assertTrue(r.gas.fields.isEmpty()) // the fixture's metadata lists no ice or gas
        assertEquals("Venture", me.ship.name); assertTrue(me.ship.current); assertEquals(302.4, me.ship.rate, 1e-9)
        assertEquals(listOf("Tama", "Perimeter", "Niarja"), me.sites.map { it.system.name })
        assertEquals(5630797.47, me.sites[0].iskHour, 0.01)
        assertEquals("Kernite", me.sites[0].ores[0].name); assertEquals("raw", me.sites[0].ores[0].how); assertEquals(385.4167, me.sites[0].ores[0].perM3, 1e-4)
        assertEquals("same", r.together?.kind); assertEquals("Tama", r.together?.system?.name)
        assertEquals(listOf("Covetor", "Retriever", "Procurer", "Venture"), r.ships.map { it.name })
        assertFalse(r.ships[0].flyable); assertEquals("Mining Barge I", r.ships[0].needs)
        assertEquals(listOf("Astrogeology", "Mining Barge", "Reprocessing"), r.train.map { it.name })
        assertEquals(listOf("Kernite", "Pyroxeres", "Veldspar"), r.ores.map { it.name })
        assertEquals("ok", r.ledgers.me?.state); assertEquals(100.0, r.ledgers.me!!.m3, 1e-9); assertEquals(19425.0, r.ledgers.me!!.isk, 1e-6)
        assertEquals("not-shared", r.ledgers.mate?.state)
        assertEquals(3, r.mate?.sites?.size)
    }

    @Test fun wormholeGasFromTheFitInJSpace() = runTest {
        val args = """{"from":30000142,"me":{"name":"Fiofka","location":31000005,"fit":{"kind":"gas","ship":"Prospect","summary":"2× Gas Cloud Scoop II","perMinute":60,"hold":5000}}}"""
        val w = EchelonJson.decodeFromString(MineResult.serializer(), bridge.callRaw("mine.plan", args)).wormholeGas
        assertTrue(w.show); assertTrue(w.inWormhole); assertEquals(15.0, w.sleepersMinutes, 1e-9)
        assertEquals("Prospect", w.ship?.name); assertTrue(w.ship!!.fromFit); assertEquals(60.0, w.ship!!.rate, 1e-9)
        assertEquals(9, w.sites.size)
        // The fixture's metadata prices no Fullerite: every site is unpriced, so they come in name order.
        assertEquals("Barren Perimeter Reservoir", w.sites[0].name); assertFalse(w.sites[0].priced)
        assertEquals(900.0, w.sites[0].before.m3, 1e-9); assertEquals(900.0, w.sites[0].before.seconds, 1e-9)
        assertEquals(listOf("Fullerite-C60", "Fullerite-C50"), w.sites[0].clouds.map { it.name })
    }

    @Test fun theSellComparisonDecodesAsThePlannerWritesIt() {
        // mine.plan's wormholeGas.sell on a Thera buy order for 100 C320 and Jita's deeper book (tests/android-mine.test.js shape).
        val json = """{"read":"2026-12-12T12:00:00.000Z","site":"Instrumental Core Reservoir","m3":900,"thera":{"isk":4162500,"short":true,"priced":true},"jita":{"isk":8325000,"short":false,"priced":true},"gain":4162500,"pick":"jita","routeKnown":true,"route":{"exit":{"id":30003504,"name":"Niarja","sec":0.5,"region":10000043},"jumps":2,"lowsec":false,"size":"large","hours":14},"gases":[{"name":"Fullerite-C320","thera":{"perUnit":41625,"units":100,"perM3":8325},"jita":{"perUnit":46250,"units":1000000,"perM3":9250}}]}"""
        val s = EchelonJson.decodeFromString(WhSell.serializer(), json)
        assertEquals("jita", s.pick); assertTrue(s.thera.short); assertEquals(4_162_500.0, s.gain, 1e-6)
        assertEquals("Niarja", s.route?.exit?.name); assertEquals(2, s.route?.jumps); assertEquals(14.0, s.route?.hours ?: 0.0, 1e-9)
        assertEquals(100.0, s.gases.single().thera!!.units, 1e-9)
    }

    @Test fun theCompressedOptionDecodes() {
        val json = """{"site":"Instrumental Core Reservoir","m3":900,"compressed":{"thera":{"isk":0,"short":false,"priced":false,"missing":["Fullerite-C320"]},"jita":{"isk":9990000,"short":false,"priced":true,"missing":[]},"m3":90,"best":1665000},"gases":[{"name":"Fullerite-C320","jitaComp":{"perUnit":55500,"units":1000000}}]}"""
        val s = EchelonJson.decodeFromString(WhSell.serializer(), json)
        assertEquals(90.0, s.compressed!!.m3, 1e-9); assertEquals(listOf("Fullerite-C320"), s.compressed!!.thera.missing)
        assertEquals(55_500.0, s.gases.single().jitaComp!!.perUnit, 1e-9)
    }

    @Test fun noTheraMarketMeansNoSellComparison() = runTest {
        // The fixture's metadata has no meta.thera (the pipeline has not read Thera): the card shows no comparison.
        val args = """{"from":30000142,"me":{"name":"Fiofka","location":31000005,"fit":{"kind":"gas","ship":"Prospect","perMinute":60,"hold":5000}},"signatures":[]}"""
        assertEquals(null, EchelonJson.decodeFromString(MineResult.serializer(), bridge.callRaw("mine.plan", args)).wormholeGas.sell)
    }

    @Test fun theStartIsWhereThePilotIsEvenInAWormhole() {
        // In Thera (not on the map, so no map name): Thera first, then every hub; Jita is not picked for them.
        assertEquals(listOf(31000005L to "Thera · here", 30000142L to "Jita"), mineStarts(31000005, null).take(2))
        assertEquals(31000123L to "J123456 · here", mineStarts(31000123, "J123456").first())
        assertEquals(31000123L to "Wormhole · here", mineStarts(31000123, null).first())
        // In known space with a name, that system; at a hub, the hub once; unknown, the hubs alone.
        assertEquals(30000144L to "Perimeter · here", mineStarts(30000144, "Perimeter").first())
        assertEquals(1, mineStarts(30000142, "Jita").count { it.first == 30000142L })
        assertEquals(30000142L to "Jita", mineStarts(null, null).first())
        assertEquals(30000142L to "Jita", mineStarts(30000144, null).first())
    }

    @Test fun minerJsonCarriesTheFitsMiningProfile() {
        val scoops = MiningGroup(Harvest.Gas, 60459, "Gas Cloud Scoop II", 2, 2, 40_000.0, 20.0)
        val fit = MiningProfile("Prospect", listOf(scoops), Harvest.Gas, 40_000, 40.0, 60.0, 5000.0, 5_000_000, "Ore hold")
        val o = minerJson(Pilot.Fiofka, null, null, fit)["fit"]!!.jsonObject
        assertEquals("gas", o["kind"]!!.jsonPrimitive.content); assertEquals("Prospect", o["ship"]!!.jsonPrimitive.content)
        assertEquals("2× Gas Cloud Scoop II", o["summary"]!!.jsonPrimitive.content)
        assertEquals(60.0, o["perMinute"]!!.jsonPrimitive.double, 1e-9); assertEquals(5000.0, o["hold"]!!.jsonPrimitive.double, 1e-9)
        assertFalse("fit" in minerJson(Pilot.Fiofka, null, null, null))
        assertFalse("estimated" in o)
        assertTrue(minerJson(Pilot.Fiofka, null, null, fit, estimated = true)["fit"]!!.jsonObject["estimated"]!!.jsonPrimitive.boolean)
    }
}
