package com.echelon.eve.core.chain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * This pilot's chain ops the room has not echoed yet, in the order they were made (D-22). Backed by a file ([file], `files/chain-queue.json`)
 * that is rewritten on every change, so a process death between an edit and the room's echo loses nothing; a null [file] keeps it in memory.
 * At most [cap] ops wait: repeated moves of the same systems are coalesced into the newest one first (a drag is dozens of sys.move ops), and
 * only then does a full queue refuse the next one ([offer]). Not thread-safe: the repository touches it from one coroutine.
 */
class ChainQueue(private val file: File? = null, val cap: Int = CAP) {
    private val list = ArrayList<JsonObject>()
    /** The pending ops, oldest first. */
    val ops: List<JsonObject> get() = list
    val size: Int get() = list.size
    val isEmpty: Boolean get() = list.isEmpty()

    /** Reads the file (a missing or damaged one is an empty queue: the room's state wins over a half-written file). */
    fun load(): ChainQueue {
        list.clear()
        runCatching { file?.takeIf { it.exists() }?.readText()?.let { ChainJson.parseToJsonElement(it).jsonArray.mapNotNullTo(list) { e -> (e as? JsonObject)?.takeIf { o -> o.id != null } } } }
        while (list.size > cap) list.removeAt(0)
        return this
    }

    /** What [op] would do: [Offer.Add] at the end, [Offer.Replace] an older move of the same systems, or [Offer.Full]. */
    fun offer(op: JsonObject, keep: Set<String> = emptySet()): Offer {
        val key = moveKey(op)
        if (key != null) list.lastOrNull { it.id !in keep && moveKey(it) == key }?.let { return Offer.Replace(it.id!!) }
        return if (list.size >= cap) Offer.Full else Offer.Add
    }

    sealed interface Offer {
        data object Add : Offer
        data object Full : Offer
        data class Replace(val opId: String) : Offer
    }

    /** Appends [op], or puts it where the op [replacing] stood (the move that is now obsolete) so order among the others is kept. */
    fun add(op: JsonObject, replacing: String? = null) {
        val i = replacing?.let { id -> list.indexOfFirst { it.id == id } } ?: -1
        if (i >= 0) list[i] = op else list += op
        save()
    }

    /** Removes the ops the room answered (echoed or rejected). */
    fun remove(ids: Collection<String>) { if (ids.isNotEmpty() && list.removeAll { it.id in ids }) save() }
    fun clear() { list.clear(); save() }
    fun get(id: String): JsonObject? = list.firstOrNull { it.id == id }

    private fun save() {
        val f = file ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(JsonArray(list).toString())
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
    }

    companion object {
        const val CAP = 500
        const val FILE = "chain-queue.json"
        /** Moves of the same set of systems are one drag, whatever the positions: only the last matters. */
        fun moveKey(op: JsonObject): String? =
            if (op.op != "sys.move") null else (op["moves"] as? JsonArray)?.mapNotNull { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull }?.sorted()?.joinToString(",")
    }
}

val JsonObject.id: String? get() = (this["opId"] as? JsonPrimitive)?.contentOrNull
val JsonObject.op: String? get() = (this["op"] as? JsonPrimitive)?.contentOrNull
