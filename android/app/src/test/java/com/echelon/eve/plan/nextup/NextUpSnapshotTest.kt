package com.echelon.eve.plan.nextup

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import com.echelon.eve.core.nextup.NextUpState
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import com.echelon.eve.ui.components.EchelonPage
import org.junit.Rule
import org.junit.Test

/** The Plan tab's Next up on its own, in each state it can be in (specs/next-up.md, 6). */
class NextUpSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi()

    private fun section(state: NextUpState) = paparazzi.echelon { EchelonPage(scroll = false) { NextUpSection(state, {}, {}) } }

    @Test fun complete() = section(NextUpFixtures.complete)

    @Test fun loading() = section(NextUpFixtures.loading)

    @Test fun marketLoading() = section(NextUpFixtures.marketLoading)

    @Test fun marketFailed() = section(NextUpFixtures.marketFailed)

    @Test fun empty() = section(NextUpFixtures.empty)

    @Test fun notConnected() = section(NextUpFixtures.notConnected)
}

/** The complete list on a 360 dp phone with the font at 1.3×: rows grow (heightIn) rather than clip. */
class NextUpLargeFontSnapshotTest {
    @get:Rule val paparazzi = Paparazzi(
        // 360 dp at the Pixel 8's 420 dpi: 360 × 420 / 160 = 945 px.
        deviceConfig = DeviceConfig.PIXEL_8.copy(screenWidth = 945, fontScale = 1.3f),
        theme = "android:Theme.Material.NoActionBar", renderingMode = RenderingMode.NORMAL, maxPercentDifference = 0.1,
    )

    @Test fun completeNarrowLargeFont() = paparazzi.echelon { EchelonPage(scroll = false) { NextUpSection(NextUpFixtures.complete, {}, {}) } }
}
