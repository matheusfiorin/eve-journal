package com.echelon.eve.fly.alerts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ExtractorAlertsTest {
    private val f = InboxFixture
    private val now = f.now
    private val hour = 3_600_000L
    private val expired = setOf(ExtractorAlertKind.Expired)
    private val both = ExtractorAlertKind.entries.toSet()
    private val names = InboxNames { mapOf(30000142L to "Jita", 2268L to "Aqueous Liquids", 2073L to "Microorganisms")[it] }

    private fun planet(id: Long = 40000001, type: String = "lava", system: Long? = 30000142, ext: List<Pair<Long, Long?>> = emptyList()) = AlertPlanet(id, type, system, ext)
    private fun pilot(vararg planets: AlertPlanet, id: Long = f.ME, name: String = "Me") = PilotInbox(id, name, planets = planets.toList())
    /** A memory that has already looked at [pilots] for [kinds], so the next run tells. */
    private fun looked(kinds: Set<ExtractorAlertKind> = both, pilots: List<Long> = listOf(f.ME)) =
        ExtractorMemory(looked = kinds.flatMap { k -> pilots.map { "${k.id}:$it" } }.toSet())

    @Test fun anExtractorThatStoppedIsToldOnceWithTheWorkersKey() {
        val end = now - hour
        val run = evaluateExtractorAlerts(listOf(pilot(planet(ext = listOf(2268L to end)))), expired, looked(), now, names)
        val a = run.alerts.single()
        assertEquals("extractor:${f.ME}:40000001:$end", a.key)
        assertEquals("Extractor expired", a.title)
        assertEquals("Lava planet in Jita: Aqueous Liquids. Restart it in game.", a.body)
        assertEquals("Plan/planets/40000001", a.route)
        val again = evaluateExtractorAlerts(listOf(pilot(planet(ext = listOf(2268L to end)))), expired, run.memory, now + hour, names)
        assertTrue("the next hour is silent", again.alerts.isEmpty())
    }

    @Test fun severalStoppedOnOnePlanetAreOneAlertKeyedByTheLatest() {
        val a = now - 5 * hour; val b = now - hour
        val run = evaluateExtractorAlerts(listOf(pilot(planet(ext = listOf(2268L to a, 2073L to b)))), expired, looked(), now, names)
        val alert = run.alerts.single()
        assertEquals("extractor:${f.ME}:40000001:$b", alert.key)
        assertEquals("2 extractors expired", alert.title)
        assertEquals("Lava planet in Jita: Aqueous Liquids, Microorganisms. Restart it in game.", alert.body)
    }

    @Test fun aRestartedExtractorIsANewKeyAndAnOldStopIsNotNews() {
        val first = now - hour
        val run = evaluateExtractorAlerts(listOf(pilot(planet(ext = listOf(2268L to first)))), expired, looked(), now, names)
        assertEquals(1, run.alerts.size)
        val later = now + 2 * 24 * hour
        val restarted = evaluateExtractorAlerts(listOf(pilot(planet(ext = listOf(2268L to later)))), expired, run.memory, now + hour, names)
        assertTrue("running again: nothing to tell", restarted.alerts.isEmpty())
        val stoppedAgain = evaluateExtractorAlerts(listOf(pilot(planet(ext = listOf(2268L to later)))), expired, restarted.memory, later + hour, names)
        assertEquals("extractor:${f.ME}:40000001:$later", stoppedAgain.alerts.single().key)
    }

    @Test fun aStopOlderThanThreeDaysOrStillRunningIsNeverTold() {
        val old = now - EXTRACTOR_WINDOW_MS - hour
        val run = evaluateExtractorAlerts(listOf(pilot(planet(ext = listOf(2268L to old, 2073L to now + hour, 2268L to null)))), expired, looked(), now, names)
        assertTrue(run.alerts.isEmpty())
        assertTrue(run.memory.told.isEmpty())
    }

    @Test fun theFirstLookIsSilentAndRemembersWhatItSaw() {
        val end = now - hour
        val inboxes = listOf(pilot(planet(ext = listOf(2268L to end))))
        val run = evaluateExtractorAlerts(inboxes, expired, ExtractorMemory(), now, names)
        assertTrue("switching on is never a burst of old news", run.alerts.isEmpty())
        assertEquals(setOf("extractor:${f.ME}:40000001:$end"), run.memory.told)
        assertEquals(setOf("extractor:${f.ME}"), run.memory.looked)
        assertTrue(evaluateExtractorAlerts(inboxes, expired, run.memory, now + hour, names).alerts.isEmpty())
    }

    @Test fun aKindThatIsOffTellsNothingAndForgetsItsLook() {
        val run = evaluateExtractorAlerts(listOf(pilot(planet(ext = listOf(2268L to now - hour)))), emptySet(), looked(), now, names)
        assertTrue(run.alerts.isEmpty())
        assertTrue("switching it on again starts over", run.memory.looked.isEmpty())
    }

    @Test fun endingSoonTellsTheFirstToStopWithinADay() {
        val soon = now + 2 * hour + 30 * 60_000
        val run = evaluateExtractorAlerts(listOf(pilot(planet(ext = listOf(2268L to soon, 2073L to now + 30 * hour)))), setOf(ExtractorAlertKind.Soon), looked(), now, names)
        val a = run.alerts.single()
        assertEquals("extractor-soon:${f.ME}:40000001:$soon", a.key)
        assertEquals("Extractor ends in 2h 30m", a.title)
        assertEquals("Lava planet in Jita: Aqueous Liquids. Restart it in game before it stops.", a.body)
    }

    @Test fun endingSoonIsOffUnlessSwitchedOn() {
        assertTrue(ExtractorAlertKind.Expired.onByDefault)
        assertTrue(!ExtractorAlertKind.Soon.onByDefault)
        assertEquals(setOf(ExtractorAlertKind.Expired), InMemoryPilotAlertPrefs().enabledExtractorKinds())
    }

    @Test fun withSeveralPilotsTheTitleSaysWhose() {
        val mine = pilot(planet(ext = listOf(2268L to now - hour)))
        val alt = pilot(planet(id = 40000009, type = "gas_giant", system = null, ext = listOf(9999L to now - hour)), id = f.MATE, name = "Alt")
        val run = evaluateExtractorAlerts(listOf(mine, alt), expired, looked(both, listOf(f.ME, f.MATE)), now, names)
        assertEquals(listOf("Me: Extractor expired", "Alt: Extractor expired"), run.alerts.map { it.title })
        assertEquals("unknown names are left out, not shown as numbers", "Gas giant planet. Restart it in game.", run.alerts[1].body)
        assertEquals(f.MATE, run.alerts[1].pilotId)
    }

    @Test fun aPilotThatCouldNotBeReadKeepsItsMemory() {
        val end = now - hour
        val memory = ExtractorMemory(told = setOf("extractor:${f.ME}:40000001:$end"), looked = setOf("extractor:${f.ME}"))
        val run = evaluateExtractorAlerts(listOf(PilotInbox(f.ME, "Me", planets = null)), expired, memory, now, names)
        assertTrue(run.alerts.isEmpty())
        assertEquals(memory, run.memory)
    }

    @Test fun readsTheWorkersColonies() {
        val value = Json.parseToJsonElement("""
            {"planets":[
              {"id":40000001,"type":"lava","system":30000142,"pins":{"ext":[[2268,"2026-12-09T11:00:00Z",10,6000,1800],[2073,null,4]]}},
              {"id":40000004,"type":"gas_giant","system":30000144},
              {"type":"ice"}
            ],"pending":[]}
        """.trimIndent()) as JsonObject
        val planets = alertPlanets(value)
        assertEquals(listOf(40000001L, 40000004L), planets.map { it.id })
        assertEquals(listOf(2268L to Instant.parse("2026-12-09T11:00:00Z").toEpochMilli(), 2073L to null), planets[0].extractors)
        assertTrue(planets[1].extractors.isEmpty())
        assertNull(alertPlanets(JsonObject(emptyMap())).firstOrNull())
    }

    @Test fun planetNamesReadAsWords() {
        assertEquals("Gas giant", planetName("gas_giant"))
        assertEquals("Unknown", planetName(""))
    }
}
