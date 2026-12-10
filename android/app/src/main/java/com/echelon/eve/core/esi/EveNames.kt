package com.echelon.eve.core.esi

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.await
import com.echelon.eve.core.cache.atomicWrite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.WeakHashMap

/**
 * Public ESI lookups the Fly screens need and the Worker does not send: type, station and skill names
 * (POST universe/names/) and whether a type is a Charge (types → groups → category 8), so a loaded charge hangs on its
 * module instead of taking a slot. No token: these are public routes, pinned to the web's compatibility date
 * (ui/esi.js ESI_COMPAT). Results live for the process; names never change and the misses are retried next time. Type
 * categories and skill groups are also kept in `esi-groups.json` under [dir], so a restart doesn't walk types → groups →
 * categories again.
 */
class EveNames(private val http: OkHttpClient, private val base: HttpUrl = ESI.toHttpUrl(), dir: File? = null, private val clock: () -> Long = System::currentTimeMillis) {
    private val _names = MutableStateFlow<Map<Long, String>>(emptyMap())
    /** Every name resolved so far; screens collect it so a row fills in when its name arrives. */
    val names: StateFlow<Map<Long, String>> = _names.asStateFlow()
    private val typeCategory = mutableMapOf<Long, Int>()
    private val groupCategory = mutableMapOf<Int, Int>()
    private val categoryNames = mutableMapOf<Int, String>()
    private var skillGroupOf: Map<Long, String> = emptyMap()
    private var skillGroupsAt = 0L
    private val file = dir?.let { File(it, "esi-groups.json") }
    private var diskRead = false
    private val volumeOf = mutableMapOf<Long, Double>()
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    fun name(id: Long): String? = _names.value[id]

    /** Resolves the ids not known yet (up to 1000 per call, as ESI allows); a failure leaves them unnamed. */
    suspend fun resolve(ids: Collection<Long>) = mutex.withLock {
        val missing = ids.filter { it in 1..2_147_483_646 && it !in _names.value }.distinct()
        for (chunk in missing.chunked(1000)) {
            val body = buildJsonArray { chunk.forEach { add(it) } }.toString().toRequestBody(JSON)
            val got = runCatching { http.newCall(Request.Builder().url(url("universe/names/")).post(body).build()).await().use { r -> if (r.isSuccessful) r.body.string() else null } }.getOrNull() ?: continue
            val rows = runCatching { json.parseToJsonElement(got) as JsonArray }.getOrNull() ?: continue
            val found = rows.mapNotNull { (it as? JsonObject)?.let { o -> o["id"]?.jsonPrimitive?.longOrNull?.let { id -> id to (o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null) } } }
            _names.update { it + found }
        }
    }

    /**
     * One item type's name from universe/types/{id}/, for an id [resolve] left unnamed: that POST is all or nothing (ESI
     * answers 404 for the whole list when one id is unknown), while this GET names the type alone and the HTTP cache
     * keeps it. The name joins [names] like any other; null when ESI didn't answer.
     */
    suspend fun typeName(id: Long): String? {
        _names.value[id]?.let { return it }
        val name = getJson("universe/types/$id/")?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        _names.update { it + (id to name) }
        return name
    }

    /**
     * m³ per unit for each of [types] that ESI describes (universe/types/{id}/ volume), for a colony's storage fill.
     * Volumes never change: each type is asked once per process, and a miss is asked again next time.
     */
    suspend fun volumes(types: Collection<Long>): Map<Long, Double> = mutex.withLock {
        for (type in types.distinct().filter { it !in volumeOf }) getJson("universe/types/$type/")?.get("volume")?.jsonPrimitive?.doubleOrNull?.let { volumeOf[type] = it }
        types.mapNotNull { t -> volumeOf[t]?.let { t to it } }.toMap()
    }

    /** The ids among [types] whose category is Charge (8). Types ESI would not describe count as not charges. */
    suspend fun charges(types: Collection<Long>): Set<Long> = mutex.withLock {
        readDisk()
        for (type in types.distinct().filter { it !in typeCategory }) {
            val group = getJson("universe/types/$type/")?.get("group_id")?.jsonPrimitive?.intOrNull ?: continue
            val category = groupCategory[group] ?: getJson("universe/groups/$group/")?.get("category_id")?.jsonPrimitive?.int?.also { groupCategory[group] = it } ?: continue
            typeCategory[type] = category
        }
        types.filter { typeCategory[it] == CHARGE }.toSet()
    }

