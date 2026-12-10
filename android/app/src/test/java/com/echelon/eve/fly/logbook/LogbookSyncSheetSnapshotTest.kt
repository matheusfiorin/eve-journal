package com.echelon.eve.fly.logbook

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import com.echelon.eve.core.logbook.JournalCalls
import com.echelon.eve.core.logbook.LogbookStore
import com.echelon.eve.core.logbook.SyncStatus
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import com.echelon.eve.ui.theme.Spacing
import org.junit.Rule
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

/** The "Logbook sync & backup" sheet's content, without the app: on, off, a failed sync, a locked journal, a restore. */
class LogbookSyncSheetSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi(tall = true)

    private val zone = ZoneId.of("America/Sao_Paulo")
    // 2026-12-10 14:32 in São Paulo.
    private val at = 1_796_923_920_000L
    // A fixed locale, so the clock reads the same on every machine that records the goldens.
    private fun line(status: SyncStatus, locked: Boolean = false) = LogbookSyncWords.line(status, locked, zone, Locale.UK)
    private fun sheet(ui: LogbookSyncUi) = paparazzi.echelon { LogbookSyncContent(ui, LogbookSyncActions(), Modifier.padding(Spacing.gutter)) }

    @Test fun on() = sheet(LogbookSyncUi(line(SyncStatus(on = true, lastAt = at, waiting = 2)), note = "Backup saved, with 3 wing goals. It contains private notes."))

    @Test fun off() = sheet(LogbookSyncUi(line(SyncStatus(on = false))))

    @Test fun syncFailed() = sheet(LogbookSyncUi(line(SyncStatus(on = true, lastAt = at, error = "Connect a pilot to sync.")), note = "Import failed: This file is not a Flight Journal v1 backup.", noteError = true))

    @Test fun locked() = sheet(LogbookSyncUi(line(SyncStatus(on = true), locked = true), locked = true,
        problem = "The Logbook on this phone could not be read (Invalid journal entry.). Nothing was changed. Save the raw recovery file to keep it."))

    @Test fun restorePreview() = sheet(LogbookSyncUi(line(SyncStatus(on = true, lastAt = at)),
        restore = LogbookRestoreWords.of(LogbookStore.ImportPreview(entries = 12, goals = 4, merge = JournalCalls.Summary(added = 3, newer = 2, kept = 7), lost = 1), syncOn = true)))

    @Test fun settingsCard() = paparazzi.echelon { LogbookSyncSwitchCard(line(SyncStatus(on = true, lastAt = at)), onSet = {}) }
}
