package com.echelon.eve.fly.killmails

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

// The killmail viewer's data, without Android: the Worker's summaries (losses and kills, worker/pilotdata.js) and the
// full killmail public ESI answers for an id and hash (GET killmails/{id}/{hash}/), cut down to what the screen shows.

/** Whether the flying pilot died on a killmail (a loss) or was among its attackers (a kill). */
enum class KillRole { Kill, Loss }

/** The list's three views. */
enum class KillFilter(val label: String) { All("All"), Kills("Kills"), Losses("Losses") }

/** One row of the list, as the Worker summarised it; [id] and [hash] open the full killmail. */
data class KillmailRef(
    val id: Long,
    val hash: String,
    val time: String,
    val role: KillRole,
    val shipTypeId: Long,
    val systemId: Long,
    val attackers: Int,
    /** The corporation that landed the final blow. */
    val finalCorpId: Long? = null,
    val damageTaken: Long? = null,
    val victimId: Long? = null,
    val victimCorpId: Long? = null,
    val victimAllianceId: Long? = null,
    /** The flying pilot's own damage and ship on a kill. */
    val dealt: Long? = null,
    val flownTypeId: Long? = null,
    /** The flying pilot landed the final blow (kills only). */
    val finalBlow: Boolean = false,
)

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true
private fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

/**
 * The Worker's killmails value ({losses, kills, seen, wait}) as one list, newest first. A value synced before kills were
 * kept has no `kills`: it lists the losses alone. Rows without an id are skipped.
 */
fun parseKillmailRefs(value: JsonObject): List<KillmailRef> {
    fun ref(o: JsonObject, role: KillRole): KillmailRef? {
        val id = o.long("id") ?: return null
        return KillmailRef(
            id = id,
            hash = o.text("hash").orEmpty(),
            time = o.text("time").orEmpty(),
            role = role,
            shipTypeId = o.long("ship") ?: 0L,
            systemId = o.long("system") ?: 0L,
            attackers = o.int("attackers") ?: 0,
            finalCorpId = o.long("corp"),
            damageTaken = o.long("damage"),
            victimId = o.long("character_id"),
            victimCorpId = o.long("corporation_id"),
            victimAllianceId = o.long("alliance_id"),
            dealt = o.long("dealt"),
            flownTypeId = o.long("flew"),
            finalBlow = o.bool("final"),
        )
    }
    val losses = value["losses"].objects().mapNotNull { ref(it, KillRole.Loss) }
    val kills = value["kills"].objects().mapNotNull { ref(it, KillRole.Kill) }
    return (losses + kills).distinctBy { it.id }.sortedByDescending { it.time }
}

/** Whether the view shows a killmail the pilot had [role] on. */
fun KillFilter.keeps(role: KillRole): Boolean = when (this) {
    KillFilter.All -> true
    KillFilter.Kills -> role == KillRole.Kill
    KillFilter.Losses -> role == KillRole.Loss
}

/** Where an item sat in the victim's ship, in the order the detail lists them. */
enum class Slot(val label: String) {
    High("High slots"), Mid("Mid slots"), Low("Low slots"), Rig("Rigs"), Subsystem("Subsystems"), Service("Service slots"),
    Fighters("Fighter bay"), Drones("Drone bay"), Cargo("Cargo and holds"), Implants("Implants"), Other("Other"),
}

/**
 * EVE's inventory flag to the slot group the detail shows (the flag numbers are the SDE's invFlags): 11-18 low,
 * 19-26 mid, 27-34 high, 92-99 rigs, 125-132 subsystems, 164-171 structure services, 87 drones, 158-163 fighters,
 * 88-89 boosters and implants, 5 cargo with the ship hangar, fleet hangar and every specialised hold.
 */
fun slotOf(flag: Int): Slot = when (flag) {
    in 27..34 -> Slot.High
    in 19..26 -> Slot.Mid
    in 11..18 -> Slot.Low
    in 92..99 -> Slot.Rig
    in 125..132 -> Slot.Subsystem
    in 164..171 -> Slot.Service
    in 158..163 -> Slot.Fighters
    87 -> Slot.Drones
    88, 89 -> Slot.Implants
    5, 90, in 133..157, in 172..200 -> Slot.Cargo
    else -> Slot.Other
}

