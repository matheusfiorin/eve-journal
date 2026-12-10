package com.echelon.eve.fly.fitting

import com.echelon.eve.AppContainer
import com.echelon.eve.fly.itembrowser.Group
import com.echelon.eve.fly.itembrowser.HitKind
import com.echelon.eve.fly.itembrowser.ItemCatalog
import com.echelon.eve.fly.itembrowser.ItemRow
import com.echelon.eve.fly.itembrowser.SearchHit
import com.echelon.eve.fly.itembrowser.TypeInfo
import com.echelon.eve.fly.itembrowser.itemCatalog
import com.echelon.eve.fly.itembrowser.rankSearch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.WeakHashMap

/*
 * What the fit editor's pickers list, read through the item database's catalog (public ESI, kept for the process), so a
 * group opened in one place is already read in the other. A picker browses one EVE category: ships (6) for a new fit's
 * hull, modules (7) for an empty slot, subsystems (32) for a subsystem slot, drones (18). Rigs share the module category
 * under groups EVE names "Rig …", so a rig slot lists those and the other racks the rest; whether a module really goes in
 * the tapped rack is the engine's call (place()), since a group never says. Charges come from the module's own dogma: the
 * groups its chargeGroup attributes name, of its charge size, small enough for its capacity.
 */

enum class PickKind { Hull, Module, Drone }

/** The EVE category a picker browses: subsystems have their own, every other rack takes modules. */
fun pickCategory(kind: PickKind, rack: String?): Int = when (kind) {
    PickKind.Hull -> 6
    PickKind.Drone -> 18
    PickKind.Module -> if (rack == "sub") 32 else 7
}

/** The groups a picker offers: a rig slot only EVE's "Rig …" groups, a high, mid or low slot every other module group. */
fun pickerGroups(groups: List<Group>, kind: PickKind, rack: String?): List<Group> = when {
    kind != PickKind.Module || rack == "sub" -> groups
    rack == "rig" -> groups.filter { it.name.startsWith("Rig ") }
    else -> groups.filterNot { it.name.startsWith("Rig ") }
}

/** chargeGroup1–5, then 6–8, which newer modules use: the groups of charges a module loads. */
val CHARGE_GROUP_ATTRIBUTES = listOf(604, 605, 606, 609, 610, 2076, 2077, 2078)

fun chargeGroups(dogma: Map<Int, Double>): List<Int> = CHARGE_GROUP_ATTRIBUTES.mapNotNull { dogma[it]?.toInt()?.takeIf { g -> g > 0 } }.distinct()

/**
 * Whether [module] takes [charge]: published, of the module's charge size when it has one (a small autocannon takes S
 * ammo only), and no bigger than the module holds (a small capacitor booster can't load a Cap Booster 800).
 */
fun takesCharge(module: TypeInfo, charge: TypeInfo): Boolean {
    if (!charge.published) return false
    val size = module.dogma[ModuleVariants.CHARGE_SIZE]
    if (size != null && charge.dogma[ModuleVariants.CHARGE_SIZE] != size) return false
    val room = module.capacity?.takeIf { it > 0 } ?: return true
    return (charge.volume ?: 0.0) <= room + 1e-9
}

/** The charges among [candidates] that [module] can load, by name. */
fun chargesFor(module: TypeInfo, candidates: List<TypeInfo>): List<TypeRef> =
    candidates.filter { takesCharge(module, it) }.distinctBy { it.id }.map { TypeRef(it.id, it.name) }.sortedBy { it.name.lowercase() }

class FitCatalog(private val catalog: ItemCatalog, private val parallel: Int = 8) {
    private suspend fun <T, R> List<T>.mapLimited(f: suspend (T) -> R): List<R> = coroutineScope {
        val gate = Semaphore(parallel)
        map { async { gate.withPermit { f(it) } } }.awaitAll()
    }

    /** The groups a picker browses, by name; null when ESI would not say. */
    suspend fun groups(kind: PickKind, rack: String?): List<Group>? = catalog.groupsOf(pickCategory(kind, rack))?.let { pickerGroups(it, kind, rack) }

    /** A group's published types, by name; null when ESI would not say. */
    suspend fun items(groupId: Int): List<ItemRow>? = catalog.itemsOf(groupId)

    /**
     * Searches what has been read in [groups] (their names, and the types of the ones opened here or in the item
     * database), plus EVE's exact-name lookup, keeping only hits inside those groups: a hull search finds no modules.
     */
    suspend fun search(query: String, groups: List<Group>): List<SearchHit> {
        val ids = groups.map { it.id }.toSet()
        suspend fun inside(h: SearchHit): Boolean = when (h.kind) {
            HitKind.Category -> false
            HitKind.Group -> h.id.toInt() in ids
            // Types already read come from the catalog's memory; only an exact-name hit costs a read.
            HitKind.Item -> catalog.type(h.id)?.groupId in ids
        }
        val exact = catalog.search(query).filter { inside(it) }
        val local = rankSearch(query, groups.map { SearchHit(HitKind.Group, it.id.toLong(), it.name) } + catalog.loaded().filter { it.kind == HitKind.Item && inside(it) })
        return (exact + local).distinctBy { it.kind to it.id }.take(50)
    }

    /** The charges [module] can load, by name: empty when it loads none, null when ESI would not describe it or its charge groups. */
    suspend fun charges(module: Long): List<TypeRef>? {
        val m = catalog.type(module) ?: return null
        val groups = chargeGroups(m.dogma).takeIf { it.isNotEmpty() } ?: return emptyList()
        val read = groups.mapLimited { catalog.group(it) }.filterNotNull().takeIf { it.isNotEmpty() } ?: return null
        return chargesFor(m, read.flatMap { it.typeIds }.distinct().mapLimited { catalog.type(it) }.filterNotNull())
    }
}

private val fitCatalogs = WeakHashMap<AppContainer, FitCatalog>()

/** One per app, over the item database's catalog. */
val AppContainer.fitCatalog: FitCatalog get() = synchronized(fitCatalogs) { fitCatalogs.getOrPut(this) { FitCatalog(itemCatalog) } }
