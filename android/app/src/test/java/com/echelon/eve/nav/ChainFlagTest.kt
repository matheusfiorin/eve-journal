package com.echelon.eve.nav

import com.echelon.eve.core.data.MemoryPrefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChainFlagTest {
    @Test fun theChainFeatureIsHiddenUnlessThisIsADebugBuildOrTheSettingsToggleIsOn() {
        assertFalse(Features.Chain.enabled(debug = false, toggle = false))
        assertTrue(Features.Chain.enabled(debug = true, toggle = false))
        assertTrue(Features.Chain.enabled(debug = false, toggle = true))
    }

    @Test fun theToggleIsOffByDefault() = runBlocking {
        assertFalse(MemoryPrefs().chainEnabled.first())
    }
}
