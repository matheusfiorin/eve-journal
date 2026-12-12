package com.echelon.eve.fly.calendar

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The EVE calendar as the app reads it: the Worker's snapshot (worker/pilotdata.js stepCalendar). */
class CalendarTest {
    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private val stored = obj(
        """{"events":[
             {"id":8,"date":"2026-12-21T12:00:00Z","title":"Mining op","response":"tentative"},
             {"id":7,"date":"2026-12-20T19:00:00Z","title":"Fleet","response":"accepted","important":true,
              "detail":{"duration":90,"owner":{"id":98000001,"name":"Wing Corp","type":"corporation"},"text":"<b>Form up</b> in Jita"}},
             {"id":6,"date":"2026-12-20T09:00:00Z","title":"Gone","response":"declined","detail":false},
             {"id":5,"date":"2026-12-19T10:00:00Z","title":"Over","response":"maybe","detail":{"duration":30,"text":""}},
             {"id":4,"date":"not a date","title":"Broken"},
             {"date":"2026-12-22T00:00:00Z","title":"No id"}],
           "pending":true}""",
    )

    @Test fun `events parse soonest first and skip bad rows`() {
        val book = parseCalendar(stored)
        assertEquals(listOf(5L, 6L, 7L, 8L), book.events.map { it.id })
        assertTrue(book.pending)
        val fleet = book.events[2]
        assertTrue(fleet.important)
        assertEquals(EventResponse.Accepted, fleet.response)
        assertEquals(90, fleet.detail?.durationMinutes)
        assertEquals(EventOwner(98000001, "Wing Corp", "corporation"), fleet.detail?.owner)
        assertEquals(ms("2026-12-20T20:30:00Z"), fleet.endMillis)
        assertTrue(book.events[1].gone)
        assertNull(book.events[1].detail)
        assertNull(book.events[3].detail)
        assertFalse(book.events[3].gone)
        assertEquals(EventResponse.NotResponded, book.events[0].response) // an unknown answer reads as none
    }

    @Test fun `only events not yet over are upcoming, one under way included`() {
        val book = parseCalendar(stored)
        assertEquals(listOf(6L, 7L, 8L), upcoming(book, ms("2026-12-19T10:31:00Z")).map { it.id })
        val during = ms("2026-12-20T20:00:00Z")
        assertEquals(listOf(7L, 8L), upcoming(book, during).map { it.id })
        assertTrue(book.events[2].isLive(during))
        assertEquals("Now", startsIn(book.events[2], during))
        assertTrue(upcoming(book, ms("2026-12-22T00:00:00Z")).isEmpty())
    }

    @Test fun `days are EVE days, named today and tomorrow`() {
        val now = ms("2026-12-20T08:00:00Z")
        val days = groupByDay(upcoming(parseCalendar(stored), now), now)
        assertEquals(listOf("2026-12-20", "2026-12-21"), days.map { it.key })
        assertEquals(listOf("Today", "Tomorrow"), days.map { it.name })
        assertEquals(listOf(6L, 7L), days[0].events.map { it.id })
        assertEquals("Tue 22 Dec", dayName(java.time.LocalDate.parse("2026-12-22"), now))
    }

    @Test fun `times read in EVE time and durations short`() {
        assertEquals("19:00", eveTime(ms("2026-12-20T19:00:00Z")))
        assertEquals("1h 30m", formatMinutes(90))
        assertEquals("2h", formatMinutes(120))
        assertEquals("45 min", formatMinutes(45))
        assertEquals("1d 2h", formatMinutes(26 * 60))
        assertNull(formatMinutes(0))
        assertNull(formatMinutes(null))
        val fleet = parseCalendar(stored).events[2]
        assertEquals("in 2h 10m", startsIn(fleet, ms("2026-12-20T16:50:00Z")))
        assertEquals("in 1 min", startsIn(fleet, ms("2026-12-20T18:59:30Z")))
        assertEquals("Ended", startsIn(fleet, ms("2026-12-21T00:00:00Z")))
    }

    @Test fun `owners read as CCP, their name, or kind and id`() {
        assertEquals("CCP", ownerName(EventOwner(1, "", "eve_server")))
        assertEquals("Wing Corp", ownerName(EventOwner(2, "Wing Corp", "corporation")))
        assertEquals("Alliance 3", ownerName(EventOwner(3, "", "alliance")))
    }

    @Test fun `counts cover the events shown`() {
        val events = upcoming(parseCalendar(stored), ms("2026-12-19T12:00:00Z"))
        assertEquals(CalendarCounts(upcoming = 3, accepted = 1, unanswered = 0), countsOf(events))
    }

    @Test fun `an empty value is an empty calendar`() {
        val book = parseCalendar(obj("{}"))
        assertTrue(book.events.isEmpty())
        assertFalse(book.pending)
    }
}
