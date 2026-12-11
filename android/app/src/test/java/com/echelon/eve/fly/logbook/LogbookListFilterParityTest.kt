package com.echelon.eve.fly.logbook

import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.logbook.Entry
import com.echelon.eve.core.logbook.JournalCalls
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * The list filters entries in Kotlin (no bridge call per keystroke), so it must give exactly what model.js filterEntries
 * gives: the same entries in the same order. This runs both on the same journal (the app's bundle in QuickJS).
 */
class LogbookListFilterParityTest {
    companion object {
        private lateinit var bridge: PlannerBridge
        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    private val extra = listOf(
        LogbookListFixtures.entry("cafe", "Ômega Café run", "Fiofka", "2026-12-08", "Industry", "Hauled ISOGEN to Jita.\tTwice."),
        LogbookListFixtures.entry("upper", "UPPER CASE", "fiofka", "2026-12-08", "adventure", "Lower-case pilot and focus must not match the capitalised ones."),
        LogbookListFixtures.entry("same", "Same day", "Decxus", "2026-12-02", "Adventure", "Saved after the lesson, same day."),
    )
    private val journal = LogbookListFixtures.entries + extra

    @Test fun theKotlinFilterGivesWhatModelJsGives() = runTest {
        val calls = JournalCalls(bridge)
        val records = JsonArray(journal.map { it.record })
        val cases = listOf(
            Triple("", "", ""), Triple("connection", "", ""), Triple("  CONNECTION  ", "", ""), Triple("café", "", ""), Triple("CAFÉ", "", ""),
            Triple("isogen", "", ""), Triple("jita.", "", ""), Triple("twice", "Fiofka", ""), Triple("", "Fiofka", ""), Triple("", "fiofka", ""),
            Triple("", "Both pilots", ""), Triple("", "", "Adventure"), Triple("", "", "adventure"), Triple("", "Decxus", "Adventure"),
            Triple("connection", "Decxus", "Milestone"), Triple("zkillboard.com/kill", "", ""), Triple("same day", "", ""), Triple("e", "", ""),
            Triple("no-match", "", ""), Triple(" ", "", ""),
        )
        for ((query, pilot, category) in cases) {
            val js = calls.filter(records, query, pilot, category).map { Entry(it.jsonObject).id }
            val kotlin = LogbookList.filterEntries(journal, query, pilot, category).map { it.id }
            assertEquals("query='$query' pilot='$pilot' category='$category'", js, kotlin)
        }
    }
}
