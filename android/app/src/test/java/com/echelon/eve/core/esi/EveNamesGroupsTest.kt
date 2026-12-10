package com.echelon.eve.core.esi

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** A public ESI that answers from [routes] (404 otherwise), records paths and the most requests it served at once. */
private class FakeEsi(private val delayMs: Long = 0) : Dispatcher() {
    val routes = ConcurrentHashMap<String, String>()
    val paths = CopyOnWriteArrayList<String>()
    private val lock = Any()
    private var inFlight = 0
    private var most = 0
    fun peak() = synchronized(lock) { most }
    fun count(prefix: String) = paths.count { it.startsWith(prefix) }
    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        paths += path
        synchronized(lock) { inFlight++; most = maxOf(most, inFlight) }
        try {
            if (delayMs > 0) Thread.sleep(delayMs)
            val body = routes[path] ?: return json("""{"error":"Not found"}""", 404)
            return json(body)
        } finally { synchronized(lock) { inFlight-- } }
    }
}

/** Type categories (types → groups → categories) and skill groups, with their in-memory and on-disk caches. */
class EveNamesGroupsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var esi: FakeEsi

    private fun serve(delayMs: Long = 0) {
        esi = FakeEsi(delayMs)
        server = MockWebServer().apply { dispatcher = esi; start() }
        // Two frigates, three minerals, two drones and 999, which ESI doesn't know.
        mapOf(587 to 25, 603 to 25, 34 to 18, 35 to 18, 36 to 18, 2203 to 100, 2454 to 100).forEach { (type, group) ->
            esi.routes["/universe/types/$type/"] = """{"type_id":$type,"name":"Type $type","group_id":$group}"""
        }
        mapOf(25 to 6, 18 to 4, 100 to 18).forEach { (group, category) -> esi.routes["/universe/groups/$group/"] = """{"group_id":$group,"category_id":$category}""" }
        mapOf(6 to "Ship", 4 to "Material", 18 to "Drone").forEach { (category, name) -> esi.routes["/universe/categories/$category/"] = """{"category_id":$category,"name":"$name"}""" }
        esi.routes["/universe/categories/16/"] = """{"category_id":16,"name":"Skill","groups":[255,266,505]}"""
        esi.routes["/universe/groups/255/"] = """{"group_id":255,"name":"Gunnery","published":true,"types":[3300,3301]}"""
        esi.routes["/universe/groups/266/"] = """{"group_id":266,"name":"Corporation Management","types":[3363]}"""
        esi.routes["/universe/groups/505/"] = """{"group_id":505,"name":"Fake Skills","published":false,"types":[1]}"""
    }

    @After fun stop() = server.close()

    private val all = listOf(587L, 603L, 34L, 35L, 36L, 2203L, 2454L, 999L)
    private val expected = mapOf(587L to "Ship", 603L to "Ship", 34L to "Material", 35L to "Material", 36L to "Material", 2203L to "Drone", 2454L to "Drone")

    @Test fun namesCategoriesFourAtATimeAndAsksEachGroupAndCategoryOnce() = runBlocking {
        serve(delayMs = 150)
        val names = EveNames(OkHttpClient(), server.url("/"))
        assertEquals(expected, names.categories(all))
        assertEquals(8, esi.count("/universe/types/"))
        assertEquals(3, esi.count("/universe/groups/"))
        assertEquals(3, esi.count("/universe/categories/"))
        assertTrue("at most four lookups at once, saw ${esi.peak()}", esi.peak() in 2..4)
        // Known types are answered from memory; only the unknown one is asked again.
        assertEquals(mapOf(587L to "Ship", 34L to "Material"), names.categories(listOf(587L, 34L)))
        assertEquals(14, esi.paths.size)
        assertEquals(expected, names.categories(all))
        assertEquals(listOf("/universe/types/999/"), esi.paths.drop(14))
    }

    @Test fun reusesTheCategoriesChargesFound() = runBlocking {
        serve()
        val names = EveNames(OkHttpClient(), server.url("/"))
        assertTrue(names.charges(listOf(587L)).isEmpty())
        assertEquals(2, esi.paths.size)
        // The type's group and category are known: only the category's name is asked.
        assertEquals(mapOf(587L to "Ship"), names.categories(listOf(587L)))
        assertEquals(listOf("/universe/categories/6/"), esi.paths.drop(2))
    }

    @Test fun skillGroupsArePublishedGroupsOfCategory16KeptAWeek() = runBlocking {
        serve()
        var now = 1_000_000L
        val names = EveNames(OkHttpClient(), server.url("/"), clock = { now })
        val groups = mapOf(3300L to "Gunnery", 3301L to "Gunnery", 3363L to "Corporation Management")
        assertEquals(groups, names.skillGroups())
        assertEquals(4, esi.paths.size)
        assertEquals("/universe/categories/16/", esi.paths.first())
        now += EveNames.WEEK - 1
        assertEquals(groups, names.skillGroups())
        assertEquals(4, esi.paths.size)
        now += 1
        esi.routes["/universe/groups/266/"] = """{"group_id":266,"name":"Corporation Management","types":[3363,3368]}"""
        assertEquals(groups + (3368L to "Corporation Management"), names.skillGroups())
        assertEquals(8, esi.paths.size)
    }

    @Test fun aMissingSkillGroupKeepsTheLastListAndAsksAgain() = runBlocking {
        serve()
        esi.routes.remove("/universe/groups/266/")
        val names = EveNames(OkHttpClient(), server.url("/"))
        assertTrue(names.skillGroups().isEmpty())
        esi.routes["/universe/groups/266/"] = """{"group_id":266,"name":"Corporation Management","types":[3363]}"""
        assertEquals("Corporation Management", names.skillGroups()[3363L])
        assertEquals(8, esi.paths.size)
    }

    @Test fun categoriesAndSkillGroupsSurviveARestart() = runBlocking {
        serve()
        val dir = File(tmp.root, "esi")
        val first = EveNames(OkHttpClient(), server.url("/"), dir = dir)
        assertEquals(expected, first.categories(all))
        val skills = first.skillGroups()
        assertTrue(File(dir, "esi-groups.json").exists())
        val asked = esi.paths.size
        // A new process reads the file instead of asking ESI.
        val second = EveNames(OkHttpClient(), server.url("/"), dir = dir)
        assertEquals(mapOf(587L to "Ship", 2203L to "Drone"), second.categories(listOf(587L, 2203L)))
        assertEquals(skills, second.skillGroups())
        assertTrue(second.charges(listOf(587L, 34L)).isEmpty())
        assertEquals(asked, esi.paths.size)
        // A broken file is ignored, not fatal.
        File(dir, "esi-groups.json").writeText("{not json")
        val third = EveNames(OkHttpClient(), server.url("/"), dir = dir)
        assertEquals(mapOf(587L to "Ship"), third.categories(listOf(587L)))
        assertEquals(asked + 3, esi.paths.size)
    }
}
