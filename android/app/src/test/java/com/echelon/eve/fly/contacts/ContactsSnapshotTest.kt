package com.echelon.eve.fly.contacts

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import org.junit.Rule
import org.junit.Test

/** Contacts on the shared list screen (CollectionScreen): labels as sticky groups, the chips, and the states. One phone screen each. */
class ContactsSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi()

    private val book = ContactBook(
        contacts = listOf(
            Contact(2124815118, ContactKind.Character, 10.0, labels = listOf(1L), watched = true),
            Contact(98999902, ContactKind.Corporation, -7.5, labels = listOf(2L)),
            Contact(99000777, ContactKind.Alliance, 5.0),
            Contact(500001, ContactKind.Faction, 0.0, labels = listOf(1L, 2L)),
            Contact(9000000401, ContactKind.Character, 2.5, blocked = true),
            Contact(2124810474, ContactKind.Character, 10.0, labels = listOf(1L)),
        ),
        labels = listOf(ContactLabel(1L, "Fleet"), ContactLabel(2L, "Reds")),
    )
    private val names = mapOf(2124815118L to "Decxus", 2124810474L to "Fiofka", 98999902L to "E2E Opponents", 99000777L to "E2E Alliance", 500001L to "Caldari State")
    private val ready = ContactsUi(Pilot.Fiofka, book, names)

    @Test fun groups() = paparazzi.echelon { ContactsScreen(Pilot.Fiofka, ready, "", {}) }
    @Test fun oneGroup() = paparazzi.echelon { ContactsScreen(Pilot.Fiofka, ready.copy(book = book.copy(labels = emptyList())), "", {}) }
    @Test fun negative() = paparazzi.echelon { ContactsScreen(Pilot.Fiofka, ready, "", {}, filter = ContactFilter.Negative) }
    @Test fun noMatch() = paparazzi.echelon { ContactsScreen(Pilot.Fiofka, ready, "nobody", {}) }
    @Test fun loading() = paparazzi.echelon { ContactsScreen(Pilot.Fiofka, ContactsUi(Pilot.Fiofka, loading = true), "", {}) }
    @Test fun unavailable() = paparazzi.echelon { ContactsScreen(Pilot.Fiofka, ContactsUi(Pilot.Fiofka, note = "Contacts are private: they show on Fiofka's own phone, signed in as them."), "", {}, onRetry = {}) }
}
