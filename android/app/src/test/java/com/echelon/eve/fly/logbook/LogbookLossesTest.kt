package com.echelon.eve.fly.logbook

import com.echelon.eve.core.logbook.EntryFields
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.killmails.KillRole
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogbookLossesTest {
    private fun value(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val fiofka = value("""{"losses":[
        {"id":101,"hash":"h1","time":"2026-12-01T10:00:00Z","ship":603,"system":30002813,"attackers":3,"corp":98000001},
        {"id":102,"hash":"h2","time":"2026-12-05T21:30:00Z","ship":605,"system":30000142,"attackers":1}],
      "kills":[{"id":201,"hash":"k","time":"2026-12-06T00:00:00Z","ship":587,"system":30000142,"attackers":2,"flew":603}]}""")
    private val decxus = value("""{"losses":[{"id":301,"hash":"h3","time":"2026-12-03T08:00:00Z","ship":603,"system":30002813,"attackers":5,"corp":98000002}]}""")
    private val names = mapOf(603L to "Merlin", 605L to "Heron", 30002813L to "Tama", 30000142L to "Jita", 98000001L to "Snuffed Out")

    @Test fun lossesOfEveryPilotNewestFirst() {
        val refs = lossRefs(listOf(Pilot.Fiofka to fiofka, Pilot.Decxus to decxus))
        assertEquals(listOf(102L, 301L, 101L), refs.map { it.second.id })
        assertEquals(listOf(Pilot.Fiofka, Pilot.Decxus, Pilot.Fiofka), refs.map { it.first })
        assertTrue(refs.all { it.second.role == KillRole.Loss })
    }

    @Test fun aPilotWithoutKillmailsAddsNothing() {
        assertEquals(listOf(301L), lossRefs(listOf(Pilot.Fiofka to null, Pilot.Decxus to decxus)).map { it.second.id })
        assertEquals(emptyList<Long>(), lossRefs(emptyList()).map { it.second.id })
    }

    @Test fun namesToResolve() {
        val refs = lossRefs(listOf(Pilot.Fiofka to fiofka, Pilot.Decxus to decxus)).map { it.second }
        assertEquals(setOf(603L, 605L, 30002813L, 30000142L, 98000001L, 98000002L), lossNameIds(refs).toSet())
        assertEquals(lossNameIds(refs).size, lossNameIds(refs).distinct().size)
    }

    @Test fun itemsUseNamesAndFallBackToTheId() {
        val items = lossItems(lossRefs(listOf(Pilot.Fiofka to fiofka, Pilot.Decxus to decxus)), names)
        val first = items[0]
        assertEquals("Heron", first.ship); assertEquals("Jita", first.system); assertEquals(null, first.finalBlowCorp)
        assertEquals("2026-12-05", first.date)
        val decxusLoss = items[1]
        assertEquals(Pilot.Decxus, decxusLoss.pilot); assertEquals("#98000002", decxusLoss.finalBlowCorp)
        assertEquals("Snuffed Out", items[2].finalBlowCorp)
        val unnamed = lossItems(lossRefs(listOf(Pilot.Fiofka to fiofka)), emptyMap())
        assertEquals("#605", unnamed[0].ship); assertEquals("#30000142", unnamed[0].system)
    }

    @Test fun addToJournalFields() {
        val loss = lossItems(lossRefs(listOf(Pilot.Fiofka to fiofka)), names).first { it.ref.id == 101L }
        assertEquals(
            EntryFields(
                title = "Lost a Merlin in Tama",
                body = "Lost a Merlin in Tama to 3 attackers (final blow: Snuffed Out).\nhttps://zkillboard.com/kill/101/\n\nWhat happened, and what would I do differently?",
                date = "2026-12-01", pilot = "Fiofka", category = "Lesson learned",
            ),
            loss.entryFields(),
        )
        val solo = lossItems(lossRefs(listOf(Pilot.Fiofka to fiofka)), names).first { it.ref.id == 102L }
        assertEquals("Lost a Heron in Jita to 1 attacker.\nhttps://zkillboard.com/kill/102/\n\nWhat happened, and what would I do differently?", solo.entryFields().body)
    }
}
