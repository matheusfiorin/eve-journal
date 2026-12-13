package com.echelon.eve.plan.crew

import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.model.AssetSummary
import com.echelon.eve.core.model.Operation
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.PrivatePilot
import com.echelon.eve.core.model.PublicPilot
import com.echelon.eve.core.model.Ship
import com.echelon.eve.core.model.Skill
import com.echelon.eve.core.model.SkillQueueItem
import com.echelon.eve.core.model.Skills
import com.echelon.eve.core.model.WingPilot
import com.echelon.eve.nav.Destination
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Crew screen without drawing: crew.plan's answers (plan-fixture.json, pinned to the website by
 * tests/android-crew.test.js) read into the screen's model, the destinations, the screen's words, and the loader's input.
 */
class CrewLogicTest {
    companion object {
        private val calls = (Json.parseToJsonElement(CrewLogicTest::class.java.getResource("/plan-fixture.json")!!.readText()) as JsonObject).getValue("crew").jsonArray
        /** The four fixture answers: two pilots sharing, a wingmate not sharing, no market, one pilot. */
        val answers: List<CrewPlan> = calls.map { crewPlan(it.jsonObject.getValue("expected")) }
        private const val NOW = 1_795_000_000_000L
    }

    @Test fun twoPilotsSharingReadAsTheSiteShowsThem() {
        val p = answers[0]
        assertTrue(p.ready && p.live)
        assertNull(p.partial)
        assertEquals(listOf("hauling", "industry", "mining", "trade", "combat", "exploration"), p.activities.map { it.key })
        val hauling = p.activities[0]
        assertEquals(74, hauling.score)
        assertEquals("Ready", hauling.word)
        assertEquals("", hauling.tier) // every activity in one tier: the word is dropped
        assertEquals(listOf("Skills", "Ships", "Wallet", "Right now"), hauling.parts.map { it.label })
        assertEquals("165k ISK hauling Tritanium to Amarr", hauling.parts.last().note)
        assertEquals(CrewBring("decxus", "ship", "Decxus owns a Tayra", 649), hauling.brings[0])
        assertEquals("wing", hauling.brings[3].pilot)
        assertEquals("Open training", hauling.stronger.button)
        assertEquals(CrewDest("Fly", "skills"), hauling.stronger.plan)
        assertEquals(CrewDest("Plan", "haul"), hauling.plan)
        assertEquals(listOf("hauling", "industry", "mining"), p.tonight.map { it.key })
        assertEquals("Decxus owns a Tayra · Decxus: Caldari Industrial III", p.tonight[0].reason)
        val group = p.plan!!
        assertEquals("Decxus hauls the ore to market, while Fiofka mines Veldspar at Perimeter.", group.sentence)
        assertEquals(mapOf("fiofka" to listOf("Miner"), "decxus" to listOf("Hauler")), group.roles)
        assertEquals(CrewDest("Plan", "mining"), group.session)
        assertEquals(443_800_000.0, p.worth.total!!, 0.0)
        assertEquals(18_000_000.0, p.worth.sp!!, 0.0)
        assertEquals(listOf("Ship", "Material", "Charge"), p.worth.groups.map { it.cat })
        assertEquals(CrewHolding(605, 1, 20_000_000.0, "Decxus", CrewDest("Fly", "items", "605")), p.worth.groups[0].rows[0])
        assertEquals(listOf("Fiofka", "Decxus"), p.pilots.map { it.name })
        assertEquals(Pilot.Decxus.id, p.idOf("Decxus"))
        assertEquals(Pilot.Fiofka.id, p.idOf("fiofka"))
        assertNull(p.idOf("wing"))
        assertEquals("Seasoned Industrialist", p.pilots[0].title)
        assertEquals("Industry", p.pilots[0].roles!![0].label)
    }

    @Test fun aWingmateNotSharingLeavesThePartialNoteAndIsNotCounted() {
        val p = answers[1]
        assertEquals("Based on Fiofka’s sheet only. Decxus’s ships and assets aren’t shared yet.", p.partial)
        assertEquals(listOf("Decxus"), p.worth.missing)
        val decxus = p.worth.pilots.first { it.name == "Decxus" }
        assertNull(decxus.worth)
        assertEquals("adds 6,000,000 skill points", addsLine(decxus))
        assertTrue(p.activities.all { it.confidence == "partial" })
        assertEquals("Ready", p.activities[0].tier)
        assertEquals("Not counted yet: Decxus. Wallet and assets appear after connecting with the asset permission and wingmate sharing.", missingNote(p.worth.missing, "Fiofka"))
        assertEquals("Not counted yet: Decxus. Wallet and assets appear after connecting with the asset permission.", missingNote(p.worth.missing, "Decxus"))
        assertNull(missingNote(emptyList(), "Fiofka"))
    }

