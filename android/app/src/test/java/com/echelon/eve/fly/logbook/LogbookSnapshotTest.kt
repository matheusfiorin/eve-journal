package com.echelon.eve.fly.logbook

import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import com.echelon.eve.ui.components.Tone
import org.junit.Rule
import org.junit.Test

/** Pilot › Logbook goldens: the list (full, filtered, empty, with losses, locked) and the reading screen. */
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

    @Test fun reading() = paparazzi.echelon { LogbookReadingScreen(LogbookReadingUi(f.lesson), LogbookReadingActions(), scroll = false) }

    @Test fun readingGone() = paparazzi.echelon { LogbookReadingScreen(LogbookReadingUi(null), LogbookReadingActions(), scroll = false) }
}
