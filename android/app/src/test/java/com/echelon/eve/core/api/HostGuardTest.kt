package com.echelon.eve.core.api

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList

/** FR-012: in the e2e build every HTTP client may reach the fake backend's host:port and nothing else. */
class HostGuardTest {
    private lateinit var server: MockWebServer
    private val logged = CopyOnWriteArrayList<String>()
    private lateinit var host: String
    private val only get() = "$host:${server.port}"

    @Before fun setUp() { server = MockWebServer().apply { start() }; host = server.url("/").host }
    @After fun tearDown() = server.close()

    private fun client(hostPort: String = only) = OkHttpClient.Builder().e2eOnly(hostPort) { logged += it }.build()
    private fun get(c: OkHttpClient, url: String) = c.newCall(Request.Builder().url(url).build()).execute().use { it.code to it.body.string() }

    @Test fun `passes requests to the fake backend`() {
        server.enqueue(MockResponse.Builder().body("ok").build())
        assertEquals(200 to "ok", get(client(), server.url("/api/session").toString()))
        assertEquals(emptyList<String>(), logged)
    }

    @Test fun `refuses another host before any connection and logs it`() {
        assertThrows(IOException::class.java) { get(client(), "https://esi.evetech.net/latest/status/") }
        assertEquals(listOf("E2E-BLOCKED esi.evetech.net"), logged)
    }

    @Test fun `refuses the same host on another port`() {
        val other = server.port + 1
        assertThrows(IOException::class.java) { get(client(), "http://$host:$other/") }
        assertEquals(listOf("E2E-BLOCKED $host:$other"), logged)
        assertEquals(0, server.requestCount)
    }

    @Test fun `a redirect to another host is refused by the name lookup`() {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "https://images.evetech.net/characters/1/portrait").build())
        assertThrows(UnknownHostException::class.java) { get(client(), server.url("/_images/x").toString()) }
        assertEquals(listOf("E2E-BLOCKED images.evetech.net"), logged)
    }

    // A redirect's hop never reaches the application interceptor, and OkHttp asks Dns nothing for an IP literal or for
    // the fake backend's own host: the guard must check every hop's host and port itself (as a network interceptor,
    // before the request goes out). These name the fake backend "localhost", so 127.0.0.1 is another host.
    private fun redirect(to: String) = server.enqueue(MockResponse.Builder().code(302).addHeader("Location", to).build())
    private val local get() = "localhost:${server.port}"

    @Test fun `a redirect to an IP literal is refused although no name lookup happens`() {
        val other = MockWebServer().apply { start(InetAddress.getByName("127.0.0.1"), 0) }
        try {
            other.enqueue(MockResponse.Builder().body("left the fake backend").build())
            redirect("http://127.0.0.1:${other.port}/x")
            assertThrows(IOException::class.java) { get(client(local), "http://$local/_images/x") }
            assertEquals(listOf("E2E-BLOCKED 127.0.0.1"), logged)
            assertEquals(0, other.requestCount)
        } finally { other.close() }
    }

    @Test fun `a redirect to the fake backend's host on another port is refused`() {
        val other = MockWebServer().apply { start() }
        try {
            other.enqueue(MockResponse.Builder().body("left the fake backend").build())
            redirect("http://localhost:${other.port}/x")
            assertThrows(IOException::class.java) { get(client(local), "http://$local/_images/x") }
            assertEquals(listOf("E2E-BLOCKED localhost:${other.port}"), logged)
            assertEquals(0, other.requestCount)
        } finally { other.close() }
    }

    @Test fun `name lookups answer only the fake backend's host`() {
        val guard = HostGuard("10.0.2.2:8787") { logged += it }
        assertEquals(listOf(InetAddress.getByName("10.0.2.2")), guard.lookup("10.0.2.2"))
        assertThrows(UnknownHostException::class.java) { guard.lookup("zkillboard.com") }
        assertEquals(listOf("E2E-BLOCKED zkillboard.com"), logged)
    }

    @Test fun `without an e2e host the client is left as it is`() {
        val plain = OkHttpClient.Builder().e2eOnly("").build()
        assertTrue(plain.interceptors.isEmpty())
        assertTrue(plain.networkInterceptors.isEmpty())
        assertTrue(plain.dns !is HostGuard)
    }

    @Test fun `the backend URL must be HTTPS unless it is local or the one cleartext host`() {
        val c = OkHttpClient()
        assertThrows(IllegalArgumentException::class.java) { EchelonApi("http://10.0.2.2:8787", c) }
        assertEquals("10.0.2.2", EchelonApi("http://10.0.2.2:8787", c, cleartextHost = "10.0.2.2").base.host)
        assertThrows(IllegalArgumentException::class.java) { EchelonApi("http://example.com", c, cleartextHost = "10.0.2.2") }
        assertEquals("127.0.0.1", EchelonApi("http://127.0.0.1:8787", c).base.host)
    }
}
