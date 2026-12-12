package com.echelon.eve.fly.killmails

import com.echelon.eve.AppContainer
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

data class KillmailsUi(
    val pilot: Pilot? = null,
    val rows: List<KillmailRowUi> = emptyList(),
    val loading: Boolean = false,
    val note: String? = null,
) {
    val kills: Int get() = rows.count { it.ref.role == KillRole.Kill }
    val losses: Int get() = rows.count { it.ref.role == KillRole.Loss }
}

class KillmailsLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(pilot: Pilot): KillmailsUi {
        val state = c.pilots.state(pilot)
        val op = state.private?.op("killmails")
        val value = op?.takeIf { it.permission != false }?.value as? JsonObject
        if (value == null) {
            val why = when {
                state.private == null -> "Not synced yet."
                op?.permission == false -> "${pilot.displayName} has not allowed Echelon to read killmails."
                else -> "No killmail data available. Killmails sync periodically as extras."
            }
            return KillmailsUi(pilot = pilot, note = why)
        }
        val refs = parseKillmailRefs(value)
        val ids = refs.flatMap { listOfNotNull(it.shipTypeId, it.systemId, it.finalCorpId, it.victimId, it.victimCorpId) }.filter { it > 0 }.distinct()
        if (ids.isNotEmpty()) names.resolve(ids)
        return KillmailsUi(pilot = pilot, rows = rowsFor(refs, names.names.value))
    }
}

/** Killmails never change once written, so one read serves the whole process. */
private val killmails = ConcurrentHashMap<Long, Killmail>()

class KillmailDetailLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(ref: KillmailRef, pilot: Pilot?): KillmailDetailUi {
        val km = killmails[ref.id] ?: names.get("killmails/${ref.id}/${ref.hash}/")?.let(::parseKillmail)?.also { killmails[ref.id] = it }
            ?: return KillmailDetailUi(ref, note = "ESI did not answer for this killmail. Check the connection and try again.")
        names.resolve(km.ids)
        return buildDetail(ref, km, names.names.value, pilot?.id)
    }
}
