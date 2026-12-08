package com.echelon.eve

import androidx.compose.ui.unit.dp
import com.echelon.eve.core.api.e2eCleartextHost
import com.echelon.eve.core.auth.AuthManager
import com.echelon.eve.core.esi.EveNames
import com.echelon.eve.ui.components.EveImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** FR-002/FR-011: the debug build keeps today's hosts and scheme; only the e2e build type changes them. */
class DebugConfigTest {
    @Test fun `debug talks to the production hosts over HTTPS`() {
        assertEquals("com.echelon.eve.debug", BuildConfig.APPLICATION_ID)
        assertEquals("https://eve-journal-api.eve-pilots-f6933080.workers.dev", BuildConfig.API_BASE)
        assertEquals("https://esi.evetech.net/", BuildConfig.ESI_BASE)
        assertEquals("https://images.evetech.net", BuildConfig.IMAGES_BASE)
        assertEquals("https://api.eve-scout.com", BuildConfig.EVESCOUT_BASE)
        assertEquals("https://zkillboard.com", BuildConfig.ZKILL_BASE)
        assertEquals("", BuildConfig.E2E_HOST)
        assertNull(e2eCleartextHost())
    }

    @Test fun `the call sites read the BuildConfig bases`() {
        assertEquals("https://esi.evetech.net/", EveNames.ESI)
        assertEquals("https://images.evetech.net/characters/2124810474/portrait?size=128", EveImages.portrait(2124810474, 64.dp))
    }

    @Test fun `debug signs in through the echelon scheme`() {
        assertEquals("echelon", BuildConfig.AUTH_SCHEME)
        assertEquals("echelon", AuthManager.SCHEME)
    }

    // The committed google-services.json has a debug client; the e2e build drops it (E2eConfigTest checks the same field).
    @Test fun `debug keeps its Firebase config`() {
        Class.forName("com.echelon.eve.R\$string").getField("google_app_id")
    }
}
