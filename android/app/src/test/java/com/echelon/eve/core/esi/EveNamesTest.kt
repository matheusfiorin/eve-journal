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

    @Test fun aFailureIsNull() = runBlocking {
        server.enqueue(json("""{"error":"down"}""", code = 503))
        server.enqueue(json("not json"))
        val names = EveNames(OkHttpClient(), server.url("/"))
        assertNull(names.getArray("universe/categories/"))
        assertNull(names.ids(listOf("Rifter")))
    }
}
