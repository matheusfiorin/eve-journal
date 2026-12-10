package com.echelon.eve.fly.fitting

import com.echelon.eve.fly.itembrowser.HitKind
import com.echelon.eve.fly.itembrowser.ItemCatalog
import com.echelon.eve.fly.itembrowser.parseType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fit editor's pickers and charge lists against a small ESI: ships (category 6), modules (7) with a gun, a capacitor
 * booster, a plate and a rig group (a small and a medium rig), subsystems (32) for two strategic cruisers, and the
 * charge groups those load. Ids are EVE's where they matter (the Rifter, the Tengu, the 150mm autocannon, EMP S, group 83
 * Projectile Ammo, 87 Capacitor Booster Charge, 954 Defensive Subsystem); 1771 is a made-up eighth charge group.
 */
class FittingCatalogTest {
    private fun ids(vararg v: Long) = buildJsonArray { v.forEach { add(it) } }
    private fun category(id: Int, name: String, vararg groups: Long) = buildJsonObject { put("category_id", id); put("name", name); put("published", true); put("groups", ids(*groups)) }
    private fun group(id: Int, name: String, category: Int, vararg types: Long) =
        buildJsonObject { put("group_id", id); put("name", name); put("category_id", category); put("published", true); put("types", ids(*types)) }
    private fun type(id: Long, name: String, group: Int, published: Boolean = true, volume: Double? = null, capacity: Double? = null, vararg attrs: Pair<Int, Double>) = buildJsonObject {
        put("type_id", id); put("name", name); put("group_id", group); put("published", published)
        volume?.let { put("volume", it) }; capacity?.let { put("capacity", it) }
        put("dogma_attributes", buildJsonArray { attrs.forEach { (a, v) -> add(buildJsonObject { put("attribute_id", a); put("value", v) }) } })
    }
    private val size = ModuleVariants.CHARGE_SIZE

    private val esi: Map<String, JsonObject> = mapOf(
        "universe/categories/6/" to category(6, "Ship", 25),
        "universe/categories/7/" to category(7, "Module", 55, 76, 329, 773),
        "universe/groups/25/" to group(25, "Frigate", 6, 587),
        "universe/groups/55/" to group(55, "Projectile Weapon", 7, 484, 490),
        "universe/groups/76/" to group(76, "Capacitor Booster", 7, 1183),
        "universe/groups/329/" to group(329, "Armor Plate", 7, 11293),
        "universe/groups/773/" to group(773, "Rig Armor", 7, 31055, 31057),
        "universe/categories/32/" to category(32, "Subsystem", 954),
        "universe/groups/954/" to group(954, "Defensive Subsystem", 32, 45625, 45586),
        "universe/groups/83/" to group(83, "Projectile Ammo", 8, 185, 186, 12608, 9998),
        "universe/groups/87/" to group(87, "Capacitor Booster Charge", 8, 263, 11283, 11287),
        "universe/groups/1771/" to group(1771, "Exotic Ammo", 8, 7777),
        "universe/types/587/" to type(587, "Rifter", 25, attrs = arrayOf(RIG_SIZE to 1.0)),
        "universe/types/29984/" to type(29984, "Tengu", 963, attrs = arrayOf(RIG_SIZE to 2.0)),
        "universe/types/484/" to type(484, "150mm Light AutoCannon I", 55, capacity = 0.5, attrs = arrayOf(604 to 83.0, 2078 to 1771.0, size to 1.0)),
        "universe/types/490/" to type(490, "220mm Vulcan AutoCannon I", 55, capacity = 1.0, attrs = arrayOf(604 to 83.0, size to 2.0)),
        "universe/types/1183/" to type(1183, "Small Capacitor Booster I", 76, capacity = 12.0, attrs = arrayOf(604 to 87.0)),
        "universe/types/11293/" to type(11293, "200mm Steel Plates I", 329),
        "universe/types/31055/" to type(31055, "Small Trimark Armor Pump I", 773, attrs = arrayOf(RIG_SIZE to 1.0)),
        "universe/types/31057/" to type(31057, "Medium Trimark Armor Pump I", 773, attrs = arrayOf(RIG_SIZE to 2.0)),
        "universe/types/45625/" to type(45625, "Tengu Defensive - Covert Reconfiguration", 954, attrs = arrayOf(FITS_TO_SHIP_TYPE to 29984.0)),
        "universe/types/45586/" to type(45586, "Legion Defensive - Covert Reconfiguration", 954, attrs = arrayOf(FITS_TO_SHIP_TYPE to 29986.0)),
        "universe/types/185/" to type(185, "EMP S", 83, volume = 0.0025, attrs = arrayOf(size to 1.0)),
        "universe/types/12608/" to type(12608, "Hail S", 83, volume = 0.0025, attrs = arrayOf(size to 1.0)),
        "universe/types/186/" to type(186, "EMP M", 83, volume = 0.0125, attrs = arrayOf(size to 2.0)),
        "universe/types/9998/" to type(9998, "QA Ammo S", 83, published = false, volume = 0.0025, attrs = arrayOf(size to 1.0)),
        "universe/types/263/" to type(263, "Cap Booster 25", 87, volume = 1.0),
        "universe/types/11283/" to type(11283, "Cap Booster 400", 87, volume = 12.0),
        "universe/types/11287/" to type(11287, "Cap Booster 800", 87, volume = 24.0),
        "universe/types/7777/" to type(7777, "Exotic Round S", 1771, volume = 0.0025, attrs = arrayOf(size to 1.0)),
    )

