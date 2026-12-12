package com.echelon.eve.core.esi

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The list and exact-name lookups the item database adds to the shared public ESI client. */
class EveNamesTest {
    private lateinit var server: MockWebServer
    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() = server.close()

    @Test fun readsAListAndPinsTheCompatibilityDate() = runBlocking {
        server.enqueue(json("[4,6,16]"))
        val names = EveNames(OkHttpClient(), server.url("/"))
        assertEquals(listOf("4", "6", "16"), names.getArray("universe/categories/")!!.map { it.jsonPrimitive.content })
        val request = server.takeRequest()
        assertEquals("/universe/categories/", request.url.encodedPath)
        assertEquals(EveNames.COMPAT, request.url.queryParameter("compatibility_date"))
    }

    @Test fun looksUpExactNamesWithAPost() = runBlocking {
        server.enqueue(json("""{"inventory_types":[{"id":587,"name":"Rifter"}]}"""))
        val names = EveNames(OkHttpClient(), server.url("/"))
        val got = names.ids(listOf("Rifter"))!!
        assertEquals(587L, ((got["inventory_types"] as JsonArray)[0] as JsonObject)["id"]!!.jsonPrimitive.content.toLong())
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/universe/ids/", request.url.encodedPath)
    }

    @Test fun namesOneTypeWithAGetWhenTheListFailed() = runBlocking {
        // universe/names is all or nothing: one unknown id and ESI answers 404 for the whole list.
        server.enqueue(json("""{"error":"Ensure all IDs are valid before resolving."}""", code = 404))
        server.enqueue(json("""{"type_id":3392,"name":"Mechanics","group_id":275}"""))
        val names = EveNames(OkHttpClient(), server.url("/"))
        names.resolve(listOf(3392L, 1L))
        assertNull(names.name(3392L))
        server.takeRequest()
        assertEquals("Mechanics", names.typeName(3392L))
        assertEquals("Mechanics", names.names.value[3392L])
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/universe/types/3392/", request.url.encodedPath)
        // Known now: no second request.
        assertEquals("Mechanics", names.typeName(3392L))
        assertEquals(2, server.requestCount)
    }

    @Test fun anUnknownTypeHasNoName() = runBlocking {
        server.enqueue(json("""{"error":"Type not found!"}""", code = 404))
        val names = EveNames(OkHttpClient(), server.url("/"))
        assertNull(names.typeName(3392L))
        assertNull(names.name(3392L))
    }

    @Test fun aFailureIsNull() = runBlocking {
        server.enqueue(json("""{"error":"down"}""", code = 503))
        server.enqueue(json("not json"))
        val names = EveNames(OkHttpClient(), server.url("/"))
        assertNull(names.getArray("universe/categories/"))
        assertNull(names.ids(listOf("Rifter")))
    }

    @Test fun asksEachVolumeOnceAndRetriesAMiss() = runBlocking {
        server.enqueue(json("""{"type_id":2268,"name":"Aqueous Liquids","volume":0.01}"""))
        server.enqueue(json("""{"error":"Type not found"}""", code = 404))
        val names = EveNames(OkHttpClient(), server.url("/"))
        assertEquals(mapOf(2268L to 0.01), names.volumes(listOf(2268L, 9L, 2268L)))
        assertEquals("/universe/types/2268/", server.takeRequest().url.encodedPath)
        assertEquals("/universe/types/9/", server.takeRequest().url.encodedPath)
        // 2268 is known now; 9 is asked again.
        server.enqueue(json("""{"type_id":9,"name":"Nine","volume":1.5}"""))
        assertEquals(mapOf(2268L to 0.01, 9L to 1.5), names.volumes(listOf(2268L, 9L)))
        assertEquals(3, server.requestCount)
    }
}
