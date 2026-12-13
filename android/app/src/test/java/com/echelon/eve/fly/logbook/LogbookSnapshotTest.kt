package com.echelon.eve.fly.logbook

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import com.echelon.eve.ui.components.Tone
import org.junit.Rule
import org.junit.Test

/** Pilot › Logbook goldens: the list (full, filtered, empty, with losses, locked, first open) and the reading screen. */
class LogbookSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi(tall = true)
    private val f = LogbookListFixtures
    private val synced = "Synced at 14:32. 2 changes waiting."
    private fun list(
        entries: List<com.echelon.eve.core.logbook.Entry> = f.entries,
        losses: List<LossLine> = emptyList(),
        filter: LogbookFilter = LogbookFilter(),
    ) = LogbookListUi(entries = entries, losses = losses, filter = filter, today = f.TODAY, syncLine = synced, syncTone = Tone.Ok, appPilots = f.pilots)

    @Test fun listFull() = paparazzi.echelon { LogbookListScreen(list(), LogbookListActions(), scroll = false) }

    @Test fun listFiltered() = paparazzi.echelon {
        LogbookListScreen(list(losses = f.losses, filter = LogbookFilter(query = "thera", pilot = "Decxus", category = "Adventure")), LogbookListActions(), scroll = false)
    }

    @Test fun listEmpty() = paparazzi.echelon {
        LogbookListScreen(LogbookListUi(today = f.TODAY, syncOn = false, syncLine = "Off: entries stay only on this phone."), LogbookListActions(), scroll = false)
    }

    @Test fun listWithLosses() = paparazzi.echelon { LogbookListScreen(list(losses = f.losses), LogbookListActions(), scroll = false) }

    @Test fun listOnlyLossesNoneRecorded() = paparazzi.echelon {
        LogbookListScreen(list(filter = LogbookFilter(show = LogbookShow.Losses)), LogbookListActions(), scroll = false)
    }

    @Test fun listLocked() = paparazzi.echelon {
        LogbookListScreen(LogbookListUi(problem = "logbook.json is not valid JSON. Nothing is written over it until it is restored.", syncLine = synced, syncTone = Tone.Ok), LogbookListActions(), scroll = false)
    }

    /** The first open with sync on: the one-time line about sync above the sync line (spec §5). */
    @Test fun listFirstOpenNotice() = paparazzi.echelon {
        LogbookListScreen(LogbookListUi(today = f.TODAY, syncLine = "On. Waiting for the first sync…", appPilots = f.pilots, notice = true), LogbookListActions(), scroll = false)
    }

    @Test fun reading() = paparazzi.echelon { LogbookReadingScreen(LogbookReadingUi(f.lesson), LogbookReadingActions(), scroll = false) }

    @Test fun readingGone() = paparazzi.echelon { LogbookReadingScreen(LogbookReadingUi(null), LogbookReadingActions(), scroll = false) }
}

/** A small phone at a large font (spec §9): 360 dp wide (Nexus 5) with the font at 1.3×. [tall] renders the whole height. */
private fun smallScreenPaparazzi(tall: Boolean) = Paparazzi(
    deviceConfig = DeviceConfig.NEXUS_5.copy(fontScale = 1.3f),
    theme = "android:Theme.Material.NoActionBar",
    renderingMode = if (tall) RenderingMode.V_SCROLL else RenderingMode.NORMAL,
    maxPercentDifference = 0.1,
)

/** The full list, with losses, on a small phone at 1.3× font: rows, stats and chips still fit. */
class LogbookListSmallScreenSnapshotTest {
    @get:Rule val paparazzi = smallScreenPaparazzi(tall = true)
    private val f = LogbookListFixtures

    @Test fun listSmallLargeFont() = paparazzi.echelon {
        LogbookListScreen(
            LogbookListUi(entries = f.entries, losses = f.losses, today = f.TODAY, syncLine = "Synced at 14:32. 2 changes waiting.", syncTone = Tone.Ok, appPilots = f.pilots),
            LogbookListActions(), scroll = false,
        )
    }
}

/** The editor on a small phone at 1.3× font: filled, and with an error. */
class LogbookEditorSmallScreenSnapshotTest {
    @get:Rule val paparazzi = smallScreenPaparazzi(tall = false)

    @Test fun editorSmallLargeFont() = paparazzi.echelon { LogbookEditorScreen(LogbookEditorFixtures.filled) }
    @Test fun editorErrorSmallLargeFont() = paparazzi.echelon { LogbookEditorScreen(LogbookEditorFixtures.error) }
}