    private fun catalog(answers: Map<String, JsonObject> = esi) = FitCatalog(ItemCatalog(
        get = { answers[it] }, getArray = { null },
        lookupNames = { names -> buildJsonObject { put("inventory_types", JsonArray(names.filter { it.equals("rifter", true) }.map { buildJsonObject { put("id", 587); put("name", "Rifter") } })) } },
    ))

    @Test fun eachPickerBrowsesItsCategoryAndRigsKeepToTheirGroups() = runBlocking {
        assertEquals(listOf(6, 7, 7, 32, 18), listOf(pickCategory(PickKind.Hull, null), pickCategory(PickKind.Module, "high"), pickCategory(PickKind.Module, "rig"),
            pickCategory(PickKind.Module, "sub"), pickCategory(PickKind.Drone, null)))
        val c = catalog()
        assertEquals(listOf("Frigate"), c.groups(PickKind.Hull, null)!!.map { it.name })
        assertEquals(listOf("Rig Armor"), c.groups(PickKind.Module, "rig")!!.map { it.name })
        assertEquals(listOf("Armor Plate", "Capacitor Booster", "Projectile Weapon"), c.groups(PickKind.Module, "mid")!!.map { it.name })
        assertNull(catalog(emptyMap()).groups(PickKind.Hull, null))
    }

    @Test fun searchKeepsToThePickersGroups() = runBlocking {
        val c = catalog()
        val ships = c.groups(PickKind.Hull, null)!!
        val modules = c.groups(PickKind.Module, "high")!!
        c.items(55)
        // What has been read: the gun group's types, found by a word inside their names; a group by its own name.
        assertEquals(listOf("150mm Light AutoCannon I", "220mm Vulcan AutoCannon I"), c.search("autocannon", modules).map { it.name })
        assertEquals(listOf(HitKind.Group), c.search("projectile", modules).map { it.kind })
        // EVE's exact-name lookup finds the Rifter for a hull, never for a module slot.
        assertEquals(listOf(587L), c.search("Rifter", ships).map { it.id })
        assertTrue(c.search("Rifter", modules).isEmpty())
        assertTrue(c.search("autocannon", ships).isEmpty())
    }

