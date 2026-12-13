package com.echelon.eve.fly.contacts

import com.echelon.eve.AppContainer
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.json.JsonObject

data class ContactsUi(
    val pilot: Pilot? = null,
    val book: ContactBook? = null,
    val names: Map<Long, String> = emptyMap(),
    val loading: Boolean = false,
    val note: String? = null,
)

/** The contacts from the pilot's own private snapshot: they are never shared with the wingmate. */
class ContactsLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(pilot: Pilot): ContactsUi {
        val state = c.pilots.state(pilot)
        val op = state.private?.op("contacts")
        val value = op?.takeIf { it.permission != false }?.value as? JsonObject
        if (value == null) {
            val why = when {
                state.private == null && state.problem != null -> state.problem.message
                state.private == null -> "Contacts are private: they show on ${pilot.displayName}'s own phone, signed in as them."
                op?.permission == false -> "${pilot.displayName} has not allowed Echelon to read their contacts. Reconnect them in Settings to grant it."
                op?.error != null -> "EVE did not answer for contacts: ${op.error}"
                else -> "No contacts synced yet. They are read with the other extras, so it can take a sync or two."
            }
            return ContactsUi(pilot = pilot, note = why)
        }
        val book = parseContacts(value)
        val ids = book.contacts.map { it.id }
        if (ids.isNotEmpty()) names.resolve(ids)
        return ContactsUi(pilot = pilot, book = book, names = names.names.value, note = op?.error?.let { "Showing the last contacts read: $it" })
    }
}
