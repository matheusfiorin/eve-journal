package com.echelon.eve.core.chain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

// The wormhole chain as Kotlin sees it (S06). chain.js in the engine is the source of truth: these classes mirror chain.view()
// (decoded once, on load or resync) and chain.apply()'s D-26 delta (patched into the maps). Unknown fields are ignored, so the
// JS side can grow; the shape is fixed by ChainModelsTest against a fixture of chain.js's own output. Rendering reads these
// plain classes and never calls JS.

@Serializable data class ChainStructure(val id: String, val typeId: Long = 0, val name: String = "", val owner: String? = null, val notes: String? = null, val state: String? = null, val until: Long? = null)

/** One system. [sigs] is the count of live signatures (the list is [ChainView.sigs]); [x] and [y] are grid units (a quarter node height). */
@Serializable
data class ChainSystem(
    val id: Long,
    val name: String? = null,
    val temp: String? = null,
    val tag: String? = null,
    val status: String = "none",
    val labels: List<String> = emptyList(),
    val notes: String = "",
    val locked: Boolean = false,
    val x: Int = 0,
    val y: Int = 0,
    val home: Boolean = false,
    val sigs: Int = 0,
    val structs: List<ChainStructure> = emptyList(),
    val at: Long = 0,
)

@Serializable data class ChainPassage(val id: String = "", val pilot: JsonElement? = null, val shipType: Long = 0, val mass: Double? = null, val edited: Boolean = false, val at: Long = 0)

/** chain.js timeLeft(): [under] hours left at most (null for a gate or bridge), [end] epoch ms, [stage] fresh, decaying, eol or critical. */
@Serializable data class ChainTimeLeft(val under: Double? = null, val estimated: Boolean = false, val stage: String = "fresh", val end: Long? = null)

/** One connection. [sigA] and [sigB] are the signature ids at each end that point at it; [passed] is the mass known to have gone through. */
@Serializable
data class ChainLink(
    val id: String,
    val a: Long,
    val b: Long,
    val type: String = "wormhole",
    val wh: String? = null,
    val dest: String? = null,
    val size: String? = null,
    val mass: String = "normal",
    val time: String = "fresh",
    val timeAt: Long = 0,
    val timeEstimated: Boolean = false,
    val born: Long = 0,
    val saveMass: Boolean = false,
    val inferred: Boolean = false,
    val collapsed: Long? = null,
    val sigA: String? = null,
    val sigB: String? = null,
    val passages: List<ChainPassage> = emptyList(),
    val passed: Double = 0.0,
    val unknown: Int = 0,
    val left: ChainTimeLeft? = null,
    val at: Long = 0,
) {
    /** What the map draws it with: the same type, time stage and mass always get the same style. */
    val style: String get() = "$type/$time/$mass"
}

@Serializable
data class ChainSig(
    val sys: Long,
    val id: String,
    val kind: String = "sig",
    val group: String? = null,
    val name: String? = null,
    val type: String? = null,
    val link: String? = null,
    val gone: Long? = null,
    val at: Long = 0,
) {
    val key: String get() = "$sys:$id"
}

