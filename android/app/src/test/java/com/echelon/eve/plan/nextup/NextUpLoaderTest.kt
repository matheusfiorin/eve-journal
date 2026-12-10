package com.echelon.eve.plan.nextup

import com.echelon.eve.core.api.Problem
import com.echelon.eve.core.data.MarketRepository
import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.model.IndustryJob
import com.echelon.eve.core.model.MarketData
import com.echelon.eve.core.model.MarketSnapshot
import com.echelon.eve.core.model.Operation
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.PrivatePilot
import com.echelon.eve.core.model.PublicPilot
import com.echelon.eve.core.model.SkillQueueItem
import com.echelon.eve.core.model.WingPilot
import com.echelon.eve.core.nextup.NextUpMarket
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** How NextUpLoader reads each pilot (their own snapshot wins over the wing's) and the market, then the rows that come of it. */
class NextUpLoaderTest {
    companion object {
        const val NOW = 1_795_000_000_000L
        private val OWN_JOBS = Json.parseToJsonElement("""[{"job_id":1,"activity_id":5,"blueprint_type_id":2455,"product_type_id":2454,"runs":2,"status":"active","start_date":"2026-11-18T08:06:40Z","end_date":"2026-11-18T10:06:40Z"}]""").jsonArray
        private val WING_JOB = IndustryJob(2, 1, 2457, productTypeId = 2456, startDate = "2026-11-18T08:06:40Z", endDate = "2026-11-18T14:06:40Z")
        private val QUEUE = listOf(SkillQueueItem(3300, 4, startDate = "2026-11-18T09:06:40Z", finishDate = "2026-11-18T16:06:40Z"))
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()

        private fun own(p: Pilot, queue: List<SkillQueueItem> = QUEUE, jobs: Operation? = Operation(value = OWN_JOBS)) =
            PilotState(p, connected = true, private = PrivatePilot(p.id, p.displayName, expires = 0, queue = queue, operations = listOfNotNull(jobs?.let { "jobs" to it }).toMap()))
        private fun wing(p: Pilot, jobs: List<IndustryJob>? = listOf(WING_JOB)) = WingPilot(p.id, p.displayName, sharing = true, shareLevel = 2, jobs = jobs)
    }

    @Test fun keysAreTheWebsites() {
        assertEquals("fiofka", nextUpKey(Pilot.Fiofka))
        assertEquals("decxus", nextUpKey(Pilot.Decxus))
    }

    @Test fun ownSnapshotWinsOverTheWing() {
        val p = nextUpPilot(own(Pilot.Fiofka), wing(Pilot.Fiofka))
        assertEquals("fiofka" to "Fiofka", p.key to p.name)
        assertEquals(OWN_JOBS, p.jobs)
        assertEquals(3300L, (((p.queue!![0] as JsonObject)["skill_id"]) as JsonPrimitive).content.toLong())
    }

    @Test fun aJobsScopeThatIsOffAddsNoJobs() {
        // As on the website (opsOf): a pilot connected here reads their own snapshot only.
        assertNull(nextUpPilot(own(Pilot.Fiofka, jobs = Operation(permission = false)), wing(Pilot.Fiofka)).jobs)
    }

    @Test fun withoutASnapshotTheWingsJobsCount() {
        val p = nextUpPilot(PilotState(Pilot.Fiofka), wing(Pilot.Fiofka))
        assertEquals(1, p.jobs!!.size)
        val job = p.jobs!![0] as JsonObject
        // Encoded with every field: nextup.js reads status, end_date, product_type_id and runs.
        assertEquals("active", (job["status"] as JsonPrimitive).content)
        assertEquals("2026-11-18T14:06:40Z", (job["end_date"] as JsonPrimitive).content)
        assertEquals("1", (job["runs"] as JsonPrimitive).content)
    }

    @Test fun aWingmateWhoSharesNothingAddsNothing() {
        val p = nextUpPilot(PilotState(Pilot.Decxus), null)
        assertNull(p.queue); assertNull(p.jobs)
        assertFalse(nextUpConnected(PilotState(Pilot.Decxus), null))
        assertTrue(nextUpConnected(PilotState(Pilot.Decxus), wing(Pilot.Decxus, jobs = null)))
        // /api/wing also lists a pilot who doesn't share: that links nothing and brings no jobs.
        val quiet = wing(Pilot.Decxus).copy(sharing = false)
        assertFalse(nextUpConnected(PilotState(Pilot.Decxus), quiet))
        assertNull(nextUpPilot(PilotState(Pilot.Decxus), quiet).jobs)
    }

    @Test fun thePublicQueueStandsInWithoutASnapshot() {
        val state = PilotState(Pilot.Decxus, public = PublicPilot(Pilot.Decxus.id, "Decxus", queue = QUEUE))
        assertEquals(1, nextUpPilot(state, null).queue!!.size)
        // An empty own queue stays empty: that is the "Add a skill to your queue" alert.
        assertEquals(0, nextUpPilot(own(Pilot.Decxus, queue = emptyList()).copy(public = state.public), null).queue!!.size)
    }

    @Test fun theMarketSaysWhetherPicksAreComing() {
        assertEquals(NextUpMarket.Loading, nextUpMarket(MarketRepository.State(loading = true)))
        assertEquals(NextUpMarket.Loading, nextUpMarket(MarketRepository.State(problem = Problem(Problem.Kind.Outage, "x"), loading = true)))
        assertEquals(NextUpMarket.Failed, nextUpMarket(MarketRepository.State(problem = Problem(Problem.Kind.Outage, "x"))))
        assertEquals(NextUpMarket.Ready, nextUpMarket(MarketRepository.State(data = MarketData(MarketSnapshot(), null), problem = Problem(Problem.Kind.Outage, "x"))))
    }

    @Test fun jobProductsAreNamed() {
        val pilots = listOf(nextUpPilot(own(Pilot.Fiofka), null), nextUpPilot(PilotState(Pilot.Decxus), wing(Pilot.Decxus)))
        assertEquals(setOf(2454L, 2456L), jobProducts(pilots))
    }

    @Test fun bothPilotsJobsBecomeOneRow() = runTest {
        val pilots = listOf(nextUpPilot(own(Pilot.Fiofka), null), nextUpPilot(PilotState(Pilot.Decxus), wing(Pilot.Decxus)))
        val up = bridge.nextUp("fiofka", pilots, NOW, names = mapOf(2454L to "Hobgoblin I"))
        assertEquals(listOf("Training", "Jobs"), up.steps.map { it.label })
        assertEquals("Deliver 1 finished job", up.steps[1].title)
        assertEquals("Fiofka can collect the output and start the next run.", up.steps[1].why)
    }
}