    @Test fun withoutTheMarketThereIsNoRightNow() {
        val p = answers[2]
        assertFalse(p.live)
        assertNull(p.start)
        assertTrue(p.activities.all { a -> a.parts.none { it.key == "opportunity" } })
        assertEquals("Readiness from skills, ships and wallets; live picks load with the market.", crewStatus(p.live, null, NOW))
        assertEquals("Readiness from skills, ships and wallets; the live picks didn’t load.", crewStatus(false, null, NOW, marketFailed = true))
        assertEquals("Readiness from live market data, 12 min old", crewStatus(true, NOW - 12 * 60_000L, NOW))
        assertEquals("Readiness from live market data, 1 min old", crewStatus(true, NOW - 5_000L, NOW))
        assertEquals("Readiness from live market data, just loaded", crewStatus(true, null, NOW))
    }

    @Test fun onePilotPlansAlone() {
        val p = answers[3]
        assertEquals("Fiofka mines Veldspar at Perimeter.", p.plan!!.sentence)
        assertEquals(1, p.pilots.size)
        assertEquals("Nobody’s set up for hauling yet. The quickest start: Fiofka trains Caldari Industrial I.", p.activities.last().why)
    }

    @Test fun theSitesTabsOpenTheAppsScreens() {
        assertEquals(CrewTarget(Destination.Plan, "haul", null), crewTarget(CrewDest("Plan", "haul")))
        assertEquals(CrewTarget(Destination.Plan, "mining", "ship=17480"), crewTarget(CrewDest("Plan", "mining", "ship=17480")))
        // The Pilot tab's screens open at their own routes, not through the old Fly alias.
        assertEquals(CrewTarget(Destination.Pilot, "skills", null), crewTarget(CrewDest("Fly", "skills")))
        assertEquals(CrewTarget(Destination.Pilot, "items", "605"), crewTarget(CrewDest("Fly", "items", "605")))
        assertEquals(CrewTarget(Destination.Fly, "wing", null), crewTarget(CrewDest("Fly", "wing")))
        assertNull(crewTarget(CrewDest("Wing", "crew")))
        assertNull(crewTarget(null))
        // Every place the fixture answers point to is one of those.
        for (p in answers) {
            val dests = p.activities.flatMap { listOfNotNull(it.plan, it.stronger.plan) } + p.tonight.mapNotNull { it.plan } +
                listOfNotNull(p.plan?.session) + p.worth.groups.flatMap { g -> g.rows.mapNotNull { it.plan } }
            assertTrue(dests.isNotEmpty())
            dests.forEach { d -> assertTrue("$d opens a screen", crewTarget(d)?.destination in setOf(Destination.Plan, Destination.Pilot)) }
        }
    }

    @Test fun theScreensWords() {
        val mining = answers[0].activities.first { it.key == "mining" }
        assertEquals("Mining · 68 · Ready", sheetTitle(mining))
        assertEquals("Mining, readiness 68, Ready, 9 contributors", readinessDescription(mining))
        assertEquals("Industry 68% · Flight 20%", rolesLegend(answers[0].pilots[0].roles))
        assertEquals("", rolesLegend(null))
        assertEquals("×200,000 · Fiofka", ownedLine(CrewHolding(34, 200_000, 1e6, "Fiofka")))
        assertEquals("adds 122M ISK and 12,000,000 skill points", addsLine(CrewPilotWorth("Fiofka", worth = 121_800_000.0, sp = 12_000_000.0)))
    }

    @Test fun whatWeOwnShowsFiveThenAll() {
        val groups = answers[0].worth.groups // Ship ×3, Material ×2, Charge ×1
        val five = ownedLines(groups, all = false)
        assertEquals(listOf("Ship", "605", "649", "32880", "Material", "34", "35"), five.map { if (it is OwnedLine.Header) it.cat else (it as OwnedLine.Item).holding.type.toString() })
        val all = ownedLines(groups, all = true)
        assertEquals(6, all.count { it is OwnedLine.Item })
        assertEquals(OwnedLine.Header("Charge"), all[all.size - 2])
        assertEquals(6, ownedCount(groups))
        assertTrue(ownedLines(emptyList(), all = false).isEmpty())
    }

    // The loader's input: what each pilot brings, as ui/state.js summary(p) reads them.

