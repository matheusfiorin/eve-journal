package com.echelon.eve.fly.calendar

import com.echelon.eve.AppContainer
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.json.JsonObject

data class CalendarUi(
    val pilot: Pilot? = null,
    val book: CalendarBook? = null,
    val loading: Boolean = false,
    val note: String? = null,
)

/** The calendar from the pilot's own private snapshot: it is never shared with the wingmate. */
class CalendarLoader(private val c: AppContainer) {
    fun load(pilot: Pilot): CalendarUi {
        val state = c.pilots.state(pilot)
        val op = state.private?.op("calendar")
        val value = op?.takeIf { it.permission != false }?.value as? JsonObject
        if (value == null) {
            val why = when {
                state.private == null && state.problem != null -> state.problem.message
                state.private == null -> "The calendar is private: it shows on ${pilot.displayName}'s own phone, signed in as them."
                op?.permission == false -> "${pilot.displayName} has not allowed Echelon to read their calendar. Reconnect them in Settings to grant it."
                op?.error != null -> "EVE did not answer for the calendar: ${op.error}"
                else -> "No calendar synced yet. It is read with the other extras, so it can take a sync or two."
            }
            return CalendarUi(pilot = pilot, note = why)
        }
        return CalendarUi(pilot = pilot, book = parseCalendar(value), note = op?.error?.let { "Showing the last calendar read: $it" })
    }
}
