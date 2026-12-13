package com.echelon.eve.fly.fitting

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Collections
import kotlin.coroutines.cancellation.CancellationException

/**
 * A module's variants against a small ESI: Projectile Weapon (group 55) holds small autocannons (charge size 1), a
 * medium one (size 2), an unpublished test gun and a gun ESI won't describe; the rig group holds a small and a medium
 * rig (rig size); the afterburner group has no size at all.
 */
class ModuleVariantsTest {
    private fun type(id: Long, name: String, group: Int, published: Boolean = true, chargeSize: Int? = null, rigSize: Int? = null) = buildJsonObject {
        put("type_id", id); put("name", name); put("group_id", group); put("published", published); put("description", "Unused.")
        put("dogma_attributes", buildJsonArray {
            add(buildJsonObject { put("attribute_id", 30); put("value", 1.0) })
            chargeSize?.let { add(buildJsonObject { put("attribute_id", ModuleVariants.CHARGE_SIZE); put("value", it.toDouble()) }) }
            rigSize?.let { add(buildJsonObject { put("attribute_id", ModuleVariants.RIG_SIZE); put("value", it.toDouble()) }) }
        })
    }
    private fun group(id: Int, vararg types: Long) = buildJsonObject { put("group_id", id); put("name", "Group $id"); put("types", buildJsonArray { types.forEach { add(it) } }) }

    private val esi: Map<String, JsonObject> = mapOf(
        "universe/types/484/" to type(484, "150mm Light AutoCannon I", 55, chargeSize = 1),
        "universe/types/2873/" to type(2873, "150mm Light AutoCannon II", 55, chargeSize = 1),
        "universe/types/13773/" to type(13773, "Domination 150mm Light AutoCannon", 55, chargeSize = 1),
        "universe/types/486/" to type(486, "125mm Gatling AutoCannon I", 55, chargeSize = 1),
        "universe/types/490/" to type(490, "220mm Vulcan AutoCannon I", 55, chargeSize = 2),
        "universe/types/9999/" to type(9999, "QA Light AutoCannon", 55, published = false, chargeSize = 1),
        "universe/groups/55/" to group(55, 484, 2873, 13773, 486, 490, 9999, 4040),
        "universe/types/31055/" to type(31055, "Small Trimark Armor Pump I", 773, rigSize = 1),
        "universe/types/31057/" to type(31057, "Medium Trimark Armor Pump I", 773, rigSize = 2),
        "universe/groups/773/" to group(773, 31055, 31057),
        "universe/types/12052/" to type(12052, "1MN Afterburner I", 46),
        "universe/types/5973/" to type(5973, "5MN Microwarpdrive I", 46),
        "universe/groups/46/" to group(46, 5973, 12052),
    )
    private val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private fun variants(answers: Map<String, JsonObject> = esi) = ModuleVariants({ path -> asked += path; answers[path] })

    @Test fun aGunsVariantsAreItsPublishedGroupOfTheSameSizeSortedByName() = runBlocking {
        val v = variants().variants(484)!!
        assertEquals(listOf("125mm Gatling AutoCannon I", "150mm Light AutoCannon I", "150mm Light AutoCannon II", "Domination 150mm Light AutoCannon"), v.map { it.name })
        assertEquals(listOf(486L, 484L, 2873L, 13773L), v.map { it.type })
    }

    @Test fun rigsKeepToTheirSizeAndSizelessModulesTakeTheWholeGroup() = runBlocking {
        val v = variants()
        assertEquals(listOf(TypeRef(31057, "Medium Trimark Armor Pump I")), v.variants(31057))
        assertEquals(listOf("1MN Afterburner I", "5MN Microwarpdrive I"), v.variants(12052)!!.map { it.name })
    }

    @Test fun anUnpublishedModuleStillListsItself() = runBlocking {
        assertEquals(listOf("150mm Light AutoCannon I", "150mm Light AutoCannon II", "Domination 150mm Light AutoCannon", "QA Light AutoCannon", "125mm Gatling AutoCannon I").sorted(),
            variants().variants(9999)!!.map { it.name }.sorted())
    }

    @Test fun eachTypeAndGroupIsReadOnce() = runBlocking {
        val v = variants()
        v.variants(484); v.variants(2873)
        assertEquals(1, asked.count { it == "universe/groups/55/" })
        assertEquals(1, asked.count { it == "universe/types/2873/" })
        // A member ESI would not describe is asked again next time rather than remembered as missing.
        assertEquals(2, asked.count { it == "universe/types/4040/" })
    }

    @Test fun noAnswerAboutTheModuleOrItsGroupIsNull() = runBlocking {
        assertNull(variants().variants(1))
        assertNull(variants(esi - "universe/groups/55/").variants(484))
        assertNull(ModuleVariants({ error("offline") }).variants(484))
    }

    @Test fun aCancelledReadIsPassedOnNotTakenForAMiss() {
        // Taken for a miss, a sheet closed mid-read would flash "couldn't be read" (and the miss would answer null).
        val v = ModuleVariants({ throw CancellationException("closed") })
        assertThrows(CancellationException::class.java) { runBlocking { v.variants(484) } }
    }
}
