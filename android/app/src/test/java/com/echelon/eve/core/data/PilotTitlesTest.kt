package com.echelon.eve.core.data

import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.model.Skill
import com.echelon.eve.core.model.Skills
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * Each pilot's title through the real bundled planners (quickjs-kt's desktop build), with a fake skill-groups source:
 * the same groups and expected answers as PlannerBridgeTest's model.js cases.
 */
class PilotTitlesTest {
    companion object {
        private lateinit var real: PlannerBridge
        private val GROUPS = Json.parseToJsonElement("""[{"name":"Gunnery","types":[3300]},{"name":"Spaceship Command","types":[3327]},{"name":"Production","types":[3380]},{"name":"Science","types":[3402]}]""") as JsonArray

        @BeforeClass @JvmStatic fun load() { real = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = real.close()
    }

    private val veteran = Skills(totalSp = 30_000_000, skills = listOf(Skill(3380, skillpoints = 5_000_000), Skill(3402, skillpoints = 4_000_000), Skill(3300, skillpoints = 6_000_000)))
    private var bridgeCalls = 0
    private var groupCalls = 0
    private var clock = 0L
    private fun later() { clock += PilotTitles.RETRY_MS }
    private fun titles(groups: suspend () -> JsonArray? = { GROUPS }) = PilotTitles({ groupCalls++; groups() }, { bridgeCalls++; real }, { clock })

    @Test fun veteranIndustrialistLikeTheWebsite() = runTest {
        val title = titles().of(veteran) as PilotTitle.Known
        assertEquals("Veteran Industrialist", title.title)
        val lead = title.roles.first() // model.js pilotRoles under Node: industry, 9M SP, 0.6 of all
        assertEquals("industry", lead.role)
        assertEquals("Industry", lead.label)
        assertEquals(9_000_000L, lead.sp)
        assertEquals(0.6, lead.share, 1e-9)
        assertEquals(listOf("industry", "combat"), title.roles.filter { it.sp > 0 }.map { it.role })
        // Untrained flight skills: the defaults (0 SP) still reach model.js, and a Seasoned pilot with only flight is a Pilot.
        assertEquals("Seasoned Pilot", (titles().of(Skills(totalSp = 6_000_000, skills = listOf(Skill(3327, skillpoints = 6_000_000), Skill(3300)))) as PilotTitle.Known).title)
    }

    @Test fun noGroupsYetIsLoadingAndNeverKept() = runTest {
        var groups: JsonArray? = null
        val titles = titles { groups }
        assertEquals(PilotTitle.Loading, titles.of(veteran))
        assertEquals(0, bridgeCalls) // never a provisional "Rookie"
        groups = GROUPS
        assertEquals(PilotTitle.Loading, titles.of(veteran)) // still waiting before asking again
        assertEquals(1, groupCalls)
        later()
        groups = JsonArray(emptyList())
        assertEquals(PilotTitle.Loading, titles.of(veteran))
        later()
        groups = GROUPS
        assertEquals("Veteran Industrialist", (titles.of(veteran) as PilotTitle.Known).title)
    }

    @Test fun unknownSkillsAreNoneAndNoSkillsAreACapsuleer() = runTest {
        val titles = titles()
        assertEquals(PilotTitle.None, titles.of(null))
        assertEquals(0, groupCalls)
        assertEquals(0, bridgeCalls)
        // tests/model.test.js: {total_sp:0, skills:[]} reads "Rookie Capsuleer" on the website.
        assertEquals("Rookie Capsuleer", (titles.of(Skills()) as PilotTitle.Known).title)
    }

    @Test fun theSameSkillsAskTheBridgeOnce() = runTest {
        val titles = titles()
        val first = titles.of(veteran)
        // An equal copy (a re-read or a new sync with the same totals) hits the memo too.
        val again = titles.of(veteran.copy(skills = veteran.skills.toList()))
        assertEquals(first, again)
        assertEquals(1, bridgeCalls)
        assertEquals(1, groupCalls)
        titles.of(veteran.copy(totalSp = 50_000_000))
        assertEquals(2, bridgeCalls)
    }

    // A throwing groups source counts as groups not known yet, and a throwing bridge as a title not known yet: Loading,
    // never kept, asked again (the groups after RETRY_MS).
    @Test fun failuresNeverCrash() = runTest {
        val noGroups = titles { error("ESI down") }
        assertEquals(PilotTitle.Loading, noGroups.of(veteran))
        later()
        assertEquals(PilotTitle.Loading, noGroups.of(veteran))
        assertEquals(2, groupCalls)

        var brokenCalls = 0
        val broken = PilotTitles({ GROUPS }, { brokenCalls++; error("QuickJS failed") }, { clock })
        assertEquals(PilotTitle.Loading, broken.of(veteran))
        assertEquals(PilotTitle.Loading, broken.of(veteran))
        assertEquals(2, brokenCalls)
    }

    @Test fun esiShapeKeepsEveryField() {
        val json = PilotTitles.esi(Skills(skills = listOf(Skill(3300)))).toString()
        assertEquals("""{"total_sp":0,"unallocated_sp":0,"skills":[{"skill_id":3300,"skillpoints_in_skill":0,"trained_skill_level":0,"active_skill_level":0}]}""", json)
    }
}