    private val skills = Skills(totalSp = 5_000_000, skills = listOf(Skill(3386, 4, 4, 250_000), Skill(3380, 5, 5, 1_280_000)))
    private val summary = AssetSummary(items = 3, locations = 1, types = listOf(listOf(34L, 1_000L), listOf(32880L, 1L), listOf(99L, 5L)))
    private val prices = mapOf(34L to 5.0, 32880L to 300_000.0)

    private fun own(pilot: Pilot) = PilotState(pilot, connected = true, private = PrivatePilot(pilot.id, pilot.displayName, expires = NOW, skills = skills,
        queue = listOf(SkillQueueItem(3386, 5, 0, finishDate = "2026-12-12T00:00:00Z")),
        operations = mapOf(
            "wallet" to Operation(permission = true, value = JsonPrimitive(2_000_000.0)),
            "assets" to Operation(permission = true, value = Json.parseToJsonElement("""{"items":3,"locations":1,"truncated":false,"types":[[34,1000],[32880,1],[99,5]]}""")),
            "ship" to Operation(permission = true, value = Json.parseToJsonElement("""{"ship_type_id":32880,"ship_name":"Rocky","ship_item_id":1}""")),
            "location" to Operation(permission = true, value = Json.parseToJsonElement("""{"solar_system_id":30000144}""")),
        )))

    @Test fun ownDataWinsOverTheWingSummary() {
        val wing = WingPilot(Pilot.Fiofka.id, "Fiofka", sharing = true, shareLevel = 2, wallet = 1.0, assets = AssetSummary(types = listOf(listOf(35L, 1L))), ship = Ship(605))
        val s = crewSource(own(Pilot.Fiofka), wing)!!
        assertTrue(s.shares)
        assertEquals(2_000_000.0, s.wallet!!, 0.0)
        assertEquals(summary, s.assets)
        assertEquals(32880L, s.ship)
        assertEquals(30000144L, s.location)
        assertEquals(1, s.queue.size)
    }

    @Test fun aWingmateIsReadFromTheWingOnlyWhenTheyShare() {
        val shared = WingPilot(Pilot.Decxus.id, "Decxus", sharing = true, shareLevel = 2, skills = skills, wallet = 3e6, assets = summary, ship = Ship(649))
        val s = crewSource(PilotState(Pilot.Decxus), shared)!!
        assertEquals(3e6, s.wallet!!, 0.0)
        assertEquals(649L, s.ship)
        val quiet = crewSource(PilotState(Pilot.Decxus, public = PublicPilot(Pilot.Decxus.id, "Decxus", skills = skills)), shared.copy(sharing = false))!!
        assertFalse(quiet.shares)
        assertEquals(skills, quiet.skills)
        assertNull(quiet.wallet); assertNull(quiet.assets); assertNull(quiet.ship)
        // Nothing at all known of a pilot: left out, so the plan doesn't count an empty sheet.
        assertNull(crewSource(PilotState(Pilot.Decxus), null))
    }

    @Test fun holdingsAreValuedAtAveragePricesMostValuableFirst() {
        val h = holdingsOf(summary, prices)
        assertEquals(listOf(32880L, 34L, 99L), h.map { it.type })
        assertEquals(300_000.0, h[0].value, 0.0)
        assertEquals(5_000.0, h[1].value, 0.0)
        assertEquals(0.0, h[2].value, 0.0) // no price: 0, as model.js assetHoldings
    }

    @Test fun costIndicesReadAsCrewPlanTakesThem() {
        val rows = Json.parseToJsonElement("""[{"solar_system_id":30000142,"cost_indices":[{"activity":"manufacturing","cost_index":0.02},{"activity":"researching_material_efficiency","cost_index":0.01}]},{"bad":1}]""") as JsonArray
        val got = costIndexRows(rows)
        assertEquals(setOf(30000142L), got.keys)
        assertEquals(0.02, got.getValue(30000142L).getValue("manufacturing").jsonPrimitive.content.toDouble(), 0.0)
    }

