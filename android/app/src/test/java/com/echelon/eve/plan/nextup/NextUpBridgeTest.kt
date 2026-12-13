package com.echelon.eve.plan.nextup

import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.nextup.NextUp
import com.echelon.eve.core.nextup.NextUpOpen
import com.echelon.eve.nav.Destination
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * nextup.js through the bundle, against what Node printed for the same two pilots (tests/android-nextup.test.js checks
 * the bundle against nextup.js itself), at a fixed now.
 */
class NextUpBridgeTest {
    companion object {
        const val NOW = 1_795_000_000_000L
        private val FIOFKA = NextUpPilot("fiofka", "Fiofka",
            queue = Json.parseToJsonElement("""[{"skill_id":3300,"start_date":"2026-11-18T09:06:40.000Z","finish_date":"2026-11-18T16:06:40.000Z"}]""").jsonArray,
            jobs = Json.parseToJsonElement("""[{"status":"active","end_date":"2026-11-18T10:06:40.000Z","product_type_id":2454,"runs":2}]""").jsonArray)
        private val DECXUS = NextUpPilot("decxus", "Decxus",
            jobs = Json.parseToJsonElement("""[{"status":"active","end_date":"2026-11-18T14:06:40.000Z","product_type_id":2456,"runs":1}]""").jsonArray)
        private val GOALS = Json.parseToJsonElement("""[{"title":"Get a Retriever","due":"2026-12-20","steps":[{"text":"Train Mining Barge I","done":true},{"text":"Buy the hull","done":false}]}]""").jsonArray
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    @Test fun matchesTheWebRows() = runTest {
        val up = bridge.nextUp("fiofka", listOf(FIOFKA, DECXUS), NOW, haulStops = listOf("Jita", "Amarr"), goals = GOALS)
        assertFalse(up.pricing)
        assertEquals(listOf("Training", "Jobs", "Hauling", "Goal"), up.steps.map { it.label })
        assertEquals(listOf("Queue more skills", "Deliver 1 finished job", "Finish your haul to Amarr", "Buy the hull"), up.steps.map { it.title })
        assertEquals("Your queue runs out in 5h.", up.steps[0].why)
        assertEquals("Fiofka can collect the output and start the next run.", up.steps[1].why)
        assertEquals("1" to "ready", up.steps[1].figure to up.steps[1].note)
        assertEquals("Next step toward “Get a Retriever”, due 2026-12-20.", up.steps[3].why)
        assertEquals("1/2" to "steps done", up.steps[3].figure to up.steps[3].note)
        assertEquals("hauling", up.steps[2].act)
        assertEquals(listOf("Open training", "Open jobs", "Resume", "Open goals"), up.steps.map { it.button })
        assertEquals(
            listOf(NextUpOpen("Pilot", "skills"), NextUpOpen("Pilot", "jobs"), NextUpOpen("Plan", "haul"), NextUpOpen("Plan", "goals")),
            up.steps.map { it.open },
        )
    }

    @Test fun everyRowOpensATab() = runTest {
        val up = bridge.nextUp("fiofka", listOf(FIOFKA, DECXUS), NOW, haulStops = listOf("Jita", "Amarr"), goals = GOALS)
        val tabs = Destination.entries.map { it.name }.toSet()
        assertTrue(up.steps.all { it.open?.destination in tabs })
    }

    @Test fun noPilotNoRows() = runTest {
        assertEquals(NextUp(), bridge.nextUp("nobody", emptyList(), NOW))
    }
}