/**
 * One line of the item table: a type in a slot, how many were destroyed and how many dropped. [isCopy] is a blueprint
 * copy (ESI's `singleton` 2), which draws the image server's `bpc` picture and stays on its own line beside originals.
 */
data class KillItem(val typeId: Long, val slot: Slot, val destroyed: Long, val dropped: Long, val inContainer: Boolean = false, val isCopy: Boolean = false)

data class KillVictim(
    val characterId: Long?,
    val corporationId: Long?,
    val allianceId: Long?,
    val factionId: Long?,
    val shipTypeId: Long,
    val damageTaken: Long,
)

data class KillAttacker(
    val characterId: Long?,
    val corporationId: Long?,
    val allianceId: Long?,
    val factionId: Long?,
    val shipTypeId: Long?,
    val weaponTypeId: Long?,
    val damageDone: Long,
    val finalBlow: Boolean,
    val securityStatus: Double?,
)

/** A full killmail: attackers by damage (most first, the final blow first among equals) and the items by slot. */
data class Killmail(
    val id: Long,
    val time: String,
    val systemId: Long,
    val victim: KillVictim,
    val attackers: List<KillAttacker>,
    val items: List<KillItem>,
) {
    val finalBlow: KillAttacker? get() = attackers.firstOrNull { it.finalBlow }
    val totalDamage: Long get() = attackers.sumOf { it.damageDone }
    val destroyedCount: Long get() = items.sumOf { it.destroyed }
    val droppedCount: Long get() = items.sumOf { it.dropped }
    /** Items grouped by slot, in [Slot] order. */
    val bySlot: List<Pair<Slot, List<KillItem>>> get() = items.groupBy { it.slot }.toSortedMap().map { it.key to it.value }
    /** Every id the screen names: pilots, corporations, alliances, factions, ships, weapons, items and the system. */
    val ids: Set<Long> get() = buildSet {
        add(systemId); add(victim.shipTypeId)
        listOfNotNull(victim.characterId, victim.corporationId, victim.allianceId, victim.factionId).forEach(::add)
        attackers.forEach { a -> listOfNotNull(a.characterId, a.corporationId, a.allianceId, a.factionId, a.shipTypeId, a.weaponTypeId).forEach(::add) }
        items.forEach { add(it.typeId) }
    }.filter { it > 0 }.toSet()
}

/**
 * ESI's killmail as a [Killmail], or null without a victim ship. Items inside a container (a cargo can, a ship in a
 * hangar) are listed under their container's slot and marked [KillItem.inContainer]; the same type in the same place
 * is summed into one line.
 */
fun parseKillmail(o: JsonObject): Killmail? {
    val v = o["victim"] as? JsonObject ?: return null
    val ship = v.long("ship_type_id") ?: return null
    val attackers = o["attackers"].objects().map { a ->
        KillAttacker(
            characterId = a.long("character_id"),
            corporationId = a.long("corporation_id"),
            allianceId = a.long("alliance_id"),
            factionId = a.long("faction_id"),
            shipTypeId = a.long("ship_type_id"),
            weaponTypeId = a.long("weapon_type_id"),
            damageDone = a.long("damage_done") ?: 0L,
            finalBlow = a.bool("final_blow"),
            securityStatus = (a["security_status"] as? JsonPrimitive)?.doubleOrNull,
        )
    }.sortedWith(compareByDescending<KillAttacker> { it.damageDone }.thenByDescending { it.finalBlow })
    val lines = mutableListOf<KillItem>()
    fun walk(items: List<JsonObject>, parent: Slot?) {
        for (i in items) {
            val type = i.long("item_type_id") ?: continue
            val slot = parent ?: slotOf(i.int("flag") ?: 0)
            lines += KillItem(type, slot, i.long("quantity_destroyed") ?: 0L, i.long("quantity_dropped") ?: 0L, inContainer = parent != null, isCopy = i.long("singleton") == 2L)
            walk(i["items"].objects(), slot)
        }
    }
    walk(v["items"].objects(), null)
    val items = lines.groupBy { it.copy(destroyed = 0, dropped = 0) }
        .map { (k, same) -> k.copy(destroyed = same.sumOf { it.destroyed }, dropped = same.sumOf { it.dropped }) }
        .filter { it.destroyed > 0 || it.dropped > 0 }
    return Killmail(
        id = o.long("killmail_id") ?: 0L,
        time = o.text("killmail_time").orEmpty(),
        systemId = o.long("solar_system_id") ?: 0L,
        victim = KillVictim(v.long("character_id"), v.long("corporation_id"), v.long("alliance_id"), v.long("faction_id"), ship, v.long("damage_taken") ?: 0L),
        attackers = attackers,
        items = items,
    )
}