    /**
     * Each type's ESI category name ("Ship", "Module", "Commodity"…), as the website's loadAssetCategories: types → groups
     * → categories, [LOOKUPS] requests at a time, each group and category asked once for all its types. A type ESI
     * wouldn't describe is left out (shown as uncategorized) and asked again next time.
     */
    suspend fun categories(types: Collection<Long>): Map<Long, String> = mutex.withLock {
        readDisk()
        val missing = types.distinct().filter { categoryOf(it) == null }
        if (missing.isNotEmpty()) {
            val groupOf = fetchAll(missing.filter { it !in typeCategory }) { t -> getJson("universe/types/$t/")?.get("group_id")?.jsonPrimitive?.intOrNull }
            groupCategory.putAll(fetchAll(groupOf.values.distinct().filter { it !in groupCategory }) { g -> getJson("universe/groups/$g/")?.get("category_id")?.jsonPrimitive?.intOrNull })
            groupOf.forEach { (t, g) -> groupCategory[g]?.let { typeCategory[t] = it } }
            val unnamed = missing.mapNotNull { typeCategory[it] }.distinct().filter { it !in categoryNames }
            categoryNames.putAll(fetchAll(unnamed) { c -> getJson("universe/categories/$c/")?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } })
            if (missing.any { categoryOf(it) != null }) writeDisk()
        }
        types.mapNotNull { t -> categoryOf(t)?.let { t to it } }.toMap()
    }

    /**
     * Skill type id → its skill group's name ("Gunnery", "Navigation"…), from the published groups of category 16, as the
     * website's loadSkillGroups; kept a week. When ESI fails, the last list (maybe empty) is returned.
     */
    suspend fun skillGroups(): Map<Long, String> = mutex.withLock {
        readDisk()
        if (skillGroupOf.isNotEmpty() && clock() - skillGroupsAt < WEEK) return@withLock skillGroupOf
        val ids = (getJson("universe/categories/$SKILLS/")?.get("groups") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull } ?: return@withLock skillGroupOf
        val groups = fetchAll(ids) { g -> getJson("universe/groups/$g/") }
        // One missing group would hide its skills for a week: keep the last list and ask again next time.
        if (groups.size < ids.distinct().size) return@withLock skillGroupOf
        val got = HashMap<Long, String>()
        for (o in groups.values) {
            if ((o["published"] as? JsonPrimitive)?.booleanOrNull == false) continue
            val name = (o["name"] as? JsonPrimitive)?.contentOrNull ?: continue
            (o["types"] as? JsonArray)?.forEach { t -> (t as? JsonPrimitive)?.longOrNull?.let { got[it] = name } }
        }
        skillGroupOf = got
        skillGroupsAt = clock()
        writeDisk()
        skillGroupOf
    }

    private fun categoryOf(type: Long): String? = typeCategory[type]?.let { categoryNames[it] }

    /** [fetch] for every key, [LOOKUPS] at a time; keys that fail or answer null are left out. */
    private suspend fun <K, V : Any> fetchAll(keys: Collection<K>, fetch: suspend (K) -> V?): Map<K, V> = coroutineScope {
        val permits = Semaphore(LOOKUPS)
        keys.distinct().map { k -> async { permits.withPermit { runCatching { fetch(k) }.getOrNull() }?.let { v -> k to v } } }.awaitAll().filterNotNull().toMap()
    }

    /** Fills the caches from the file once per process; a missing, broken or differently pinned file is ignored. */
    private suspend fun readDisk() {
        if (diskRead) return
        diskRead = true
        val f = file ?: return
        val root = withContext(Dispatchers.IO) { runCatching { if (f.exists()) json.parseToJsonElement(f.readText()) as JsonObject else null }.getOrNull() } ?: return
        if ((root["compat"] as? JsonPrimitive)?.contentOrNull != COMPAT) return
        (root["typeCategory"] as? JsonObject)?.forEach { (k, v) -> val t = k.toLongOrNull(); val c = (v as? JsonPrimitive)?.intOrNull; if (t != null && c != null) typeCategory.getOrPut(t) { c } }
        (root["groupCategory"] as? JsonObject)?.forEach { (k, v) -> val g = k.toIntOrNull(); val c = (v as? JsonPrimitive)?.intOrNull; if (g != null && c != null) groupCategory.getOrPut(g) { c } }
        (root["categoryNames"] as? JsonObject)?.forEach { (k, v) -> val c = k.toIntOrNull(); val n = (v as? JsonPrimitive)?.contentOrNull; if (c != null && n != null) categoryNames.getOrPut(c) { n } }
        val skills = root["skills"] as? JsonObject
        val byType = (skills?.get("types") as? JsonObject)?.mapNotNull { (k, v) -> k.toLongOrNull()?.let { t -> (v as? JsonPrimitive)?.contentOrNull?.let { t to it } } }?.toMap().orEmpty()
        if (skillGroupOf.isEmpty() && byType.isNotEmpty()) { skillGroupOf = byType; skillGroupsAt = (skills?.get("at") as? JsonPrimitive)?.longOrNull ?: 0L }
    }

    /** Writes every cache whole (tens of kB); a failed write only costs a refetch after a restart. */
    private suspend fun writeDisk() {
        val f = file ?: return
        val body = buildJsonObject {
            put("compat", COMPAT)
            put("typeCategory", buildJsonObject { typeCategory.forEach { (t, c) -> put(t.toString(), c) } })
            put("groupCategory", buildJsonObject { groupCategory.forEach { (g, c) -> put(g.toString(), c) } })
            put("categoryNames", buildJsonObject { categoryNames.forEach { (c, n) -> put(c.toString(), n) } })
            put("skills", buildJsonObject { put("at", skillGroupsAt); put("types", buildJsonObject { skillGroupOf.forEach { (t, n) -> put(t.toString(), n) } }) })
        }.toString()
        withContext(Dispatchers.IO) { runCatching { f.parentFile?.mkdirs(); atomicWrite(f, body) } }
    }

    private suspend fun getJson(path: String): JsonObject? = runCatching {
        http.newCall(Request.Builder().url(url(path)).build()).await().use { r -> if (r.isSuccessful) json.parseToJsonElement(r.body.string()) as JsonObject else null }
    }.getOrNull()

    private fun url(path: String) = base.newBuilder().addPathSegments(path.trimEnd('/')).addPathSegment("")
        .addQueryParameter("compatibility_date", COMPAT).addQueryParameter("user_agent", "Echelon/1.0 (EVE wing console for Android)").build()

    /** GET on a public ESI path (pinned like the rest), or null when ESI didn't answer with JSON. */
    suspend fun get(path: String): JsonObject? = getJson(path)

    /** GET on a public ESI path that answers with a list (universe/categories/), or null. */
    suspend fun getArray(path: String): JsonArray? = runCatching {
        http.newCall(Request.Builder().url(url(path)).build()).await().use { r -> if (r.isSuccessful) json.parseToJsonElement(r.body.string()) as JsonArray else null }
    }.getOrNull()

    /** Exact names to ids (POST universe/ids/): ESI answers by kind, items under inventory_types; null on a failure. */
    suspend fun ids(names: List<String>): JsonObject? = runCatching {
        val body = buildJsonArray { names.forEach { add(it) } }.toString().toRequestBody(JSON)
        http.newCall(Request.Builder().url(url("universe/ids/")).post(body).build()).await().use { r -> if (r.isSuccessful) json.parseToJsonElement(r.body.string()) as JsonObject else null }
    }.getOrNull()

    companion object {
        /** Public ESI, or the fake backend's /_esi/ in the e2e build (build.gradle.kts). */
        const val ESI = com.echelon.eve.BuildConfig.ESI_BASE
        /** The same pin as the web (ui/esi.js ESI_COMPAT); see the note there before moving it. */
        const val COMPAT = "2025-09-26"
        const val CHARGE = 8
        /** The Skill category. */
        const val SKILLS = 16
        /** ESI lookups in flight at once for categories and skill groups, as the website. */
        const val LOOKUPS = 4
        const val WEEK = 7 * 86_400_000L
        private val JSON = "application/json".toMediaType()
    }
}


private val shared = WeakHashMap<AppContainer, EveNames>()
/** One EveNames per app, shared by the feature packages (names resolved once serve every screen). */
val AppContainer.eveNames: EveNames get() = synchronized(shared) { shared.getOrPut(this) { EveNames(http, dir = File(app.filesDir, "esi")) } }