/** What chain.view() returns, keyed for patching: systems by id, links by link id, signatures by "system:id". */
data class ChainView(
    val seq: Long = 0,
    val epoch: Long = 0,
    val home: Long? = null,
    val systems: Map<Long, ChainSystem> = emptyMap(),
    val links: Map<String, ChainLink> = emptyMap(),
    val sigs: Map<String, ChainSig> = emptyMap(),
) {
    val isEmpty: Boolean get() = systems.isEmpty() && links.isEmpty()

    /** Applies [d] and returns the new view; the old one is untouched (the StateFlow compares by value). */
    fun patch(d: ChainDelta): ChainView = copy(
        seq = d.seq, epoch = d.epoch, home = if (d.homeChanged) d.home else home,
        systems = (systems - d.removed.systems.toSet() + d.changed.systems.associateBy { it.id }).let { m -> if (d.homeChanged) m.mapValues { (id, s) -> if (s.home == (id == d.home)) s else s.copy(home = id == d.home) } else m },
        links = links - d.removed.links.toSet() + d.changed.links.associateBy { it.id },
        sigs = sigs - d.removed.sigs.map { "${it.sys}:${it.id}" }.toSet() + d.changed.sigs.associateBy { it.key },
    )

    companion object {
        /** Decodes chain.view()'s JSON. */
        fun decode(text: String): ChainView = of(ChainJson.parseToJsonElement(text).jsonObject)
        fun of(o: JsonObject): ChainView {
            val systems = ChainJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(ChainSystem.serializer()), o["systems"] ?: JsonArray(emptyList()))
            val links = ChainJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(ChainLink.serializer()), o["links"] ?: JsonArray(emptyList()))
            val sigs = ChainJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(ChainSig.serializer()), o["sigs"] ?: JsonArray(emptyList()))
            return ChainView(o.long("seq") ?: 0, o.long("epoch") ?: 0, o.long("home"), systems.associateBy { it.id }, links.associateBy { it.id }, sigs.associateBy { it.key })
        }
    }
}

@Serializable data class ChainSigRef(val sys: Long, val id: String)
@Serializable data class ChainChanged(val systems: List<ChainSystem> = emptyList(), val links: List<ChainLink> = emptyList(), val sigs: List<ChainSig> = emptyList())
@Serializable data class ChainRemoved(val systems: List<Long> = emptyList(), val links: List<String> = emptyList(), val sigs: List<ChainSigRef> = emptyList())
/** An op that did not apply: [error] is the plain reason chain.js (or the room) gave. */
@Serializable data class ChainRejection(val opId: String, val error: String = "")

/**
 * chain.apply()'s answer (D-26). [reset] means the engine rebuilt its chain (a rebase or a rejection): ignore [changed] and read chain.view()
 * again. [homeChanged] tells "home is now null" from "home did not change".
 */
data class ChainDelta(
    val seq: Long = 0,
    val epoch: Long = 0,
    val homeChanged: Boolean = false,
    val home: Long? = null,
    val changed: ChainChanged = ChainChanged(),
    val removed: ChainRemoved = ChainRemoved(),
    val reset: Boolean = false,
    val errors: List<ChainRejection> = emptyList(),
    val dropped: List<ChainRejection> = emptyList(),
) {
    val isEmpty: Boolean get() = !reset && changed == ChainChanged() && removed == ChainRemoved() && !homeChanged

    companion object {
        fun decode(text: String): ChainDelta = of(ChainJson.parseToJsonElement(text).jsonObject)
        fun of(o: JsonObject): ChainDelta {
            val ch = (o["changed"] as? JsonObject)?.let { ChainJson.decodeFromJsonElement(ChainChanged.serializer(), it) } ?: ChainChanged()
            val rm = (o["removed"] as? JsonObject)?.let { ChainJson.decodeFromJsonElement(ChainRemoved.serializer(), it) } ?: ChainRemoved()
            fun list(k: String) = (o[k] as? JsonArray)?.map { ChainJson.decodeFromJsonElement(ChainRejection.serializer(), it) } ?: emptyList()
            return ChainDelta(o.long("seq") ?: 0, o.long("epoch") ?: 0, "home" in o, o.long("home"), ch, rm, (o["reset"] as? JsonPrimitive)?.contentOrNull == "true", list("errors"), list("dropped"))
        }
    }
}

/** What chain.load() answers: the confirmed [seq] and [epoch], the sizes, and the pending ops that no longer applied. */
data class ChainLoaded(val seq: Long, val epoch: Long, val systems: Int, val links: Int, val dropped: List<ChainRejection>)

/** chain.local()'s answer: the [delta] to patch, or why the op was refused ([error] for the pilot, [dropped] for a silent drop such as an old epoch). */
data class ChainLocal(val delta: ChainDelta? = null, val error: String? = null, val dropped: String? = null)

val ChainJson = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true; isLenient = true }

internal fun JsonObject.long(key: String): Long? = (get(key) as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }
