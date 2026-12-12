package com.echelon.eve.fly.mail

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.ApiError
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.util.concurrent.ConcurrentHashMap

data class MailUi(
    val pilot: Pilot? = null,
    val box: MailBox? = null,
    val groups: List<MailGroup> = emptyList(),
    val names: Map<Long, String> = emptyMap(),
    val loading: Boolean = false,
    val note: String? = null,
) {
    val unread: Int get() = box?.mails?.count { !it.read } ?: 0
}

/** The inbox from the pilot's own private snapshot: mail is never shared with the wingmate. */
class MailLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(pilot: Pilot): MailUi {
        val state = c.pilots.state(pilot)
        val op = state.private?.op("mail")
        val value = op?.takeIf { it.permission != false }?.value as? JsonObject
        if (value == null) {
            val why = when {
                state.private == null && state.problem != null -> state.problem.message
                state.private == null -> "EVE mail is private: it shows on ${pilot.displayName}'s own phone, signed in as them."
                op?.permission == false -> "${pilot.displayName} has not allowed Echelon to read EVE mail. Reconnect them in Settings to grant it."
                op?.error != null -> "EVE did not answer for mail: ${op.error}"
                else -> "No mail synced yet. Mail is read with the other extras, so it can take a sync or two."
            }
            return MailUi(pilot = pilot, note = why)
        }
        val box = parseMailBox(value)
        val ids = box.nameIds()
        if (ids.isNotEmpty()) names.resolve(ids)
        return MailUi(pilot = pilot, box = box, groups = groupsFor(box), names = names.names.value, note = op?.error?.let { "Showing the last mail read: $it" })
    }
}

/** One opened mail: its header, the body as text and spans, and the names of who sent it and who got it. */
data class MailMessageUi(
    val header: MailHeader,
    val body: MailText? = null,
    val truncated: Boolean = false,
    val loading: Boolean = false,
    val note: String? = null,
)

/** Bodies never change once sent, so one read serves the whole process. */
private val bodies = ConcurrentHashMap<Long, Pair<MailText, Boolean>>()

class MailReader(private val c: AppContainer) {
    suspend fun load(pilot: Pilot, header: MailHeader): MailMessageUi {
        bodies[header.id]?.let { (text, cut) -> return MailMessageUi(header, text, cut) }
        val token = c.sessions.token(pilot.id) ?: return MailMessageUi(header, note = "Sign ${pilot.displayName} in on this phone to read their mail.")
        val got = try { c.api.get<JsonObject>("/api/mail?id=${header.id}", token) } catch (e: ApiError) {
            return MailMessageUi(header, note = e.message ?: "The mail could not be read.")
        }
        val text = parseMailBody((got["body"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty())
        val cut = (got["truncated"] as? JsonPrimitive)?.booleanOrNull == true
        bodies[header.id] = text to cut
        return MailMessageUi(header, text, cut)
    }
}
