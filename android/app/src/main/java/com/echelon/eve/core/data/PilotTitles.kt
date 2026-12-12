package com.echelon.eve.core.data

import com.echelon.eve.AppContainer
import com.echelon.eve.core.esi.skillGroups
import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.model.Skills
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.WeakHashMap
import kotlin.coroutines.cancellation.CancellationException

/** One role of model.js `pilotRoles`: its key ("industry"), label ("Industry"), its skill points and their share of all. */
@Serializable data class PilotRole(val role: String, val label: String, val sp: Long, val share: Double)

/** A pilot's title as the website shows it. */
sealed interface PilotTitle {
    /** The skill groups aren't known yet: show nothing (never a provisional "Rookie"), as ui/state.js summary(). */
    data object Loading : PilotTitle
    /** The skills are unknown, or the planner failed: no title for this pilot. */
    data object None : PilotTitle
    /** "Veteran Industrialist", with the SP per role, strongest first. */
    data class Known(val title: String, val roles: List<PilotRole>) : PilotTitle
}

/**
 * Each pilot's title from their [Skills]: model.js `pilotTitle` / `pilotRoles` through the planner bridge's
 * `pilot.title`, with the published skill groups from [groups]. Answers are kept per skills content (a few pilots, so a
 * small LRU), so re-reads and recomposition don't call QuickJS again; [PilotTitle.Loading] is never kept, so the title
 * shows once the groups arrive. Unknown groups are asked for again after [RETRY_MS]; a failing bridge is Loading, not
 * kept, so a passing hiccup doesn't hide a title for the rest of the process.
 */
class PilotTitles(
    private val groups: suspend () -> JsonArray?,
    private val bridge: suspend () -> PlannerBridge,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Serializable private data class Out(val title: String? = null, val roles: List<PilotRole> = emptyList())

    private val mutex = Mutex()
    private var groupsRetryAt = 0L
    private val codec = Json { ignoreUnknownKeys = true }
    // Access-ordered: the least recently read skills go first. Skills is a data class over lists, so it keys by content.
    private val memo = object : LinkedHashMap<Skills, PilotTitle>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Skills, PilotTitle>?) = size > MAX
    }

    suspend fun of(skills: Skills?): PilotTitle {
        // An empty skill list still has a title ("Rookie Capsuleer"), as on the website; only unknown skills have none.
        if (skills == null) return PilotTitle.None
        mutex.withLock { memo[skills] }?.let { return it }
        // A failing groups source is the same as groups not known yet: Loading, and the next call tries again.
        // Groups unknown a moment ago: wait before asking again, so a screen redrawn while ESI is down sends nothing.
        if (mutex.withLock { now() < groupsRetryAt }) return PilotTitle.Loading
        val known = try { groups() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        if (known.isNullOrEmpty()) { mutex.withLock { groupsRetryAt = now() + RETRY_MS }; return PilotTitle.Loading }
        // Computed outside the lock so one pilot's ESI wait doesn't hold up another's cached title; two concurrent
        // misses for the same skills both ask the bridge, which serialises them and answers the same.
        val title = compute(skills, known) ?: return PilotTitle.Loading
        mutex.withLock { memo[skills] = title }
        return title
    }

    /** The title, or null when it can't be told yet (a bridge failure, or groups that list no skills): not kept, asked again. */
    private suspend fun compute(skills: Skills, known: JsonArray): PilotTitle? = try {
        val out = codec.decodeFromJsonElement(Out.serializer(), bridge().call("pilot.title", buildJsonObject { put("skills", esi(skills)); put("groups", known) }))
        // The skills are always sent, so a null title means the groups listed no skill types: not known yet.
        out.title?.let { PilotTitle.Known(it, out.roles) }
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        null
    }

    companion object {
        /** Distinct skill sets kept: the pilots on this device and the wing, with room for a sync's newer totals. */
        const val MAX = 16
        /** How long to wait after the groups were unavailable before asking for them again. */
        const val RETRY_MS = 60_000L

        /**
         * ESI's own shape, built by hand so every field model.js reads is there whatever the app's Json drops as a
         * default (an untrained skill's 0 SP, a fresh pilot's 0 total).
         */
        internal fun esi(skills: Skills): JsonObject = buildJsonObject {
            put("total_sp", skills.totalSp)
            put("unallocated_sp", skills.unallocatedSp)
            put("skills", buildJsonArray {
                for (s in skills.skills) add(buildJsonObject {
                    put("skill_id", s.skillId)
                    put("skillpoints_in_skill", s.skillpoints)
                    put("trained_skill_level", s.trainedLevel)
                    put("active_skill_level", s.activeLevel)
                })
            })
        }
    }
}

private val titles = WeakHashMap<AppContainer, PilotTitles>()
/** One PilotTitles per app, over the shared skill groups and the planner bridge. */
val AppContainer.pilotTitles: PilotTitles get() = synchronized(titles) { titles.getOrPut(this) { PilotTitles(groups = skillGroups::json, bridge = { planners }) } }
