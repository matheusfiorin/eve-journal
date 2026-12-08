package com.echelon.eve.core.api

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Call.await() resumes on the caller's dispatcher, and every caller reads the body right after it, often on the main
 * thread, where Android forbids socket reads. The e2e run caught it (NetworkOnMainThreadException in EchelonApi.request
 * when the fake backend's answer arrived in pieces), so await() must hand over a body that is already in memory.
 */
class AwaitTest {
    private val server = MockWebServer()

    @After fun stop() = server.close()

    @Test fun awaitHandsOverABodyThatIsAlreadyRead() = runBlocking {
        val body = "x".repeat(4096)
        // In eight pieces, 50 ms apart: the headers arrive long before the end of the body.
        server.enqueue(MockResponse.Builder().body(body).throttleBody(512, 50, TimeUnit.MILLISECONDS).build())
        server.start()
        val response = OkHttpClient().newCall(Request.Builder().url(server.url("/slow")).build()).await()
        // Nothing more can come from the socket now: what await() handed over is all there is.
        server.close()
        assertEquals(body, response.use { it.body.string() })
    }
}