    @Test fun rigAndSubsystemSlotsListAndTakeOnlyWhatGoesOnTheHull() = runBlocking {
        val c = catalog()
        // A frigate's rig slot lists small rigs only; without a rack the group is listed whole.
        assertEquals(listOf("Small Trimark Armor Pump I"), c.items(773, "rig", 587)!!.map { it.name })
        assertEquals(listOf("Medium Trimark Armor Pump I", "Small Trimark Armor Pump I"), c.items(773)!!.map { it.name })
        // A Tengu's subsystem slot lists the Tengu's own, not the Legion's.
        assertEquals(listOf("Tengu Defensive - Covert Reconfiguration"), c.items(954, "sub", 29984)!!.map { it.name })
        // A search in the rig slot keeps to the same rigs.
        assertEquals(listOf(31055L), c.search("trimark", c.groups(PickKind.Module, "rig")!!, "rig", 587).map { it.id })
        assertEquals(2, c.search("trimark", c.groups(PickKind.Module, "rig")!!).size)
        // A pick is checked again, since a search or an older list can still offer one that doesn't go.
        assertNull(c.pickNote(31055, 587, "rig"))
        assertEquals("That rig is for another size of hull.", c.pickNote(31057, 587, "rig"))
        assertEquals("That rig is for another size of hull.", c.pickNote(31055, 29984, "rig"))
        assertNull(c.pickNote(45625, 29984, "sub"))
        assertEquals("That subsystem is for another hull.", c.pickNote(45586, 29984, "sub"))
        assertEquals("That subsystem is for another hull.", c.pickNote(45625, 587, "sub"))
        assertNull(c.pickNote(484, 587, "high"))
        assertEquals("That module’s data couldn’t be read; check the connection.", c.pickNote(31055, 1, "rig"))
        // Which fitted subsystem a pick replaces comes from the types' groups; one ESI won't describe is left out.
        assertEquals(mapOf(45625L to 954, 31055L to 773), c.groupsOf(listOf(45625L, 31055L, 1L)))
    }

    @Test fun aHullWithoutARigSizeTakesNoRig() {
        val rig = parseType(esi.getValue("universe/types/31055/"))!!
        val bare = parseType(type(670, "Capsule", 29))!!
        assertEquals(false, fitsHull(rig, bare, "rig"))
        assertTrue(fitsHull(rig, bare, "high"))
    }

    @Test fun chargesAreTheModulesGroupsOfItsSizeThatFitItsCapacity() = runBlocking {
        val c = catalog()
        // Every charge group a gun names, the eighth slot included; M ammo and an unpublished test round are left out.
        assertEquals(listOf("EMP S", "Exotic Round S", "Hail S"), c.charges(484)!!.map { it.name })
        assertEquals(listOf(TypeRef(186, "EMP M")), c.charges(490))
        // A booster with no charge size takes what fits its 12 m³: the 800 doesn't.
        assertEquals(listOf("Cap Booster 25", "Cap Booster 400"), c.charges(1183)!!.map { it.name })
        assertEquals(emptyList<TypeRef>(), c.charges(11293))
    }

    @Test fun noAnswerAboutTheModuleOrItsChargeGroupsIsNull() = runBlocking {
        assertNull(catalog().charges(1))
        assertNull(catalog(esi - "universe/groups/83/" - "universe/groups/1771/").charges(484))
        // One charge group read of two still lists what it holds.
        assertEquals(listOf("EMP S", "Hail S"), catalog(esi - "universe/groups/1771/").charges(484)!!.map { it.name })
    }

    @Test fun chargeFiltersOnTheirOwn() {
        assertEquals(listOf(83, 1771), chargeGroups(mapOf(604 to 83.0, 605 to 0.0, 2078 to 1771.0, 128 to 1.0)))
        assertEquals(listOf(83), chargeGroups(mapOf(604 to 83.0, 606 to 83.0)))
        val gun = parseType(esi.getValue("universe/types/484/"))!!
        assertTrue(takesCharge(gun, parseType(esi.getValue("universe/types/185/"))!!))
        assertEquals(false, takesCharge(gun, parseType(esi.getValue("universe/types/186/"))!!))
        assertEquals(false, takesCharge(gun, parseType(esi.getValue("universe/types/9998/"))!!))
    }
}
