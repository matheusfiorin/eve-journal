package com.echelon.eve.fly.fitting

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections

/**
 * The dogma pack against a small ESI: the Rifter (group 25, category Ship), an afterburner whose effect speeds the
 * ship up, the character type, and a skill category with one published group (a published and an unpublished skill)
 * and one unpublished group. Every object carries fields ESI sends and the engine never reads, to see them trimmed.
 */
class DogmaPackLoaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun ids(vararg v: Long) = buildJsonArray { v.forEach { add(it) } }
    private fun type(id: Long, name: String, group: Int, published: Boolean = true, attrs: List<Pair<Int, Double>> = emptyList(), effects: List<Int> = emptyList()) = buildJsonObject {
        put("type_id", id); put("name", name); put("group_id", group); put("published", published)
        put("description", "Long text the engine never reads."); put("market_group_id", 64); put("packaged_volume", 2500.0); put("portion_size", 1)
        put("mass", 1_067_000.0); put("capacity", 140.0); put("volume", 27289.0); put("radius", 31.0)
        put("dogma_attributes", buildJsonArray { attrs.forEach { (a, v) -> add(buildJsonObject { put("attribute_id", a); put("value", v) }) } })
        put("dogma_effects", buildJsonArray { effects.forEach { e -> add(buildJsonObject { put("effect_id", e); put("is_default", false) }) } })
    }
    private fun group(id: Int, category: Int, published: Boolean = true, vararg types: Long) = buildJsonObject {
        put("group_id", id); put("name", "Group $id"); put("category_id", category); put("published", published); put("types", ids(*types))
    }
    private fun modifier(modified: Int, modifying: Int) = buildJsonObject {
        put("domain", "shipID"); put("func", "ItemModifier"); put("modified_attribute_id", modified); put("modifying_attribute_id", modifying); put("operator", 6)
    }
    private fun effect(id: Int, name: String, vararg modifiers: JsonObject, duration: Int? = null, discharge: Int? = null) = buildJsonObject {
        put("effect_id", id); put("name", name); put("effect_category", 1); put("description", "Unused."); put("display_name", name); put("published", false)
        put("is_offensive", false); put("is_assistance", false); put("modifiers", JsonArray(modifiers.toList()))
        if (duration != null) put("duration_attribute_id", duration)
        if (discharge != null) put("discharge_attribute_id", discharge)
    }
    private fun attr(id: Int, name: String) = buildJsonObject {
        put("attribute_id", id); put("name", name); put("default_value", 0.0); put("stackable", true); put("high_is_good", true); put("unit_id", 1)
        put("description", "Unused."); put("display_name", name); put("icon_id", 1); put("published", true)
    }

    private val esi: Map<String, JsonObject> = mapOf(
        "universe/types/587/" to type(587, "Rifter", 25, attrs = listOf(37 to 365.0, 182 to 3329.0)),
        "universe/types/439/" to type(439, "1MN Afterburner II", 46, attrs = listOf(20 to 135.0, 6 to 11.0, 73 to 10_000.0), effects = listOf(6731)),
        "universe/types/1373/" to type(1373, "Character", 1, published = false, attrs = listOf(164 to 20.0)),
        "universe/types/3329/" to type(3329, "Minmatar Frigate", 257, attrs = listOf(275 to 2.0), effects = listOf(1001)),
        "universe/types/3330/" to type(3330, "Retired Skill", 257, published = false),
        "universe/groups/25/" to group(25, 6, true, 587),
        "universe/groups/46/" to group(46, 7, true, 439),
        "universe/groups/1/" to group(1, 1, false, 1373),
        "universe/groups/257/" to group(257, 16, true, 3329, 3330),
        "universe/groups/505/" to group(505, 16, false, 19430),
        "universe/categories/16/" to buildJsonObject { put("category_id", 16); put("name", "Skill"); put("published", true); put("groups", ids(257, 505)) },
        "dogma/effects/6731/" to effect(6731, "moduleBonusAfterburner", modifier(37, 20), duration = 73, discharge = 6),
        "dogma/effects/1001/" to effect(1001, "shipVelocityBonusMF", modifier(37, 280)),
        "dogma/attributes/37/" to attr(37, "maxVelocity"),
        "dogma/attributes/182/" to attr(182, "requiredSkill1"),
        "dogma/attributes/20/" to attr(20, "speedFactor"),
        "dogma/attributes/6/" to attr(6, "capacitorNeed"),
        "dogma/attributes/73/" to attr(73, "duration"),
        "dogma/attributes/164/" to attr(164, "charisma"),
        "dogma/attributes/275/" to attr(275, "skillTimeConstant"),
        "dogma/attributes/280/" to attr(280, "skillLevel"),
    )

    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private var offline = false
    private fun loader(file: File? = null, clock: () -> Long = { 1_000L }) =
        DogmaPackLoader(get = { path -> calls += path; if (offline) null else esi[path] }, file = file, clock = clock)

    private fun JsonObject.section(name: String) = getValue(name).jsonObject

    @Test fun packsTheClosureTrimmed() = runBlocking {
        val pack = loader().pack(listOf(587L, 439L, 999L))
        assertNotNull(pack); pack!!
        // The fit, the character and the published skill; the failed type, the retired skill and the hidden group's skill are out.
        assertEquals(setOf("587", "439", "1373", "3329"), pack.section("types").keys)
        assertEquals(setOf("6731", "1001"), pack.section("effects").keys)
        // From the types' attributes, the modifiers on both sides, and the afterburner's duration and capacitor fields.
        assertEquals(setOf("37", "182", "20", "6", "73", "164", "275", "280"), pack.section("attributes").keys)

        val rifter = pack.section("types").getValue("587").jsonObject
        assertEquals(6, rifter.getValue("category_id").jsonPrimitive.int)
        assertEquals(7, pack.section("types").getValue("439").jsonObject.getValue("category_id").jsonPrimitive.int)
        assertEquals(16, pack.section("types").getValue("3329").jsonObject.getValue("category_id").jsonPrimitive.int)
        assertEquals(1, pack.section("types").getValue("1373").jsonObject.getValue("category_id").jsonPrimitive.int)
        assertEquals(TYPE_FIELDS + "category_id", rifter.keys)

        val ab = pack.section("effects").getValue("6731").jsonObject
        assertTrue(ab.keys.all { it in EFFECT_FIELDS })
        assertFalse("description" in ab)
        assertEquals(73, ab.getValue("duration_attribute_id").jsonPrimitive.int)
        assertEquals(ATTRIBUTE_FIELDS, pack.section("attributes").getValue("37").jsonObject.keys)

        // The unpublished skill group's types are never asked for.
        assertFalse("universe/types/19430/" in calls)
    }

    @Test fun readsEachPathOnceAcrossPacks() = runBlocking {
        val l = loader()
        val first = l.pack(listOf(587L, 439L, 999L))
        val second = l.pack(listOf(587L, 439L, 999L))
        assertEquals(first, second)
        val counts = calls.groupingBy { it }.eachCount()
        // A miss is asked again next time; everything that answered is read exactly once.
        assertEquals(2, counts["universe/types/999/"])
        assertEquals(emptyMap<String, Int>(), counts.filterKeys { it != "universe/types/999/" }.filterValues { it != 1 })
        assertEquals(1, counts["universe/categories/16/"])
        assertEquals(1, counts["universe/groups/505/"])
    }

    @Test fun nullWhenTheShipCannotBeRead() = runBlocking {
        assertNull(loader().pack(listOf(999L)))
        offline = true
        assertNull(loader().pack(listOf(587L)))
        assertNull(loader().pack(emptyList()))
    }

    @Test fun keepsWhatItReadOnDiskForAMonth() = runBlocking {
        val file = File(tmp.root, "dogma-pack.json")
        val first = loader(file).pack(listOf(587L, 439L))
        assertTrue(file.exists())

        calls.clear(); offline = true
        // A new process: everything comes from the file, ESI is not asked.
        assertEquals(first, loader(file, clock = { 1_000L + DogmaPackLoader.MONTH }).pack(listOf(587L, 439L)))
        assertEquals(emptyList<String>(), calls.toList())

        // Older than a month: read again (and with ESI down, there is no pack).
        assertNull(loader(file, clock = { 2_000L + DogmaPackLoader.MONTH }).pack(listOf(587L, 439L)))
        assertTrue("universe/types/587/" in calls)

        // Another ESI pin starts over too.
        calls.clear(); offline = false
        DogmaPackLoader(get = { path -> calls += path; esi[path] }, file = file, version = "other", clock = { 1_000L }).pack(listOf(587L))
        assertTrue("universe/types/587/" in calls)
    }

    @Test fun resolvesNamesInBatches() = runBlocking {
        val batches = mutableListOf<List<String>>()
        val l = DogmaPackLoader(get = { null }, lookupNames = { names ->
            batches += names
            buildJsonObject {
                put("inventory_types", JsonArray(names.mapNotNull { n ->
                    val id = when {
                        n.startsWith("Item ") -> 10_000L + n.removePrefix("Item ").toLong()
                        n.equals("rifter", ignoreCase = true) -> 587L
                        else -> null
                    } ?: return@mapNotNull null
                    // ESI answers with EVE's own spelling.
                    buildJsonObject { put("id", id); put("name", if (id == 587L) "Rifter" else n) }
                }))
                put("characters", JsonArray(listOf(buildJsonObject { put("id", 90_000_001L); put("name", "Rifter") })))
            }
        })
        val names = (0 until 1001).map { "Item $it" } + "rifter" + "Nope"
        val got = l.idsByName(names)
        assertEquals(listOf(500, 500, 3), batches.map { it.size })
        assertEquals(10_007L, got["Item 7"])
        assertEquals(11_000L, got["Item 1000"])
        assertEquals(587L, got["rifter"])
        assertFalse("Nope" in got)
        assertEquals(1002, got.size)

        // Resolved names are not asked again; only the unknown one is.
        batches.clear()
        assertEquals(mapOf("Rifter" to 587L, "Item 7" to 10_007L), l.idsByName(listOf("Rifter", "Item 7", "Nope")))
        assertEquals(listOf(listOf("Nope")), batches)
    }
}
