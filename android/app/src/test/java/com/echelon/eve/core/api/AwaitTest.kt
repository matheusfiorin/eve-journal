package com.echelon.eve.core.api

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    /**
     * OkHttp skips onFailure when onResponse throws, so an exception other than an IOException while the body is read
     * would leave the caller suspended for ever. It must reach the caller instead (the timeout only catches a hang).
     */
    @Test fun aBodyReadThatThrowsAnyExceptionResumesTheCallerWithIt() = runBlocking {
        val broken = object : ForwardingSource(Buffer()) { override fun read(sink: Buffer, byteCount: Long): Long = throw IllegalStateException("broken body") }.buffer()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(broken.asResponseBody(null, -1)).build()
        }.build()
        val thrown = runCatching { withTimeout(5_000) { client.newCall(Request.Builder().url("http://localhost/broken").build()).await() } }.exceptionOrNull()
        // A TimeoutCancellationException is an IllegalStateException too: rule the hang out first.
        assertFalse("await() hung until the timeout", thrown is TimeoutCancellationException)
        assertTrue("expected the body's exception, got $thrown", thrown is IllegalStateException)
        assertEquals("broken body", thrown?.message)
    }
}
