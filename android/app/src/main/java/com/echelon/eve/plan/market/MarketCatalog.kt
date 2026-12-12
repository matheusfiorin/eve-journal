package com.echelon.eve.plan.market

import com.echelon.eve.core.api.EchelonJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Locale

/** One item on the market: its type id, name and market group. */
data class CatalogItem(val id: Long, val name: String, val group: Int)

/** A market group: its name and the group above it (null at the top). */
data class CatalogGroup(val id: Int, val name: String, val parent: Int?)

/**
 * Every published market item and the market group tree (the Worker's /api/market/catalog, built by the pipeline's
 * marketCatalog from CCP's static data). ESI has no public search, so the Market screen searches this list on the
 * device. Pure: parsing, the tree and the ranking are tested on the JVM (MarketCatalogTest).
 */
class MarketCatalog(val version: String, val items: List<CatalogItem>, val groups: Map<Int, CatalogGroup>) {
    private val byId = items.associateBy { it.id }
    private val names = items.map { it.name.lowercase(Locale.ROOT) }
    private val itemsByGroup: Map<Int, List<CatalogItem>> = items.groupBy { it.group }
    private val childGroups: Map<Int?, List<CatalogGroup>> = groups.values.groupBy { it.parent }.mapValues { (_, list) -> list.sortedBy { it.name.lowercase(Locale.ROOT) } }

    fun item(id: Long): CatalogItem? = byId[id]
    /** The top-level groups, by name. */
    fun roots(): List<CatalogGroup> = childGroups[null].orEmpty()
    /** The groups directly under [id], by name. */
    fun subgroups(id: Int): List<CatalogGroup> = childGroups[id].orEmpty()
    /** The items directly in [id], in the document's order (the pipeline sorts them by name). */
    fun itemsIn(id: Int): List<CatalogItem> = itemsByGroup[id].orEmpty()

    /** The groups from the top down to [id] (the group itself last); empty for an unknown group. */
    fun path(id: Int): List<CatalogGroup> {
        val out = ArrayList<CatalogGroup>()
        var at: Int? = id
        while (at != null && out.size < MAX_DEPTH) { val g = groups[at] ?: break; out += g; at = g.parent }
        return out.asReversed()
    }

    // Each group's path from the top, in lower case, so a search for "implant" also finds items under Implants. Built
    // once: the catalog is shared by the process and searched off the main thread, possibly by two searches at once.
    private val pathText: Map<Int, String> = groups.keys.associateWith { g -> path(g).joinToString(" ") { it.name.lowercase(Locale.ROOT) } }
    private fun pathOf(group: Int): String = pathText[group].orEmpty()

    /**
     * Items whose name holds every word of [query], best first: the exact name, then names that start with the query,
     * then names where every word starts a word, then any other match. Words found only in the item's group path (a
     * search for "hardwiring industry") come after every name match. Ties go to the shorter name.
     */
    fun search(query: String, limit: Int = 100): List<CatalogItem> {
        val words = query.lowercase(Locale.ROOT).split(WHITESPACE).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val q = words.joinToString(" ")
        val hits = ArrayList<Pair<Int, Int>>()
        for (i in items.indices) {
            val name = names[i]
            val score = when {
                words.all { name.contains(it) } -> when {
                    name == q -> 0
                    name.startsWith(q) -> 1
                    words.all { w -> startsWord(name, w) } -> 2
                    else -> 3
                }
                words.all { name.contains(it) || pathOf(items[i].group).contains(it) } -> 4
                else -> continue
            }
            hits += score to i
        }
        return hits.sortedWith(compareBy<Pair<Int, Int>> { it.first }.thenBy { names[it.second].length }.thenBy { names[it.second] })
            .take(limit).map { items[it.second] }
    }

    companion object {
        private const val MAX_DEPTH = 20
        private val WHITESPACE = Regex("\\s+")
        private fun startsWord(name: String, word: String): Boolean {
            var from = 0
            while (true) {
                val at = name.indexOf(word, from)
                if (at < 0) return false
                if (at == 0 || !name[at - 1].isLetterOrDigit()) return true
                from = at + 1
            }
        }

        /** Reads the Worker's catalog document; null when it is not one. Rows that don't fit are skipped. */
        fun parse(text: String): MarketCatalog? {
            val root = runCatching { EchelonJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            val types = root["types"] as? JsonArray ?: return null
            val groupsJson = root["groups"] as? JsonObject ?: return null
            val groups = HashMap<Int, CatalogGroup>(groupsJson.size)
            for ((key, value) in groupsJson) {
                val id = key.toIntOrNull() ?: continue
                val row = value as? JsonArray ?: continue
                val name = (row.getOrNull(0) as? JsonPrimitive)?.contentOrNull ?: continue
                val parent = (row.getOrNull(1) as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
                groups[id] = CatalogGroup(id, name, parent)
            }
            // A parent the document doesn't hold makes the group a top-level one rather than an orphan nobody can reach.
            groups.replaceAll { _, g -> if (g.parent != null && g.parent !in groups) g.copy(parent = null) else g }
            val items = ArrayList<CatalogItem>(types.size)
            for (value in types) {
                val row = value as? JsonArray ?: continue
                val id = (row.getOrNull(0) as? JsonPrimitive)?.longOrNull ?: continue
                val name = (row.getOrNull(1) as? JsonPrimitive)?.contentOrNull ?: continue
                val group = (row.getOrNull(2) as? JsonPrimitive)?.intOrNull ?: continue
                items += CatalogItem(id, name, group)
            }
            return MarketCatalog((root["version"] as? JsonPrimitive)?.contentOrNull ?: "", items, groups)
        }
    }
}
