package com.echelon.eve.fly.fitting

import com.echelon.eve.AppContainer
import com.echelon.eve.core.esi.eveNames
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
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/*
 * What a fitted module can be swapped for: the published types of its group (universe/groups/{id} types) that take the
 * same size. A group shares a rack, but some span sizes: Projectile Weapon holds every autocannon and artillery from
 * small to capital, rigs come small to capital too. So a module with a charge size or a rig size keeps to its own. That
 * does not keep a loaded charge valid (artillery and autocannons of a size share a group, Tech II guns take more ammo):
 * the swap asks the engine (FittingEngine.canLoad). Read from public ESI, held for the process: a type never changes
 * group or size between patches, and a miss is asked again next time.
 */

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
/** A dogma attribute's value on a type (universe/types' dogma_attributes). */
private fun JsonObject.attribute(id: Int): Double? = (this["dogma_attributes"] as? JsonArray)
    ?.firstNotNullOfOrNull { a -> (a as? JsonObject)?.takeIf { it.int("attribute_id") == id }?.let { (it["value"] as? JsonPrimitive)?.doubleOrNull } }

/** What the variant list needs of a type: its name, group, whether EVE lists it, and its size (charge or rig) if any. */
private data class VariantType(val name: String, val group: Int, val published: Boolean, val size: Double?)

class ModuleVariants(private val get: suspend (String) -> JsonObject?, private val parallel: Int = 8) {
    private val types = ConcurrentHashMap<Long, VariantType>()
    private val groups = ConcurrentHashMap<Int, List<Long>>()

    // A cancelled read is passed on: as a miss it would show "couldn't be read" for a sheet that was only closed.
    private suspend fun fetch(path: String): JsonObject? = runCatching { get(path) }.getOrElse { if (it is CancellationException) throw it; null }

    private suspend fun read(id: Long): VariantType? = types[id] ?: fetch("universe/types/$id/")?.let { o ->
        VariantType(o.str("name") ?: return@let null, o.int("group_id") ?: return@let null, (o["published"] as? JsonPrimitive)?.booleanOrNull ?: true,
            o.attribute(CHARGE_SIZE) ?: o.attribute(RIG_SIZE))
    }?.also { types[id] = it }

    private suspend fun group(id: Int): List<Long>? = groups[id] ?: fetch("universe/groups/$id/")?.let { o ->
        (o["types"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.longOrNull }
    }?.also { groups[id] = it }

    /**
     * The types [type] can be swapped for, itself included, sorted by name; unpublished ones (test and NPC items) are
     * left out unless fitted. Null when ESI could not say what [type] or its group is; a member it would not describe is
     * left out this time.
     */
    suspend fun variants(type: Long): List<TypeRef>? {
        val self = read(type) ?: return null
        val members = group(self.group) ?: return null
        val found = coroutineScope {
            val gate = Semaphore(parallel)
            (members + type).distinct().map { id -> async { gate.withPermit { read(id)?.let { id to it } } } }.awaitAll().filterNotNull()
        }
        return found.filter { (id, t) -> id == type || (t.published && t.group == self.group && t.size == self.size) }
            .map { (id, t) -> TypeRef(id, t.name) }.sortedBy { it.name.lowercase() }
    }

    companion object {
        /** chargeSize: 1 small to 4 extra large, on turrets, launchers and capacitor boosters. */
        const val CHARGE_SIZE = 128
        /** rigSize: 1 small to 4 capital, on rigs. */
        const val RIG_SIZE = 1547
    }
}

private val variants = WeakHashMap<AppContainer, ModuleVariants>()

/** One reader per app over the shared public-ESI client, so a group read for one module serves the next. */
val AppContainer.moduleVariants: ModuleVariants get() = synchronized(variants) {
    variants.getOrPut(this) { eveNames.let { names -> ModuleVariants({ path -> names.get(path) }) } }
}
