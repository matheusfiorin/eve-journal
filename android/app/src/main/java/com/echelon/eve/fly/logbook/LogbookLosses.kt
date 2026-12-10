package com.echelon.eve.fly.logbook

import com.echelon.eve.AppContainer
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.logbook.EntryFields
import com.echelon.eve.core.logbook.LossEntry
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.killmails.KillRole
import com.echelon.eve.fly.killmails.KillmailRef
import com.echelon.eve.fly.killmails.parseKillmailRefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/**
 * A loss of a pilot connected on this phone, with the names the list and "Add to journal" show. Owner: editor (losses
 * and Add to journal). The list reads [LogbookLosses.load]; the editor reads [LogbookLosses.find].
 */
data class LossItem(val ref: KillmailRef, val pilot: Pilot, val ship: String, val system: String, val finalBlowCorp: String?) {
    /** The day of the loss (EVE time), as an entry's date: "2026-12-10". */
    val date: String get() = ref.time.take(10)

    /** The editor's form for "Add to journal" (title, notes with the zKillboard link, date, pilot, Lesson learned). */
    fun entryFields(): EntryFields = LossEntry.fields(ref, pilot, ship, system, finalBlowCorp)
}

/**
 * The losses of every pilot with a session on this phone, from the killmails the Worker syncs (the value the Killmails
 * screen reads), named by ESI. The website too shows only the losses of the pilots connected on that device.
 */
class LogbookLosses(private val c: AppContainer) {
    /** Losses of every pilot connected here, newest first. Names wait at most [NAME_WAIT_MS]; a missing name is "#id". */
    suspend fun load(): List<LossItem> {
        val sources = Pilot.entries.filter { c.sessions.token(it.id) != null }.map { p ->
            val op = c.pilots.state(p).private?.op("killmails")
            p to (op?.takeIf { it.permission != false }?.value as? JsonObject)
        }
        val losses = lossRefs(sources)
        val ids = lossNameIds(losses.map { it.second })
        if (ids.isNotEmpty()) {
            try { withTimeoutOrNull(NAME_WAIT_MS) { c.eveNames.resolve(ids) } } catch (e: CancellationException) { throw e } catch (_: Exception) { /* The ids stand in. */ }
        }
        return lossItems(losses, c.eveNames.names.value)
    }

    /** One loss by killmail id, or null. */
    suspend fun find(id: Long): LossItem? = load().firstOrNull { it.ref.id == id }

    companion object {
        const val NAME_WAIT_MS = 2_000L
    }
}

/** Each pilot's losses from their killmails value (null: nothing synced, or not allowed), newest first, each loss once. */
fun lossRefs(sources: List<Pair<Pilot, JsonObject?>>): List<Pair<Pilot, KillmailRef>> =
    sources.flatMap { (pilot, value) -> value?.let(::parseKillmailRefs).orEmpty().filter { it.role == KillRole.Loss }.map { pilot to it } }
        .distinctBy { it.second.id }
        .sortedByDescending { it.second.time }

/** The ids the loss rows name: the ship, the system and the corporation of the final blow. */
fun lossNameIds(refs: List<KillmailRef>): List<Long> =
    refs.flatMap { listOfNotNull(it.shipTypeId, it.systemId, it.finalCorpId) }.filter { it > 0 }.distinct()

/** The rows with their names from [names]; an id ESI hasn't named shows as "#id", as the website's name() does. */
fun lossItems(losses: List<Pair<Pilot, KillmailRef>>, names: Map<Long, String>): List<LossItem> {
    fun name(id: Long) = names[id] ?: "#$id"
    return losses.map { (pilot, ref) ->
        LossItem(ref, pilot, ship = name(ref.shipTypeId), system = name(ref.systemId), finalBlowCorp = ref.finalCorpId?.takeIf { it > 0 }?.let(::name))
    }
}