/** One attacker with names: [name] is the pilot, else the faction, else the ship (an NPC or a structure). */
data class AttackerUi(
    val attacker: KillAttacker,
    val name: String,
    val affiliation: String,
    val shipName: String?,
    val weaponName: String?,
    /** Share of the killmail's total damage, 0 to 1. */
    val share: Float,
    val isPilot: Boolean,
)

data class ItemUi(val item: KillItem, val name: String)

data class KillmailDetailUi(
    val ref: KillmailRef,
    val killmail: Killmail? = null,
    val shipName: String = "",
    val systemName: String = "",
    val victimName: String = "",
    val victimAffiliation: String = "",
    val attackers: List<AttackerUi> = emptyList(),
    val slots: List<Pair<Slot, List<ItemUi>>> = emptyList(),
    val loading: Boolean = false,
    val note: String? = null,
)

/** The detail's names from [n]; an id ESI could not name falls back to a plain label. Pure, for tests. */
fun buildDetail(ref: KillmailRef, km: Killmail, n: Map<Long, String>, pilotId: Long?): KillmailDetailUi {
    fun affiliation(corp: Long?, alliance: Long?) = listOfNotNull(corp?.let { n[it] ?: "Corporation $it" }, alliance?.let { n[it] ?: "Alliance $it" }).joinToString(" · ")
    val total = km.totalDamage.coerceAtLeast(1L)
    val attackers = km.attackers.map { a ->
        val name = a.characterId?.let { n[it] ?: "Pilot $it" } ?: a.factionId?.let { n[it] ?: "Faction $it" } ?: a.shipTypeId?.let { n[it] } ?: "Unknown"
        AttackerUi(
            attacker = a,
            name = name,
            affiliation = affiliation(a.corporationId, a.allianceId),
            shipName = a.shipTypeId?.let { n[it] ?: "Ship $it" },
            weaponName = a.weaponTypeId?.takeIf { it != a.shipTypeId }?.let { n[it] ?: "Type $it" },
            share = a.damageDone.toFloat() / total,
            isPilot = pilotId != null && a.characterId == pilotId,
        )
    }
    val v = km.victim
    return KillmailDetailUi(
        ref = ref,
        killmail = km,
        shipName = n[v.shipTypeId] ?: "Ship ${v.shipTypeId}",
        systemName = n[km.systemId] ?: "System ${km.systemId}",
        victimName = v.characterId?.let { n[it] ?: "Pilot $it" } ?: v.corporationId?.let { n[it] } ?: "Unknown",
        victimAffiliation = affiliation(v.corporationId, v.allianceId),
        attackers = attackers,
        slots = km.bySlot.map { (slot, items) -> slot to items.map { ItemUi(it, n[it.typeId] ?: "Type ${it.typeId}") }.sortedBy { it.name } },
    )
}

/** A row of the list with its names resolved. */
data class KillmailRowUi(
    val ref: KillmailRef,
    val shipName: String,
    val systemName: String,
    /** Loss: who landed the final blow. Kill: the victim and their corporation. */
    val counterpart: String,
)

/** The list's rows named from [n]: a loss names who landed the final blow, a kill names the victim and their corp. */
fun rowsFor(refs: List<KillmailRef>, n: Map<Long, String>): List<KillmailRowUi> = refs.map { r ->
    val counterpart = when (r.role) {
        KillRole.Loss -> r.finalCorpId?.let { n[it] ?: "Corporation $it" }.orEmpty()
        KillRole.Kill -> listOfNotNull(r.victimId?.let { n[it] ?: "Pilot $it" }, r.victimCorpId?.let { n[it] }).joinToString(" · ")
    }
    KillmailRowUi(r, n[r.shipTypeId] ?: "Ship ${r.shipTypeId}", n[r.systemId] ?: "System ${r.systemId}", counterpart)
}
