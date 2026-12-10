package com.echelon.eve.fly.fitting

import com.echelon.eve.AppContainer
import com.echelon.eve.core.cache.atomicWrite
import com.echelon.eve.core.esi.EveNames
import com.echelon.eve.core.esi.eveNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/*
 * The dogma pack: the slice of EVE's static data the fitting simulator's JavaScript dogma engine (run in QuickJS through
 * the PlannerBridge) needs to fit one ship. The engine applies skills, so the pack always carries the character type
 * and every published skill; then the effects those types carry and every attribute a type or an effect names. It
 * reads the same public ESI routes as the item database (universe/types, universe/groups, dogma/effects,
 * dogma/attributes), keeps them trimmed to the fields the engine reads, and keeps them on disk for a month, so the
 * ~500 skills are read once per patch rather than once per launch. Nothing here touches Android (DogmaPackLoaderTest).
 *
 * The pack: {"types": {"<id>": type}, "effects": {"<id>": effect}, "attributes": {"<id>": attribute}}, ids as strings.
 */

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.longs(key: String): List<Long> = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.longOrNull } ?: emptyList()
/** The [field] of each object in the array under [key] (dogma_effects' effect_id, modifiers' attribute ids). */
private fun JsonObject.each(key: String, field: String): List<Int> = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.int(field) } ?: emptyList()
private fun JsonObject.keep(fields: Set<String>): JsonObject = JsonObject(filterKeys { it in fields })

/** The fields of ESI's objects the engine reads; the rest (descriptions above all) would only weigh down the bridge. */
val TYPE_FIELDS = setOf("type_id", "name", "group_id", "published", "mass", "capacity", "volume", "radius", "dogma_attributes", "dogma_effects")
val EFFECT_FIELDS = setOf("effect_id", "name", "effect_category", "modifiers", "duration_attribute_id", "discharge_attribute_id", "range_attribute_id",
    "falloff_attribute_id", "tracking_speed_attribute_id", "is_offensive", "is_assistance")
val ATTRIBUTE_FIELDS = setOf("attribute_id", "name", "default_value", "stackable", "high_is_good", "unit_id")
/** The effect fields that name an attribute: an activation's cycle time, capacitor use, optimal, falloff and tracking. */
private val EFFECT_ATTRIBUTE_FIELDS = listOf("duration_attribute_id", "discharge_attribute_id", "range_attribute_id", "falloff_attribute_id", "tracking_speed_attribute_id")

/** A group as far as the pack cares: its category (the engine tells ships, modules, charges and skills apart by it) and its types. */
private data class GroupInfo(val categoryId: Int, val published: Boolean, val types: List<Long>)

/**
 * Builds dogma packs. [get] fetches a public ESI path as an object (null on any failure), [lookupNames] resolves exact
 * names (POST universe/ids/, answering inventory_types). [file] keeps what was read between launches; [version] names
 * what it was read under (the ESI compatibility date), so a new pin starts over. A miss is skipped and asked again next time.
 */