    @Test fun theInputPutsTheFlyingPilotFirstWithHoldingsOnlyWhenShared() {
        val fiofka = crewSource(own(Pilot.Fiofka), null)!!
        val decxus = crewSource(PilotState(Pilot.Decxus, public = PublicPilot(Pilot.Decxus.id, "Decxus", skills = skills)), WingPilot(Pilot.Decxus.id, "Decxus", sharing = false))!!
        val args = crewArgs(Pilot.Fiofka, listOf(fiofka, decxus), prices, CrewLookups(names = mapOf(34L to "Tritanium", 3380L to "Industry"), categories = mapOf(32880L to "Ship")))
        assertEquals("Fiofka", args.getValue("me").jsonPrimitive.content)
        val ps = args.getValue("pilots").jsonArray.map { it.jsonObject }
        assertEquals(listOf("Fiofka", "Decxus"), ps.map { it.getValue("name").jsonPrimitive.content })
        assertEquals(3, ps[0].getValue("holdings").jsonArray.size)
        assertEquals("32880", ps[0].getValue("holdings").jsonArray[0].jsonObject.getValue("type").jsonPrimitive.content)
        assertFalse("holdings" in ps[1])
        assertEquals("false", ps[1].getValue("sharing").jsonPrimitive.content)
        assertEquals("3386", ps[0].getValue("queue").jsonArray[0].jsonObject.getValue("skill_id").jsonPrimitive.content)
        assertEquals("Ship", args.getValue("categories").jsonObject.getValue("32880").jsonPrimitive.content)
        assertEquals(setOf("3380"), args.getValue("skillNames").jsonObject.keys)
    }

    /** The loader's input through the real bundle: no map loaded, so the wing is scored without live picks. */
    @Test fun theInputRunsThroughCrewPlan() = runTest {
        val fiofka = crewSource(own(Pilot.Fiofka), null)!!
        val args = crewArgs(Pilot.Fiofka, listOf(fiofka), prices, CrewLookups(categories = mapOf(32880L to "Ship", 34L to "Material")))
        PlannerBridge(File("src/main/assets/planners.js").readText()).use { bridge ->
            val p = crewPlan(bridge.call("crew.plan", args))
            assertTrue(p.ready)
            assertFalse(p.live)
            assertEquals(6, p.activities.size)
            assertEquals(3, p.tonight.size)
            // Wallet plus the summary at average prices: 2M + 300k + 5k.
            assertEquals(2_305_000.0, p.worth.total!!, 1e-6)
            assertEquals("Ship", p.worth.groups[0].cat)
            assertEquals("Fiofka mines the nearest quiet belt.", p.plan!!.sentence)
        }
    }

    /** The skill groups go as SkillGroups.json() sends them, the array pilot.title takes; with them the pilot has a title. */
    @Test fun theSkillGroupsGoAsTheArrayPilotTitleTakes() = runTest {
        val fiofka = crewSource(own(Pilot.Fiofka), null)!!
        val groups = Json.parseToJsonElement("""[{"name":"Resource Processing","types":[3386]},{"name":"Production","types":[3380]}]""") as JsonArray
        val args = crewArgs(Pilot.Fiofka, listOf(fiofka), prices, CrewLookups(groups = groups))
        assertEquals(groups, args.getValue("groups"))
        PlannerBridge(File("src/main/assets/planners.js").readText()).use { bridge ->
            val p = crewPlan(bridge.call("crew.plan", args))
            assertEquals("Seasoned Industrialist", p.pilots[0].title) // model.js pilotTitle under Node, as pilot.title gives it
            assertEquals("industry", p.pilots[0].roles!!.first().role)
            // Before the groups are known: no title, as the site shows none until loadSkillGroups().
            assertNull(crewPlan(bridge.call("crew.plan", crewArgs(Pilot.Fiofka, listOf(fiofka), prices, CrewLookups()))).pilots[0].title)
        }
    }

    /** No ESI prices and no goals (both failed to load): the map still comes, holdings at 0 ISK, no goal milestones. */
    @Test fun missingPricesAndGoalsStillGiveAPlan() = runTest {
        val fiofka = crewSource(own(Pilot.Fiofka), null)!!
        PlannerBridge(File("src/main/assets/planners.js").readText()).use { bridge ->
            val p = crewPlan(bridge.call("crew.plan", crewArgs(Pilot.Fiofka, listOf(fiofka), emptyMap(), CrewLookups())))
            assertTrue(p.ready)
            assertEquals(6, p.activities.size)
            assertEquals(2_000_000.0, p.worth.total!!, 1e-6) // the wallet alone: every holding is worth 0 without prices
            // crew.js takes a null like a missing input.
            val nulls = Json.parseToJsonElement("""{"me":"Fiofka","pilots":null,"names":null,"categories":null,"groups":null,"skillNames":null,"adjusted":null,"costIndices":null,"goals":null}""")
            val empty = crewPlan(bridge.call("crew.plan", nulls))
            assertFalse(empty.ready)
            assertTrue(empty.activities.isEmpty())
        }
    }
}
