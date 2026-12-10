package com.echelon.eve.fly.contacts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** EVE contacts as the app reads them: the Worker's snapshot (worker/pilotdata.js stepContacts). */
class ContactsTest {
    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    private val stored = obj(
        """{"contacts":[
             {"id":2124815118,"type":"character","standing":10,"labels":[1],"watched":true},
             {"id":98999902,"type":"corporation","standing":-7.5,"labels":[2]},
             {"id":99000777,"type":"alliance","standing":5},
             {"id":500001,"type":"faction","standing":0,"labels":[1,2]},
             {"id":9000000401,"type":"character","standing":2.5,"labels":[99],"blocked":true},
             {"id":1,"type":"bogus","standing":1},
             {"id":2,"type":"character","standing":"high"},
             {"type":"character","standing":1}],
           "labels":[{"id":1,"name":"Fleet"},{"id":2,"name":"Reds"},{"name":"no id"}]}""",
    )
    private val names = mapOf(2124815118L to "Decxus", 98999902L to "E2E Opponents", 99000777L to "E2E Alliance", 500001L to "Caldari State")

    @Test fun `contacts parse and skip bad rows`() {
        val book = parseContacts(stored)
        assertEquals(listOf(2124815118L, 98999902L, 99000777L, 500001L, 9000000401L), book.contacts.map { it.id })
        assertEquals(ContactKind.Faction, book.contacts[3].kind)
        assertTrue(book.contacts[0].watched)
        assertTrue(book.contacts[4].blocked)
        assertEquals(listOf(1L, 2L), book.labels.map { it.id })
    }

    @Test fun `standings fall in the spec's bands`() {
        assertEquals(StandingBand.Bad, bandOf(-0.1))
        assertEquals(StandingBand.Good, bandOf(0.0))
        assertEquals(StandingBand.Good, bandOf(4.99))
        assertEquals(StandingBand.Excellent, bandOf(5.0))
        assertEquals(StandingBand.Excellent, bandOf(10.0))
        assertEquals(mapOf(StandingBand.Bad to 1, StandingBand.Good to 2, StandingBand.Excellent to 2), bandCounts(parseContacts(stored)))
    }

    @Test fun `standings read as EVE writes them`() {
        assertEquals("+10.0", formatStanding(10.0))
        assertEquals("-7.5", formatStanding(-7.5))
        assertEquals("0.0", formatStanding(0.0))
        assertEquals("0.0", formatStanding(-0.01))
        assertEquals("+2.5", formatStanding(2.5))
    }

    @Test fun `groups follow the labels then the contacts with none, best standing first`() {
        val groups = groupContacts(parseContacts(stored), names)
        assertEquals(listOf("label:1", "label:2", "none"), groups.map { it.key })
        assertEquals(listOf("Decxus", "Caldari State"), groups[0].contacts.map { contactName(it, names) })
        assertEquals(listOf(500001L, 98999902L), groups[1].contacts.map { it.id })
        // An unknown label counts as none; an unresolved name shows the kind and id.
        assertEquals(listOf(99000777L, 9000000401L), groups[2].contacts.map { it.id })
        assertEquals("Character 9000000401", contactName(groups[2].contacts[1], names))
    }

    @Test fun `search matches names, kinds and labels, and drops empty groups`() {
        val book = parseContacts(stored)
        assertEquals(listOf("label:1"), groupContacts(book, names, "  decx ").map { it.key })
        assertEquals(listOf(99000777L), groupContacts(book, names, "ALLIANCE").flatMap { g -> g.contacts.map { it.id } })
        assertEquals(listOf("label:1", "label:2"), groupContacts(book, names, "reds").map { it.key }) // the faction carries both labels
        assertTrue(groupContacts(book, names, "nobody here").isEmpty())
    }

    @Test fun `the chips keep the blues, the reds and the watched, and count them`() {
        val book = parseContacts(stored)
        assertEquals(mapOf(ContactFilter.All to 5, ContactFilter.Positive to 4, ContactFilter.Negative to 1, ContactFilter.Watched to 1), filterCounts(book))
        assertEquals(listOf(98999902L), groupContacts(book, names, filter = ContactFilter.Negative).flatMap { g -> g.contacts.map { it.id } })
        assertEquals(listOf("label:1"), groupContacts(book, names, filter = ContactFilter.Watched).map { it.key })
        // Zero is a blue standing, as in the bands.
        assertTrue(groupContacts(book, names, filter = ContactFilter.Positive).any { g -> g.contacts.any { it.id == 500001L } })
        // A search and a chip together keep only what both keep.
        assertTrue(groupContacts(book, names, "decx", ContactFilter.Negative).isEmpty())
    }

    @Test fun `a label id repeated in the snapshot makes one group, so the list's keys stay unique`() {
        val book = parseContacts(obj("""{"contacts":[{"id":5,"type":"character","standing":1,"labels":[1]}],"labels":[{"id":1,"name":"Fleet"},{"id":1,"name":"Fleet"}]}"""))
        assertEquals(listOf("label:1"), groupContacts(book, emptyMap()).map { it.key })
    }

    @Test fun `without labels every contact sits in one group`() {
        val groups = groupContacts(parseContacts(obj("""{"contacts":[{"id":5,"type":"character","standing":-10}]}""")), emptyMap())
        assertEquals(listOf("Contacts"), groups.map { it.name })
    }
}
