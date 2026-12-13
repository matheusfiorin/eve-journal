package com.echelon.eve.core.esi

import com.echelon.eve.AppContainer
import com.echelon.eve.core.cache.atomicWrite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.WeakHashMap

/** One published skill group: its name and the skill type ids in it, the shape model.js `pilotTitle` reads. */
@Serializable data class SkillGroup(val name: String, val types: List<Long>)

/**
 * The published skill groups (category 16), which the pilot title needs to tell a pilot's specialty from their skill
 * points. Mirrors the web's ui/esi.js `loadSkillGroups`: universe/categories/16/, then every group, dropping the ones
 * with `published: false`, kept for 7 days in one file under [dir]. Groups only change with CCP's static data, so a
 * stale copy is still better than nothing when ESI is down; a partial list is never kept, because a missing group would
 * silently change the title.
 */
class SkillGroups(private val names: EveNames, private val dir: File, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable private data class Stored(val at: Long, val groups: List<SkillGroup>)

    private val mutex = Mutex()
    private val codec = Json { ignoreUnknownKeys = true }
    private val file get() = File(dir, FILE)
    private var memory: Stored? = null

    /**
     * The groups: from memory or disk while fresh, else from ESI. When ESI fails, the stale copy if there is one (and
     * the next call tries ESI again), else null. Concurrent callers wait for one fetch.
     */
    suspend fun load(): List<SkillGroup>? = mutex.withLock {
        val known = memory ?: withContext(Dispatchers.IO) { read() }?.also { memory = it }
        if (known != null && fresh(known)) return@withLock known.groups
        val fetched = fetch() ?: return@withLock known?.groups
        val stored = Stored(now(), fetched)
        memory = stored
        // Disk work off the caller's thread: the title is loaded from screens (LogbookStore does the same).
        withContext(Dispatchers.IO) { runCatching { dir.mkdirs(); atomicWrite(file, codec.encodeToString(Stored.serializer(), stored)) } }
        fetched
    }

    /** [load] as `[{"name":…,"types":[…]}]`, the array the JS bridge hands to `pilotTitle` as it is. */
    suspend fun json(): JsonArray? = load()?.let { codec.encodeToJsonElement(ListSerializer(SkillGroup.serializer()), it) as JsonArray }

    private fun fresh(s: Stored) = s.at > now() - MAX_AGE_MS

    /** A cache file that can't be read or parsed is a miss: the groups are fetched again (like the web's try/catch). */
    private fun read(): Stored? = runCatching { file.takeIf { it.exists() }?.let { codec.decodeFromString(Stored.serializer(), it.readText()) } }.getOrNull()

    /** Every published group, or null when the category is empty or it or any one group didn't answer (never a partial list). */
    private suspend fun fetch(): List<SkillGroup>? {
        val ids = (names.get("universe/categories/$CATEGORY/")?.get("groups") as? JsonArray)?.map { (it as? JsonPrimitive)?.longOrNull ?: return null }?.takeIf { it.isNotEmpty() } ?: return null
        val answers = coroutineScope { ids.map { id -> async { names.get("universe/groups/$id/") } }.awaitAll() }
        val out = mutableListOf<SkillGroup>()
        for (g in answers) {
            if (g == null) return null
            if ((g["published"] as? JsonPrimitive)?.booleanOrNull == false) continue
            val name = (g["name"] as? JsonPrimitive)?.contentOrNull ?: return null
            out += SkillGroup(name, (g["types"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.longOrNull } ?: emptyList())
        }
        return out
    }

    companion object {
        /** The Skill category. */
        const val CATEGORY = 16
        /** 7 days, as the web's cache. */
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        const val FILE = "skill-groups-v1.json"
    }
}

private val groups = WeakHashMap<AppContainer, SkillGroups>()
/** One SkillGroups per app, over the shared public-ESI client: one writer for its file in cacheDir. */
val AppContainer.skillGroups: SkillGroups get() = synchronized(groups) { groups.getOrPut(this) { SkillGroups(eveNames, app.cacheDir) } }
