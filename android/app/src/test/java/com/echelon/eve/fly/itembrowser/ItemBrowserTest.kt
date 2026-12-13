package com.echelon.eve.fly.itembrowser

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The item database against a small ESI: the Rifter's real ids, group, category and market group path (the SDE
 * fixture in tests/fixtures/industrial-sde), with a few attributes and a skill requirement added.
 */
class ItemBrowserTest {
    private fun ids(vararg v: Long) = buildJsonArray { v.forEach { add(it) } }
    private fun type(id: Long, name: String, group: Int, market: Int? = null, published: Boolean = true, description: String = "", vararg attrs: Pair<Int, Double>) = buildJsonObject {
        put("type_id", id); put("name", name); put("group_id", group); put("published", published); put("description", description)
        if (market != null) put("market_group_id", market)
        put("volume", 27289.0); put("packaged_volume", 2500.0); put("mass", 1_067_000.0); put("capacity", 140.0); put("radius", 31.0); put("portion_size", 1)
        put("dogma_attributes", buildJsonArray { attrs.forEach { (a, v) -> add(buildJsonObject { put("attribute_id", a); put("value", v) }) } })
    }
    private fun attr(id: Int, name: String, display: String?, unit: Int?, published: Boolean = true) = buildJsonObject {
        put("attribute_id", id); put("name", name); if (display != null) put("display_name", display); if (unit != null) put("unit_id", unit); put("published", published)
    }

    private val esi: Map<String, JsonObject> = mapOf(
        "universe/categories/6/" to buildJsonObject { put("category_id", 6); put("name", "Ship"); put("published", true); put("groups", ids(25, 26)) },
        "universe/categories/16/" to buildJsonObject { put("category_id", 16); put("name", "Skill"); put("published", true); put("groups", ids(257)) },
        "universe/categories/0/" to buildJsonObject { put("category_id", 0); put("name", "#System"); put("published", false); put("groups", ids(0)) },
        "universe/groups/25/" to buildJsonObject { put("group_id", 25); put("name", "Frigate"); put("category_id", 6); put("published", true); put("types", ids(587, 603, 9999)) },
        "universe/groups/26/" to buildJsonObject { put("group_id", 26); put("name", "Cruiser"); put("category_id", 6); put("published", true); put("types", ids()) },
        "universe/groups/257/" to buildJsonObject { put("group_id", 257); put("name", "Spaceship Command"); put("category_id", 16); put("published", true); put("types", ids(3329)) },
        "universe/types/587/" to type(587, "Rifter", 25, 64, description = "The <b>Rifter</b> is a very powerful combat frigate.<br><br>Its <a href=showinfo:3329>hull</a> is cheap &amp; tough.",
            attrs = arrayOf(422 to 1.0, 263 to 450.0, 37 to 365.0, 1692 to 1.0, 182 to 3329.0, 277 to 1.0, 974 to 0.85, 600 to 3329.0)),
        "universe/types/603/" to type(603, "Merlin", 25, 61),
        "universe/types/9999/" to type(9999, "Rifter Prototype", 25, published = false),
        "universe/types/3329/" to type(3329, "Minmatar Frigate", 257, 377),
        "markets/groups/64/" to buildJsonObject { put("market_group_id", 64); put("name", "Minmatar"); put("parent_group_id", 5) },
        "markets/groups/5/" to buildJsonObject { put("market_group_id", 5); put("name", "Standard Frigates"); put("parent_group_id", 1361) },
        "markets/groups/1361/" to buildJsonObject { put("market_group_id", 1361); put("name", "Frigates"); put("parent_group_id", 4) },
        "markets/groups/4/" to buildJsonObject { put("market_group_id", 4); put("name", "Ships") },
        "dogma/attributes/422/" to attr(422, "techLevel", "Tech Level", 140),
        "dogma/attributes/263/" to attr(263, "shieldCapacity", "Shield Capacity", 113),
        "dogma/attributes/37/" to attr(37, "maxVelocity", "Maximum Velocity", 11),
        "dogma/attributes/1692/" to attr(1692, "metaGroupID", null, null, published = false),
        "dogma/attributes/974/" to attr(974, "shieldEmDamageResonance", "EM dmg resistance", 108),
        "dogma/attributes/600/" to attr(600, "fakeTypeRef", "Uses", 116),
    )

    private val calls = mutableListOf<String>()
    private var offline = false

