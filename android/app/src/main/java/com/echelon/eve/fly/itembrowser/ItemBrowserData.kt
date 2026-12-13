package com.echelon.eve.fly.itembrowser

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/*
 * The item database (Evanova's ItemDatabaseActivity): EVE's static data browsed as category → group → item, with an
 * item's description, attributes, required skills and market group path. It reads the public ESI universe, market
 * group and dogma routes (the same ones the skill browser and the mining planner read), keeps what it read for the
 * life of the process, and searches what has been read so far plus EVE's exact-name lookup. Nothing here touches
 * Android, so the parsing, formatting and search are tested on the JVM (ItemBrowserTest).
 */

data class Category(val id: Int, val name: String, val groupIds: List<Int>)
data class Group(val id: Int, val name: String, val categoryId: Int, val typeIds: List<Long>)
data class ItemRow(val id: Long, val name: String, val groupId: Int)

/** A type as ESI describes it (universe/types/{id}/), with its dogma attributes as id → value. */
data class TypeInfo(
    val id: Long,
    val name: String,
    val description: String,
    val groupId: Int,
    val marketGroupId: Int?,
    val published: Boolean,
    val volume: Double?,
    val packagedVolume: Double?,
    val mass: Double?,
    val capacity: Double?,
    val radius: Double?,
    val portionSize: Int?,
    val dogma: Map<Int, Double>,
)

data class MarketGroup(val id: Int, val name: String, val parentId: Int?)

/** A dogma attribute's metadata (dogma/attributes/{id}/): what to call it and which unit its value is in. */
data class AttributeInfo(val id: Int, val name: String, val displayName: String?, val unitId: Int?, val published: Boolean)

data class RequiredSkill(val skillId: Long, val name: String, val level: Int)
data class AttributeRow(val attributeId: Int, val label: String, val value: String)

data class ItemDetail(
    val id: Long,
    val name: String,
    val description: String,
    val group: Group?,
    val category: Category?,
    /** Market group names from the root down, empty when the item is not on the market. */
    val marketPath: List<String>,
    /** Volume, mass and the other fields ESI gives on the type itself, already formatted. */
    val basics: List<AttributeRow>,
    val attributes: List<AttributeRow>,
    val requiredSkills: List<RequiredSkill>,
)

enum class HitKind { Category, Group, Item }

/** A search result: what it is, its id, its name and where it sits (the category of a group, the group of an item). */
data class SearchHit(val kind: HitKind, val id: Long, val name: String, val context: String? = null)

// ---- parsing -----------------------------------------------------------------------------------------------------

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.dbl(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.ids(key: String): List<Long> = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.longOrNull } ?: emptyList()

/** A published category, or null (unpublished categories hold developer and NPC-only items). */
fun parseCategory(o: JsonObject): Category? {
    if (o.bool("published") == false) return null
    val id = o.int("category_id") ?: return null
    return Category(id, o.str("name") ?: return null, o.ids("groups").map { it.toInt() })
}

fun parseGroup(o: JsonObject): Group? {
    if (o.bool("published") == false) return null
    val id = o.int("group_id") ?: return null
    return Group(id, o.str("name") ?: return null, o.int("category_id") ?: return null, o.ids("types"))
}

fun parseType(o: JsonObject): TypeInfo? {
    val id = o.long("type_id") ?: return null
    val dogma = (o["dogma_attributes"] as? JsonArray)?.mapNotNull { a ->
        val obj = a as? JsonObject ?: return@mapNotNull null
        val attr = obj.int("attribute_id") ?: return@mapNotNull null
        attr to (obj.dbl("value") ?: return@mapNotNull null)
    }?.toMap() ?: emptyMap()
    return TypeInfo(
        id = id,
        name = o.str("name") ?: return null,
        description = cleanDescription(o.str("description").orEmpty()),
        groupId = o.int("group_id") ?: return null,
        marketGroupId = o.int("market_group_id"),
        published = o.bool("published") ?: true,
        volume = o.dbl("volume"),
        packagedVolume = o.dbl("packaged_volume"),
        mass = o.dbl("mass"),
        capacity = o.dbl("capacity"),
        radius = o.dbl("radius"),
        portionSize = o.int("portion_size"),
        dogma = dogma,
    )
}

fun parseMarketGroup(o: JsonObject): MarketGroup? {
    val id = o.int("market_group_id") ?: return null
    return MarketGroup(id, o.str("name") ?: return null, o.int("parent_group_id"))
}

fun parseAttributeInfo(o: JsonObject): AttributeInfo? {
    val id = o.int("attribute_id") ?: return null
    return AttributeInfo(id, o.str("name") ?: "Attribute $id", o.str("display_name")?.takeIf { it.isNotBlank() }, o.int("unit_id"), o.bool("published") ?: false)
}

