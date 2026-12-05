package com.echelon.eve.fly.killmails

import com.echelon.eve.AppContainer
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

data class LossUi(
    val killmailId: Long,
    val hash: String,
    val time: String,
    val shipTypeId: Long,
    val shipName: String,
    val systemId: Long,
    val systemName: String,
    val attackerCount: Int,
    val finalBlowCorpName: String,
    val damageTaken: Long?,
)

data class KillmailsUi(
    val pilot: Pilot? = null,
    val losses: List<LossUi> = emptyList(),
    val loading: Boolean = false,
    val note: String? = null,
)

class KillmailsLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(pilot: Pilot): KillmailsUi {
        val state = c.pilots.state(pilot)
        val killmailsOp = state.private?.op("killmails")

        val killmailsObj = killmailsOp?.takeIf { it.permission != false }?.value as? JsonObject

        if (killmailsObj == null) {
            val why = when {
                state.private == null -> "Not synced yet."
                killmailsOp?.permission == false -> "${pilot.displayName} has not allowed Echelon to read killmails."
                else -> "No killmail data available. Killmails sync periodically as extras."
            }
            return KillmailsUi(pilot = pilot, note = why)
        }

        val lossesArray = killmailsObj["losses"] as? JsonArray ?: JsonArray(emptyList())

        val losses = lossesArray.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            val hash = (obj["hash"] as? JsonPrimitive)?.content ?: ""
            val time = (obj["time"] as? JsonPrimitive)?.content ?: ""
            val ship = (obj["ship"] as? JsonPrimitive)?.longOrNull ?: 0L
            val system = (obj["system"] as? JsonPrimitive)?.longOrNull ?: 0L
            val attackers = (obj["attackers"] as? JsonPrimitive)?.intOrNull ?: 0
            val corp = (obj["corp"] as? JsonPrimitive)?.longOrNull
            val damage = (obj["damage"] as? JsonPrimitive)?.longOrNull

            LossEntry(id, hash, time, ship, system, attackers, corp, damage)
        }

        val shipIds = losses.map { it.shipTypeId }.distinct().filter { it > 0 }
        val systemIds = losses.map { it.systemId }.distinct().filter { it > 0 }
        val corpIds = losses.mapNotNull { it.corpId }.distinct()
        val allIds = (shipIds + systemIds + corpIds).distinct()
        if (allIds.isNotEmpty()) names.resolve(allIds)

        val resolved = names.names.value

        val lossUis = losses.map { l ->
            LossUi(
                killmailId = l.id,
                hash = l.hash,
                time = l.time,
                shipTypeId = l.shipTypeId,
                shipName = resolved[l.shipTypeId] ?: "Ship ${l.shipTypeId}",
                systemId = l.systemId,
                systemName = resolved[l.systemId] ?: "System ${l.systemId}",
                attackerCount = l.attackerCount,
                finalBlowCorpName = l.corpId?.let { resolved[it] ?: "Corp $it" } ?: "",
                damageTaken = l.damage,
            )
        }

        if (lossUis.isEmpty()) {
            return KillmailsUi(pilot = pilot, note = "No recent losses recorded.")
        }

        return KillmailsUi(pilot = pilot, losses = lossUis)
    }

    private data class LossEntry(
        val id: Long,
        val hash: String,
        val time: String,
        val shipTypeId: Long,
        val systemId: Long,
        val attackerCount: Int,
        val corpId: Long?,
        val damage: Long?,
    )
}