    private fun catalog() = ItemCatalog(
        get = { path -> calls += path; if (offline) null else esi[path] },
        getArray = { path -> calls += path; if (offline) null else if (path == "universe/categories/") ids(16, 6, 0) else null },
        lookupNames = { names ->
            buildJsonObject {
                put("inventory_types", JsonArray(names.filter { it.equals("rifter", ignoreCase = true) }.map { buildJsonObject { put("id", 587); put("name", "Rifter") } }))
            }
        },
        names = { ids -> ids.associateWith { mapOf(3329L to "Minmatar Frigate")[it] ?: "?" } },
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun stop() = scope.cancel()

    @Test fun parsesAndSkipsUnpublished() {
        assertNull(parseCategory(esi.getValue("universe/categories/0/")))
        assertEquals(Category(6, "Ship", listOf(25, 26)), parseCategory(esi.getValue("universe/categories/6/")))
        val rifter = parseType(esi.getValue("universe/types/587/"))!!
        assertEquals(64, rifter.marketGroupId)
        assertEquals(450.0, rifter.dogma[263]!!, 0.0)
        assertFalse(parseType(esi.getValue("universe/types/9999/"))!!.published)
        assertNull(parseType(buildJsonObject { put("name", "no id") }))
    }

    @Test fun cleansDescriptions() {
        assertEquals("The Rifter is a very powerful combat frigate.\n\nIts hull is cheap & tough.",
            cleanDescription("The <b>Rifter</b> is a very powerful combat frigate.<br><br>Its <a href=showinfo:3329>hull</a> is cheap &amp; tough."))
        assertEquals("a\n\nb", cleanDescription("a<br/><br/><br/><br/>b"))
    }

    @Test fun readsRequiredSkillsInOrder() {
        assertEquals(listOf(3329L to 1, 3300L to 3), requiredSkills(mapOf(182 to 3329.0, 277 to 1.0, 183 to 3300.0, 278 to 3.0, 184 to 0.0)))
        assertEquals(emptyList<Pair<Long, Int>>(), requiredSkills(emptyMap()))
    }

    @Test fun formatsUnitsLikeShowInfo() {
        assertEquals("365 m/s", formatAttributeValue(11, 365.0))
        assertEquals("15 %", formatAttributeValue(108, 0.85))
        assertEquals("10 %", formatAttributeValue(109, 1.1))
        assertEquals("25 %", formatAttributeValue(127, 0.25))
        assertEquals("2.5 s", formatAttributeValue(101, 2500.0))
        assertEquals("1,067,000 kg", formatAttributeValue(2, 1_067_000.0))
        assertEquals("0.125 m³", formatAttributeValue(9, 0.125))
        assertEquals("Level 1", formatAttributeValue(140, 1.0))
        assertEquals("Yes", formatAttributeValue(137, 1.0))
        assertEquals("Medium", formatAttributeValue(117, 2.0))
        assertEquals("Minmatar Frigate", formatAttributeValue(116, 3329.0) { if (it == 3329L) "Minmatar Frigate" else null })
        assertEquals("Type 42", formatAttributeValue(116, 42.0))
        assertEquals("12.5", formatAttributeValue(null, 12.5))
    }

    @Test fun ranksSearch() {
        val entries = listOf(
            SearchHit(HitKind.Item, 1, "Rifter"), SearchHit(HitKind.Item, 2, "Republic Fleet Rifter"),
            SearchHit(HitKind.Item, 3, "Rifter Blueprint"), SearchHit(HitKind.Item, 4, "Merlin"),
            SearchHit(HitKind.Group, 5, "Frigate"), SearchHit(HitKind.Item, 6, "Drifter Battleship"),
        )
        assertEquals(listOf("Rifter", "Rifter Blueprint", "Republic Fleet Rifter", "Drifter Battleship"), rankSearch("rift", entries).map { it.name })
        assertEquals(listOf("Rifter"), rankSearch("  RIFTER ", entries).take(1).map { it.name })
        assertTrue(rankSearch("r", entries).isEmpty())
        assertEquals(2, rankSearch("rif", entries, limit = 2).size)
    }

    @Test fun browsesCategoriesGroupsAndItems() = runBlocking {
        val cat = catalog()
        assertEquals(listOf("Ship", "Skill"), cat.categories()!!.map { it.name })
        // Cruiser has no types and is left out; the unpublished prototype is not an item.
        assertEquals(listOf("Frigate"), cat.groupsOf(6)!!.map { it.name })
        assertEquals(listOf("Merlin", "Rifter"), cat.itemsOf(25)!!.map { it.name })
        // Read once: a second visit costs no call.
        val before = calls.size
        cat.categories(); cat.groupsOf(6); cat.itemsOf(25)
        assertEquals(before, calls.size)
        assertNull(cat.groupsOf(404))
    }

    @Test fun buildsTheDetail() = runBlocking {
        val d = catalog().detail(587)!!
        assertEquals("Rifter", d.name)
        assertEquals("Frigate", d.group?.name)
        assertEquals("Ship", d.category?.name)
        assertEquals(listOf("Ships", "Frigates", "Standard Frigates", "Minmatar"), d.marketPath)
        assertEquals(listOf(RequiredSkill(3329, "Minmatar Frigate", 1)), d.requiredSkills)
        assertEquals(listOf("Volume" to "27,289 m³", "Packaged volume" to "2,500 m³", "Mass" to "1,067,000 kg", "Capacity" to "140 m³", "Radius" to "31 m"),
            d.basics.map { it.label to it.value })
        // Unpublished attributes and the skill slots stay out; a typeID value reads as the type's name.
        assertEquals(listOf("EM dmg resistance" to "15 %", "Maximum Velocity" to "365 m/s", "Shield Capacity" to "450 HP", "Tech Level" to "Level 1", "Uses" to "Minmatar Frigate"),
            d.attributes.map { it.label to it.value })
        assertTrue(d.description.startsWith("The Rifter is"))
    }

    @Test fun marketPathStopsOnALoop() = runBlocking {
        val loop = ItemCatalog(get = { p -> if (p == "markets/groups/1/") buildJsonObject { put("market_group_id", 1); put("name", "A"); put("parent_group_id", 1) } else null }, getArray = { null })
        assertEquals(12, loop.marketPath(1).size)
        assertEquals(emptyList<String>(), loop.marketPath(null))
    }

    @Test fun searchFindsLoadedNamesAndExactMatches() = runBlocking {
        val cat = catalog()
        // Nothing read yet: only EVE's exact-name lookup can answer.
        assertEquals(listOf(SearchHit(HitKind.Item, 587, "Rifter", "Frigate")), cat.search("rifter"))
        assertTrue(cat.search("merl").isEmpty())
        cat.categories(); cat.groupsOf(6); cat.itemsOf(25)
        assertEquals(listOf(SearchHit(HitKind.Item, 603, "Merlin", "Frigate")), cat.search("merl"))
        assertEquals(listOf(SearchHit(HitKind.Group, 25, "Frigate", "Ship")), cat.search("frig"))
        // The unpublished prototype never shows.
        assertEquals(listOf("Rifter"), cat.search("rifter").map { it.name })
    }

    private suspend fun ItemBrowser.settle(check: (ItemBrowserUi) -> Boolean): ItemBrowserUi = withTimeout(5_000) { ui.first { check(it) } }

    @Test fun navigatesForwardBackAndByBreadcrumb() = runBlocking {
        val b = ItemBrowser(catalog(), scope, searchDelayMillis = 0)
        b.start()
        val root = b.settle { it.categories != null && !it.loading }
        b.openCategory(root.categories!!.first { it.name == "Ship" })
        val groups = b.settle { 6 in it.groups && !it.loading }
        b.openGroup(groups.groups.getValue(6).single())
        val items = b.settle { 25 in it.items && !it.loading }
        val rifter = items.items.getValue(25).first { it.name == "Rifter" }
        b.openItem(rifter.id, rifter.name)
        val detail = b.settle { 587L in it.details && !it.loading }
        assertEquals(listOf("Categories", "Ship", "Frigate", "Rifter"), detail.stack.map { it.title })

        assertTrue(b.back())
        assertEquals(ItemPage.Items(25, "Frigate"), b.ui.value.page)
        b.popTo(0)
        assertEquals(listOf(ItemPage.Categories), b.ui.value.stack)
        assertFalse(b.back())
    }

    @Test fun searchOpensAResultAndBackLeavesSearchFirst() = runBlocking {
        val b = ItemBrowser(catalog(), scope, searchDelayMillis = 0)
        b.start()
        b.settle { it.categories != null }
        b.search("r")
        assertTrue(b.ui.value.hits.isEmpty())
        b.search("rifter")
        val found = b.settle { !it.searching && it.hits.isNotEmpty() }
        assertTrue(found.inSearch)
        assertTrue(b.back())
        assertEquals("", b.ui.value.query)

        b.search("rifter")
        val again = b.settle { !it.searching && it.hits.isNotEmpty() }
        b.open(again.hits.first())
        val opened = b.settle { 587L in it.details && !it.loading }
        assertEquals("", opened.query)
        assertEquals(ItemPage.Detail(587, "Rifter"), opened.page)
    }

    @Test fun aFailedReadShowsANoteAndRetries() = runBlocking {
        offline = true
        val b = ItemBrowser(catalog(), scope, searchDelayMillis = 0)
        b.start()
        val failed = b.settle { !it.loading && it.note != null }
        assertNull(failed.categories)
        offline = false
        b.retry()
        val ok = b.settle { !it.loading && it.categories != null }
        assertNull(ok.note)
        delay(1)
        assertNotNull(ok.categories)
    }
}
