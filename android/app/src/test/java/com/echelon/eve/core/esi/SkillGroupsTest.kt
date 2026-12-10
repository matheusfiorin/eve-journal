package com.echelon.eve.core.esi

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** The skill groups for the pilot title: ESI's published groups, kept 7 days on disk like ui/esi.js loadSkillGroups. */
class SkillGroupsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private val esi = FakeEsi()
    private var clock = 1_800_000_000_000L
    private val day = 24 * 60 * 60 * 1000L

    /** Routes by path (the group requests run in parallel); a path in [failing] answers 503. */
    private class FakeEsi : Dispatcher() {
        val calls = CopyOnWriteArrayList<String>()
        val failing: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.url.encodedPath
            calls += path
            if (path in failing) return json("""{"error":"down"}""", 503)
            return when (path) {
                "/universe/categories/16/" -> json("""{"category_id":16,"name":"Skill","published":true,"groups":[255,275,505]}""")
                "/universe/groups/255/" -> json("""{"group_id":255,"category_id":16,"name":"Gunnery","published":true,"types":[3300,3301]}""")
                "/universe/groups/275/" -> json("""{"group_id":275,"category_id":16,"name":"Navigation","published":true,"types":[3449]}""")
                "/universe/groups/505/" -> json("""{"group_id":505,"category_id":16,"name":"Fake Skills","published":false,"types":[9955]}""")
                else -> json("""{"error":"Not found"}""", 404)
            }
        }
    }

    private val expected = listOf(SkillGroup("Gunnery", listOf(3300L, 3301L)), SkillGroup("Navigation", listOf(3449L)))

    @Before fun start() { server = MockWebServer().apply { dispatcher = esi; start() } }
    @After fun stop() = server.close()

    private fun groups(dir: File = tmp.root) = SkillGroups(EveNames(OkHttpClient(), server.url("/")), dir, now = { clock })
    private fun cacheFile(dir: File = tmp.root) = File(dir, SkillGroups.FILE)
    private fun writeCache(at: Long, groups: String) = cacheFile().writeText("""{"at":$at,"groups":$groups}""")

    @Test fun keepsOnlyPublishedGroupsAndPinsTheCompatibilityDate() = runBlocking {
        assertEquals(expected, groups().load())
        assertEquals(4, esi.calls.size)
        val first = server.takeRequest()
        assertEquals("/universe/categories/16/", first.url.encodedPath)
        assertEquals(EveNames.COMPAT, first.url.queryParameter("compatibility_date"))
        assertTrue(cacheFile().exists())
    }

    @Test fun aFreshCacheDoesNotTouchTheNetwork() = runBlocking {
        writeCache(clock - 6 * day, """[{"name":"Cached","types":[1,2]}]""")
        val g = groups()
        assertEquals(listOf(SkillGroup("Cached", listOf(1L, 2L))), g.load())
        assertEquals(listOf(SkillGroup("Cached", listOf(1L, 2L))), g.load())
        assertEquals(0, server.requestCount)
    }

    @Test fun aFetchIsKeptInMemoryAndOnDisk() = runBlocking {
        val g = groups()
        g.load()
        g.load()
        assertEquals(4, server.requestCount)
        // A new instance (a new process) reads the file instead of ESI.
        assertEquals(expected, groups().load())
        assertEquals(4, server.requestCount)
    }

    @Test fun concurrentCallersFetchOnce() = runBlocking {
        val g = groups()
        val both = listOf(async { g.load() }, async { g.load() }).awaitAll()
        assertEquals(listOf(expected, expected), both)
        assertEquals(4, server.requestCount)
    }

    @Test fun aStaleCacheIsRefetched() = runBlocking {
        writeCache(clock - 8 * day, """[{"name":"Old","types":[1]}]""")
        assertEquals(expected, groups().load())
        assertEquals(4, server.requestCount)
        assertTrue(cacheFile().readText().contains("Navigation"))
    }

    @Test fun aStaleCacheServesWhenEsiIsDown() = runBlocking {
        writeCache(clock - 8 * day, """[{"name":"Old","types":[1]}]""")
        esi.failing += "/universe/categories/16/"
        val g = groups()
        assertEquals(listOf(SkillGroup("Old", listOf(1L))), g.load())
        // The stale copy is not taken as fresh: the next call asks ESI again, and then keeps the answer.
        esi.failing.clear()
        assertEquals(expected, g.load())
    }

    @Test fun oneFailedGroupKeepsNothingPartial() = runBlocking {
        esi.failing += "/universe/groups/275/"
        assertNull(groups().load())
        assertFalse(cacheFile().exists())

        writeCache(clock - 8 * day, """[{"name":"Old","types":[1]}]""")
        val before = cacheFile().readText()
        assertEquals(listOf(SkillGroup("Old", listOf(1L))), groups().load())
        assertEquals(before, cacheFile().readText())
    }

    @Test fun aCorruptCacheIsRefetched() = runBlocking {
        cacheFile().writeText("{not json")
        assertEquals(expected, groups().load())
        assertEquals(4, server.requestCount)
    }

    @Test fun aMissingDirectoryIsCreated() = runBlocking {
        val dir = File(tmp.root, "nested/cache")
        assertEquals(expected, groups(dir).load())
        assertTrue(cacheFile(dir).exists())
    }

    @Test fun theJsonShapeIsNameAndTypes() = runBlocking {
        val array: JsonArray = groups().json()!!
        assertEquals(2, array.size)
        val first = array[0] as JsonObject
        assertEquals(setOf("name", "types"), first.keys)
        assertEquals("Gunnery", first["name"]!!.jsonPrimitive.content)
        assertEquals(listOf(3300L, 3301L), (first["types"] as JsonArray).map { it.jsonPrimitive.content.toLong() })
        assertEquals("""[{"name":"Gunnery","types":[3300,3301]},{"name":"Navigation","types":[3449]}]""", array.toString())
    }
}
