package com.echelon.eve.core.js

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * The Logbook's journal calls (android/js/journal.js: model.js and ui/syncplan.js) in QuickJS give the same answers as
 * the bundle under Node. journal-fixture.json is written by scripts/android-journal-fixture.mjs, and
 * tests/android-journal-fixture.test.js keeps it current, so an entry the phone saves or syncs is one the website and
 * the Worker accept.
 */
class JournalBridgeTest {
    companion object {
        private lateinit var bridge: PlannerBridge
        private val fixture by lazy { Json.parseToJsonElement(File("src/test/resources/journal-fixture.json").readText()).jsonObject }

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    @Test fun exposesTheJournalCalls() = runTest {
        val names = bridge.names()
        for (name in listOf("journal.validateEntry", "journal.validate", "journal.editedAt", "journal.filter", "journal.changes",
            "journal.pending", "journal.applied", "journal.remote", "journal.handOver", "journal.merge", "journal.mergeSummary")) {
            assertTrue("$name is missing from the bundle", name in names)
        }
    }

    @Test fun everyCallAnswersLikeTheWebsite() = runTest {
        val calls = fixture.getValue("calls").jsonArray
        assertTrue(calls.size >= 25)
        for (c in calls) {
            val o = c.jsonObject
            val label = o.getValue("label").jsonPrimitive.content
            val got = bridge.call(o.getValue("name").jsonPrimitive.content, o.getValue("args"))
            assertEquals(label, o.getValue("expected"), got)
        }
    }

    @Test fun aSavedEntryKeepsTheWebsitesKeyOrder() = runTest {
        // Sync fingerprints hash the record's JSON, so the phone must write keys in the order the website does.
        val c = fixture.getValue("calls").jsonArray.first { it.jsonObject.getValue("name").jsonPrimitive.content == "journal.validateEntry" }.jsonObject
        val entry = (bridge.call("journal.validateEntry", c.getValue("args")) as JsonObject).getValue("entry").jsonObject
        assertEquals(listOf("id", "title", "pilot", "date", "body", "updatedAt", "mood"), entry.keys.toList())
    }
}
