package com.echelon.eve.e2e

import androidx.compose.ui.unit.dp
import com.echelon.eve.BuildConfig
import com.echelon.eve.core.api.EchelonApi
import com.echelon.eve.core.api.e2eCleartextHost
import com.echelon.eve.core.api.e2eOnly
import com.echelon.eve.core.auth.AuthManager
import com.echelon.eve.core.esi.EveNames
import com.echelon.eve.ui.components.EveImages
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * FR-002/FR-012 (docs/briefs/android-e2e-ci.md): the e2e build type differs from debug only in its hosts (all on the
 * fake backend, android/e2e/server.mjs, reached from the emulator at 10.0.2.2:8787), the cleartext exception for that
 * host, the sign-in scheme and the application id. Run with `:app:testE2eUnitTest --tests 'com.echelon.eve.e2e.*'`.
 */
class E2eConfigTest {
    private val fake = "http://10.0.2.2:8787"

    @Test fun `every base URL points at the fake backend`() {
        assertEquals(fake, BuildConfig.API_BASE)
        assertEquals("$fake/_esi/", BuildConfig.ESI_BASE)
        assertEquals("$fake/_images", BuildConfig.IMAGES_BASE)
        assertEquals("$fake/_evescout", BuildConfig.EVESCOUT_BASE)
        assertEquals("$fake/_zkill", BuildConfig.ZKILL_BASE)
        assertEquals("10.0.2.2:8787", BuildConfig.E2E_HOST)
    }

    @Test fun `the call sites read the fake backend`() {
        assertEquals("$fake/_esi/", EveNames.ESI)
        assertEquals("$fake/_images/characters/2124810474/portrait?size=128", EveImages.portrait(2124810474, 64.dp))
    }

    @Test fun `a build of its own, signing in through echelon-e2e`() {
        assertEquals("e2e", BuildConfig.BUILD_TYPE)
        assertEquals("com.echelon.eve.e2e", BuildConfig.APPLICATION_ID)
        assertTrue(BuildConfig.DEBUG)
        assertEquals("echelon-e2e", BuildConfig.AUTH_SCHEME)
        assertEquals("echelon-e2e", AuthManager.SCHEME)
    }

    @Test fun `the backend client accepts the cleartext fake backend`() {
        assertEquals("10.0.2.2", e2eCleartextHost())
        assertEquals("10.0.2.2", EchelonApi(BuildConfig.API_BASE, OkHttpClient(), cleartextHost = e2eCleartextHost()).base.host)
    }

    // The logger is the test's: android.util.Log on this JVM is Paparazzi's layoutlib, whose native println fails.
    @Test fun `the app's HTTP client refuses every other host`() {
        val logged = mutableListOf<String>()
        val http = OkHttpClient.Builder().e2eOnly(BuildConfig.E2E_HOST) { logged += it }.build()
        assertThrows(IOException::class.java) { http.newCall(Request.Builder().url("https://esi.evetech.net/latest/status/").build()).execute().close() }
        assertEquals(listOf("E2E-BLOCKED esi.evetech.net"), logged)
    }

    @Test fun `no Firebase config, so FCM never reaches Google`() {
        assertThrows(NoSuchFieldException::class.java) { Class.forName("com.echelon.eve.R\$string").getField("google_app_id") }
    }
}