class DogmaPackLoader(
    private val get: suspend (String) -> JsonObject?,
    private val lookupNames: suspend (List<String>) -> JsonObject? = { null },
    private val file: File? = null,
    private val version: String = "1",
    private val parallel: Int = 8,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // Asked with containsKey: `key in` a ConcurrentHashMap means its legacy contains(), which looks among the values.
    private val types = ConcurrentHashMap<Long, JsonObject>()
    private val effects = ConcurrentHashMap<Int, JsonObject>()
    private val attributes = ConcurrentHashMap<Int, JsonObject>()
    private val groups = ConcurrentHashMap<Int, GroupInfo>()
    private val nameIds = ConcurrentHashMap<String, Long>()
    @Volatile private var skillGroupIds: List<Int>? = null
    /** Something was read from ESI since the file was last written. */
    private val dirty = AtomicBoolean(false)
    @Volatile private var restored = false
    // One pack at a time: a second screen asking for the same ship waits and finds everything read, instead of reading it twice.
    private val mutex = Mutex()

    private suspend fun fetch(path: String): JsonObject? = runCatching { get(path) }.getOrNull()

    private suspend fun <T, R> List<T>.mapLimited(f: suspend (T) -> R): List<R> = coroutineScope {
        val gate = Semaphore(parallel)
        map { async { gate.withPermit { f(it) } } }.awaitAll()
    }

    private suspend fun group(id: Int): GroupInfo? = groups[id] ?: fetch("universe/groups/$id/")?.let { o ->
        GroupInfo(o.int("category_id") ?: return@let null, o.bool("published") ?: true, o.longs("types"))
    }?.also { groups[id] = it; dirty.set(true) }

    private suspend fun effect(id: Int): JsonObject? = effects[id] ?: fetch("dogma/effects/$id/")?.takeIf { it.int("effect_id") != null }
        ?.keep(EFFECT_FIELDS)?.also { effects[id] = it; dirty.set(true) }

    private suspend fun attribute(id: Int): JsonObject? = attributes[id] ?: fetch("dogma/attributes/$id/")?.takeIf { it.int("attribute_id") != null }
        ?.keep(ATTRIBUTE_FIELDS)?.also { attributes[id] = it; dirty.set(true) }

    /** Every type of the published skill groups (category 16); unpublished skills are dropped once their type is read. */
    private suspend fun skillTypeIds(): List<Long> {
        val ids = skillGroupIds ?: fetch("universe/categories/$SKILLS/")?.longs("groups")?.map { it.toInt() }?.also { skillGroupIds = it; dirty.set(true) } ?: return emptyList()
        ids.filter { !groups.containsKey(it) }.mapLimited { group(it) }
        return ids.mapNotNull { groups[it] }.filter { it.published }.flatMap { it.types }
    }

    /**
     * Reads the types not held yet: the types first, then their groups once each (many modules share a group, and
     * asking per type would read it once per module), then each type trimmed with its category added.
     */
    private suspend fun loadTypes(ids: List<Long>) {
        val raw = ids.filter { !types.containsKey(it) }.mapLimited { id -> fetch("universe/types/$id/")?.takeIf { it.long("type_id") != null }?.let { id to it } }.filterNotNull()
        raw.mapNotNull { (_, o) -> o.int("group_id") }.distinct().filter { !groups.containsKey(it) }.mapLimited { group(it) }
        for ((id, o) in raw) {
            // Without its category the engine cannot tell what the type is: skip it and ask again next time.
            val category = o.int("group_id")?.let { groups[it] }?.categoryId ?: continue
            types[id] = JsonObject(o.keep(TYPE_FIELDS) + ("category_id" to JsonPrimitive(category)))
            dirty.set(true)
        }
    }

    /**
     * The pack for a fit of [typeIds] (the hull, its modules, charges, drones), with the character type and every
     * published skill. A type, effect or attribute ESI would not describe is left out; null only when none of
     * [typeIds] could be read (or nothing at all, for an empty list), since a pack without the ship fits nothing.
     */
    suspend fun pack(typeIds: Collection<Long>): JsonObject? = mutex.withLock {
        restore()
        val asked = typeIds.distinct()
        val skills = skillTypeIds()
        loadTypes((asked + CHARACTER + skills).distinct())
        val keepIds = (asked + CHARACTER).toSet()
        val packTypes = (asked + CHARACTER + skills).distinct().mapNotNull { id ->
            types[id]?.takeIf { id in keepIds || it.bool("published") != false }?.let { id to it }
        }
        val effectIds = packTypes.flatMap { (_, t) -> t.each("dogma_effects", "effect_id") }.distinct()
        effectIds.filter { !effects.containsKey(it) }.mapLimited { effect(it) }
        val packEffects = effectIds.mapNotNull { id -> effects[id]?.let { id to it } }
        val attributeIds = (packTypes.flatMap { (_, t) -> t.each("dogma_attributes", "attribute_id") } +
            packEffects.flatMap { (_, e) -> e.each("modifiers", "modified_attribute_id") + e.each("modifiers", "modifying_attribute_id") + EFFECT_ATTRIBUTE_FIELDS.mapNotNull { e.int(it) } })
            .filter { it > 0 }.distinct()
        attributeIds.filter { !attributes.containsKey(it) }.mapLimited { attribute(it) }
        save()
        val haveShip = if (asked.isEmpty()) packTypes.isNotEmpty() else asked.any { types.containsKey(it) }
        if (!haveShip) null else buildJsonObject {
            put("types", JsonObject(packTypes.associate { (id, t) -> id.toString() to t }))
            put("effects", JsonObject(packEffects.associate { (id, e) -> id.toString() to e }))
            put("attributes", JsonObject(attributeIds.mapNotNull { id -> attributes[id]?.let { id.toString() to it } }.toMap()))
        }
    }

    /**
     * Exact item names to type ids (an EFT fit's lines), asking ESI only for names not resolved before, at most 500 a
     * call as universe/ids allows. Keyed by the name as given; a name ESI does not know, or a batch that failed, is absent.
     */
    suspend fun idsByName(names: Collection<String>): Map<String, Long> {
        val wanted = names.distinct().filter { it.isNotBlank() }
        val missing = wanted.map { it.trim() }.distinctBy { it.lowercase() }.filter { !nameIds.containsKey(it.lowercase()) }
        for (chunk in missing.chunked(NAMES_PER_CALL)) {
            val rows = runCatching { lookupNames(chunk) }.getOrNull()?.get("inventory_types") as? JsonArray ?: continue
            for (row in rows) {
                val o = row as? JsonObject ?: continue
                // ESI matches regardless of case and answers with EVE's spelling, so names are matched lower-cased.
                nameIds[(o.str("name") ?: continue).lowercase()] = o.long("id") ?: continue
            }
        }
        return wanted.mapNotNull { n -> nameIds[n.trim().lowercase()]?.let { n to it } }.toMap()
    }

    private suspend fun restore() {
        if (restored) return
        restored = true
        val f = file ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                if (!f.exists()) return@runCatching
                val root = Json.parseToJsonElement(f.readText()) as JsonObject
                if (root.str("version") != version || clock() - (root.long("at") ?: 0L) > MONTH) return@runCatching
                (root["types"] as? JsonObject)?.forEach { (k, v) -> val id = k.toLongOrNull(); if (id != null && v is JsonObject) types[id] = v }
                (root["effects"] as? JsonObject)?.forEach { (k, v) -> val id = k.toIntOrNull(); if (id != null && v is JsonObject) effects[id] = v }
                (root["attributes"] as? JsonObject)?.forEach { (k, v) -> val id = k.toIntOrNull(); if (id != null && v is JsonObject) attributes[id] = v }
                (root["groups"] as? JsonObject)?.forEach { (k, v) ->
                    val id = k.toIntOrNull(); val g = v as? JsonObject
                    val category = g?.int("category_id")
                    if (id != null && g != null && category != null) groups[id] = GroupInfo(category, g.bool("published") ?: true, g.longs("types"))
                }
                (root["skill_groups"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.let { skillGroupIds = it }
            }
        }
    }

    /** Writes everything held, if anything new was read; a failed write only means reading it again next launch. */
    private suspend fun save() {
        val f = file ?: return
        if (!dirty.getAndSet(false)) return
        val body = buildJsonObject {
            put("version", version)
            put("at", clock())
            put("types", JsonObject(types.entries.associate { (k, v) -> k.toString() to v }))
            put("effects", JsonObject(effects.entries.associate { (k, v) -> k.toString() to v }))
            put("attributes", JsonObject(attributes.entries.associate { (k, v) -> k.toString() to v }))
            put("groups", JsonObject(groups.entries.associate { (k, g) ->
                k.toString() to buildJsonObject { put("category_id", g.categoryId); put("published", g.published); put("types", JsonArray(g.types.map { JsonPrimitive(it) })) }
            }))
            skillGroupIds?.let { ids -> put("skill_groups", JsonArray(ids.map { JsonPrimitive(it) })) }
        }.toString()
        withContext(Dispatchers.IO) { runCatching { f.parentFile?.mkdirs(); atomicWrite(f, body) } }
    }

    companion object {
        /** The character type: the engine hangs skills and implants on it. */
        const val CHARACTER = 1373L
        const val SKILLS = 16
        const val NAMES_PER_CALL = 500
        /** A type's dogma changes only with a patch; a month (like DogmaCache) bounds how stale a fit's numbers get. */
        const val MONTH = 30L * 24 * 3_600_000

        /** A loader over the shared public-ESI client, kept in [file], under the ESI pin the rest of the app reads with. */
        fun of(names: EveNames, file: File?): DogmaPackLoader =
            DogmaPackLoader(get = { path -> names.get(path) }, lookupNames = { query -> names.ids(query) }, file = file, version = "1:${EveNames.COMPAT}")
    }
}

private val loaders = WeakHashMap<AppContainer, DogmaPackLoader>()

/** One loader per app: what one fit read serves the next, and the cache file has one writer. */
val AppContainer.dogmaPackLoader: DogmaPackLoader get() = synchronized(loaders) {
    loaders.getOrPut(this) { DogmaPackLoader.of(eveNames, File(app.cacheDir, "dogma-pack.json")) }
}
