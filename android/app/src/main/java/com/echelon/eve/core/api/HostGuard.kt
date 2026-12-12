package com.echelon.eve.core.api

import android.util.Log
import com.echelon.eve.BuildConfig
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException

private val warn: (String) -> Unit = { Log.w("Echelon", it) }

/**
 * The e2e build's network fence (FR-012, docs/briefs/android-e2e-ci.md): a request to any host:port but [only] (the
 * fake backend) fails, and so does a name lookup for any other host. Installed as an application interceptor (the first
 * request fails before it connects) and as a network interceptor, which sees every hop, a redirect's included: OkHttp
 * follows a redirect past the application interceptors and asks [Dns] nothing for an IP literal or for the fake
 * backend's own host on another port, so only the network interceptor stops those, before the request is sent. Each
 * refusal logs `E2E-BLOCKED <host>` (or `<host>:<port>`); the CI job fails when logcat has that line, because the app may
 * swallow the error.
 */
class HostGuard(only: String, private val log: (String) -> Unit = warn) : Interceptor, Dns {
    private val host = only.substringBeforeLast(':')
    private val port = only.substringAfterLast(':').toInt()

    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (url.host != host) refuse(url.host) else if (url.port != port) refuse("${url.host}:${url.port}")
        return chain.proceed(chain.request())
    }

    override fun lookup(hostname: String): List<InetAddress> {
        if (hostname != host) { log("E2E-BLOCKED $hostname"); throw UnknownHostException("The e2e build only reaches the fake backend, not $hostname") }
        return Dns.SYSTEM.lookup(hostname)
    }

    private fun refuse(what: String): Nothing { log("E2E-BLOCKED $what"); throw IOException("The e2e build only reaches the fake backend, not $what") }
}

/** Limits the client to [hostPort] (BuildConfig.E2E_HOST); an empty one, as in debug and release, changes nothing. */
fun OkHttpClient.Builder.e2eOnly(hostPort: String, log: (String) -> Unit = warn): OkHttpClient.Builder =
    if (hostPort.isEmpty()) this else HostGuard(hostPort, log).let { addInterceptor(it).addNetworkInterceptor(it).dns(it) }

/** The fake backend's host, which EchelonApi accepts over plain HTTP in the e2e build; null in every other build. */
fun e2eCleartextHost(): String? = BuildConfig.E2E_HOST.substringBeforeLast(':').ifEmpty { null }