/** EVE's descriptions carry markup (font, links to show-info, line breaks); this keeps the words and the paragraphs. */
fun cleanDescription(html: String): String = html
    .replace(Regex("(?i)<br\\s*/?>"), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
    .replace("\r\n", "\n")
    .replace(Regex("[ \\t]+\n"), "\n")
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()

/** Required skill attribute ids (skill, level), in EVE's order: primary, secondary, tertiary, then 4–6. */
val REQUIRED_SKILL_ATTRIBUTES = listOf(182 to 277, 183 to 278, 184 to 279, 1285 to 1286, 1289 to 1287, 1290 to 1288)
private val SKILL_ATTRIBUTE_IDS = REQUIRED_SKILL_ATTRIBUTES.flatMap { listOf(it.first, it.second) }.toSet()

/** The type's required skills as (skill id, level), skipping empty slots. */
fun requiredSkills(dogma: Map<Int, Double>): List<Pair<Long, Int>> = REQUIRED_SKILL_ATTRIBUTES.mapNotNull { (skill, level) ->
    val id = dogma[skill]?.toLong()?.takeIf { it > 0 } ?: return@mapNotNull null
    id to (dogma[level]?.toInt() ?: 1)
}

// ---- formatting --------------------------------------------------------------------------------------------------

private val SYMBOLS = DecimalFormatSymbols(Locale.US)
private fun num(v: Double): String = (if (kotlin.math.abs(v) >= 100) DecimalFormat("#,##0.#", SYMBOLS) else DecimalFormat("#,##0.###", SYMBOLS)).format(v)
private fun pct(v: Double): String = "${num(v)} %"

private val SIZE_CLASS = mapOf(1 to "Small", 2 to "Medium", 3 to "Large", 4 to "X-Large")

/**
 * An attribute value in its unit, the way EVE's show-info window prints it. The unit ids are CCP's dogma units:
 * the percentage kinds differ in how the stored multiplier turns into a percent (109: 1.1 → 10 %, 108/111: 0.9 → 10 %,
 * 127: 0.25 → 25 %), milliseconds read as seconds, and a typeID value is the name of another type when [typeName] knows it.
 */
fun formatAttributeValue(unitId: Int?, value: Double, typeName: (Long) -> String? = { null }): String = when (unitId) {
    1 -> "${num(value)} m"
    2 -> "${num(value)} kg"
    3 -> "${num(value)} s"
    8 -> "${num(value)} m²"
    9 -> "${num(value)} m³"
    // 11 is "Acceleration" in CCP's unit table, but its display name is m/sec and maxVelocity uses it.
    10, 11 -> "${num(value)} m/s"
    101 -> "${num(value / 1000)} s"
    104 -> "${num(value)}x"
    105, 121, 124 -> pct(value)
    106 -> "${num(value)} tf"
    107 -> "${num(value)} MW"
    108, 111 -> pct((1 - value) * 100)
    109 -> pct((value - 1) * 100)
    112 -> "${num(value)} rad/s"
    113 -> "${num(value)} HP"
    114 -> "${num(value)} GJ"
    116 -> typeName(value.toLong()) ?: "Type ${value.toLong()}"
    117 -> SIZE_CLASS[value.toInt()] ?: num(value)
    120 -> "${num(value)} points"
    126 -> "${num(value)} ly"
    127 -> pct(value * 100)
    128 -> "${num(value)} Mbit/s"
    129 -> "${num(value)} h"
    133 -> "${num(value)} ISK"
    134 -> "${num(value)} m³/h"
    135 -> "${num(value)} AU"
    137 -> if (value != 0.0) "Yes" else "No"
    139 -> "+${num(value)}"
    140 -> "Level ${value.toInt()}"
    else -> num(value)
}

/** The fields ESI gives on the type itself, in show-info's order, skipping the ones it leaves out or at zero. */
fun basicsOf(t: TypeInfo): List<AttributeRow> = listOfNotNull(
    t.volume?.takeIf { it > 0 }?.let { AttributeRow(-1, "Volume", formatAttributeValue(9, it)) },
    t.packagedVolume?.takeIf { it > 0 && it != t.volume }?.let { AttributeRow(-2, "Packaged volume", formatAttributeValue(9, it)) },
    t.mass?.takeIf { it > 0 }?.let { AttributeRow(-3, "Mass", formatAttributeValue(2, it)) },
    t.capacity?.takeIf { it > 0 }?.let { AttributeRow(-4, "Capacity", formatAttributeValue(9, it)) },
    t.radius?.takeIf { it > 0 }?.let { AttributeRow(-5, "Radius", formatAttributeValue(1, it)) },
    t.portionSize?.takeIf { it > 1 }?.let { AttributeRow(-6, "Portion size", num(it.toDouble())) },
)

/** The attribute table: published attributes with a display name, skill requirements left out (they have their own list). */
fun attributeRows(dogma: Map<Int, Double>, infos: Map<Int, AttributeInfo>, typeName: (Long) -> String? = { null }): List<AttributeRow> =
    dogma.mapNotNull { (id, value) ->
        if (id in SKILL_ATTRIBUTE_IDS) return@mapNotNull null
        val info = infos[id] ?: return@mapNotNull null
        if (!info.published) return@mapNotNull null
        val label = info.displayName ?: return@mapNotNull null
        AttributeRow(id, label, formatAttributeValue(info.unitId, value, typeName))
    }.sortedWith(compareBy({ it.label.lowercase() }, { it.attributeId }))

// ---- search ------------------------------------------------------------------------------------------------------

/**
 * Ranks [entries] against [query]: whole name first, then names that start with it, then a word that starts with it,
 * then anywhere in the name; shorter names first inside a rank, then by name. Case is ignored; under two letters
 * nothing matches (a single letter matches half the database).
 */
fun rankSearch(query: String, entries: Collection<SearchHit>, limit: Int = 50): List<SearchHit> {
    val q = query.trim().lowercase()
    if (q.length < 2) return emptyList()
    fun rank(name: String): Int? {
        val n = name.lowercase()
        return when {
            n == q -> 0
            n.startsWith(q) -> 1
            n.split(' ', '-', '\'', '(').any { it.startsWith(q) } -> 2
            n.contains(q) -> 3
            else -> null
        }
    }
    return entries.mapNotNull { e -> rank(e.name)?.let { it to e } }
        .distinctBy { (_, e) -> e.kind to e.id }
        .sortedWith(compareBy({ it.first }, { it.second.name.length }, { it.second.name.lowercase() }, { it.second.kind.ordinal }))
        .take(limit)
        .map { it.second }
}

// ---- the catalog -------------------------------------------------------------------------------------------------

/**
 * Reads and keeps the item database. [get] fetches a public ESI path as an object, [getArray] as an array (the root
 * category list), [lookupNames] resolves exact names (POST universe/ids/, answering inventory_types) and [names]
 * resolves ids to names (POST universe/names/). Every miss returns null and is asked again next time.
 */
class ItemCatalog(
    private val get: suspend (String) -> JsonObject?,
    private val getArray: suspend (String) -> JsonArray?,
    private val lookupNames: suspend (List<String>) -> JsonObject? = { null },
    private val names: suspend (List<Long>) -> Map<Long, String> = { emptyMap() },
    private val parallel: Int = 8,
) {
    private val categories = ConcurrentHashMap<Int, Category>()
    private val groups = ConcurrentHashMap<Int, Group>()
    private val types = ConcurrentHashMap<Long, TypeInfo>()
    private val marketGroups = ConcurrentHashMap<Int, MarketGroup>()
    private val attributes = ConcurrentHashMap<Int, AttributeInfo>()
    private val typeNames = ConcurrentHashMap<Long, String>()
    /** Paths that answered with something unpublished: asked once, never shown. */
    private val unpublished: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile private var categoryIds: List<Int>? = null

    private suspend fun <T : Any> read(path: String, parse: (JsonObject) -> T?): T? {
        if (path in unpublished) return null
        val o = get(path) ?: return null
        return parse(o) ?: run { unpublished += path; null }
    }

    private suspend fun <T, R> List<T>.mapLimited(f: suspend (T) -> R): List<R> = coroutineScope {
        val gate = Semaphore(parallel)
        map { async { gate.withPermit { f(it) } } }.awaitAll()
    }

    suspend fun category(id: Int): Category? = categories[id] ?: read("universe/categories/$id/", ::parseCategory)?.also { categories[id] = it }
    suspend fun group(id: Int): Group? = groups[id] ?: read("universe/groups/$id/", ::parseGroup)?.also { groups[id] = it }
    suspend fun type(id: Long): TypeInfo? = types[id] ?: read("universe/types/$id/", ::parseType)?.also { types[id] = it; typeNames[id] = it.name }
    private suspend fun marketGroup(id: Int): MarketGroup? = marketGroups[id] ?: read("markets/groups/$id/", ::parseMarketGroup)?.also { marketGroups[id] = it }
    private suspend fun attribute(id: Int): AttributeInfo? = attributes[id] ?: read("dogma/attributes/$id/", ::parseAttributeInfo)?.also { attributes[id] = it }

    /** Every published category, by name; null when ESI would not list them. */
    suspend fun categories(): List<Category>? {
        val ids = categoryIds ?: getArray("universe/categories/")?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.also { categoryIds = it } ?: return null
        return ids.mapLimited { category(it) }.filterNotNull().sortedBy { it.name.lowercase() }
    }

    /** The published groups of a category, by name; null when the category could not be read. */
    suspend fun groupsOf(categoryId: Int): List<Group>? {
        val cat = category(categoryId) ?: return null
        return cat.groupIds.mapLimited { group(it) }.filterNotNull().filter { it.typeIds.isNotEmpty() }.sortedBy { it.name.lowercase() }
    }

    /** The published items of a group, by name; null when the group could not be read. */
    suspend fun itemsOf(groupId: Int): List<ItemRow>? {
        val g = group(groupId) ?: return null
        return g.typeIds.mapLimited { type(it) }.filterNotNull().filter { it.published }
            .map { ItemRow(it.id, it.name, it.groupId) }.sortedBy { it.name.lowercase() }
    }

    /** The market group names from the root down to [id] (at most 12 levels, which stops a loop in bad data). */
    suspend fun marketPath(id: Int?): List<String> {
        val path = mutableListOf<String>()
        var next = id
        while (next != null && path.size < 12) {
            val g = marketGroup(next) ?: break
            path.add(0, g.name)
            next = g.parentId
        }
        return path
    }

    /** Everything the detail page shows; null when ESI would not describe the type. */
    suspend fun detail(typeId: Long): ItemDetail? {
        val t = type(typeId) ?: return null
        val group = group(t.groupId)
        val category = group?.let { category(it.categoryId) }
        val infos = t.dogma.keys.filter { it !in SKILL_ATTRIBUTE_IDS }.toList().mapLimited { attribute(it) }.filterNotNull().associateBy { it.id }
        val skills = requiredSkills(t.dogma)
        // Skill names and the types some attributes point at (a charge's launcher, a hull's racial skill) by name.
        val referenced = skills.map { it.first } + t.dogma.filter { (id, _) -> infos[id]?.unitId == 116 }.map { it.value.toLong() }
        val missing = referenced.filter { it > 0 && !typeNames.containsKey(it) }.distinct()
        if (missing.isNotEmpty()) runCatching { names(missing) }.getOrNull()?.let { typeNames.putAll(it) }
        return ItemDetail(
            id = t.id,
            name = t.name,
            description = t.description,
            group = group,
            category = category,
            marketPath = marketPath(t.marketGroupId),
            basics = basicsOf(t),
            attributes = attributeRows(t.dogma, infos) { typeNames[it] },
            requiredSkills = skills.map { (id, level) -> RequiredSkill(id, typeNames[id] ?: "Skill $id", level) },
        )
    }

    /** Everything read so far, as search entries. */
    fun loaded(): List<SearchHit> =
        categories.values.map { SearchHit(HitKind.Category, it.id.toLong(), it.name) } +
            groups.values.map { SearchHit(HitKind.Group, it.id.toLong(), it.name, categories[it.categoryId]?.name) } +
            types.values.filter { it.published }.map { SearchHit(HitKind.Item, it.id, it.name, groups[it.groupId]?.name) }

    /**
     * Searches what has been read so far, and asks EVE for an item with exactly that name (a pasted name from the
     * client always lands, even in a category nobody has opened). The exact match goes first.
     */
    suspend fun search(query: String): List<SearchHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val exact = runCatching { lookupNames(listOf(q)) }.getOrNull()
            ?.let { it["inventory_types"] as? JsonArray }
            ?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val id = o.long("id") ?: return@mapNotNull null
                val t = type(id)
                if (t != null && !t.published) return@mapNotNull null
                SearchHit(HitKind.Item, id, t?.name ?: o.str("name") ?: return@mapNotNull null, t?.let { group(it.groupId)?.name })
            }.orEmpty()
        val local = rankSearch(q, loaded())
        return (exact + local).distinctBy { it.kind to it.id }.take(50)
    }
}

// ---- the browser's state -----------------------------------------------------------------------------------------

/** Where the browser is: the root, a category's groups, a group's items or an item. [title] labels the breadcrumb. */
sealed class ItemPage(val title: String) {
    data object Categories : ItemPage("Categories")
    data class Groups(val categoryId: Int, val name: String) : ItemPage(name)
    data class Items(val groupId: Int, val name: String) : ItemPage(name)
    data class Detail(val typeId: Long, val name: String) : ItemPage(name)
}

data class ItemBrowserUi(
    val stack: List<ItemPage> = listOf(ItemPage.Categories),
    val categories: List<Category>? = null,
    val groups: Map<Int, List<Group>> = emptyMap(),
    val items: Map<Int, List<ItemRow>> = emptyMap(),
    val details: Map<Long, ItemDetail> = emptyMap(),
    val loading: Boolean = false,
    val note: String? = null,
    val query: String = "",
    val searching: Boolean = false,
    val hits: List<SearchHit> = emptyList(),
    /** The flying pilot's trained level per skill, to mark required skills met or missing; empty without a pilot. */
    val trained: Map<Long, Int> = emptyMap(),
) {
    val page: ItemPage get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1
    val inSearch: Boolean get() = query.trim().length >= 2
}
