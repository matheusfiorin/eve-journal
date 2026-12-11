package com.echelon.eve.fly.logbook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first-open line about sync (spec §5): once, with sync on, on a journal that can be read. */
class LogbookNoticeTest {
    @Test fun theFirstOpenWithSyncOnShowsTheLine() {
        assertTrue(LogbookNotice.firstOpen(syncOn = true, locked = false, noticed = false))
    }

    @Test fun neverAgainOnceShown() {
        assertFalse(LogbookNotice.firstOpen(syncOn = true, locked = false, noticed = true))
    }

    @Test fun notWithSyncOffNorOnAJournalThatCantBeRead() {
        assertFalse(LogbookNotice.firstOpen(syncOn = false, locked = false, noticed = false))
        assertFalse(LogbookNotice.firstOpen(syncOn = true, locked = true, noticed = false))
    }

    @Test fun itStaysForTheVisitUntilDismissedOrSyncIsTurnedOff() {
        assertTrue(LogbookNotice.visible(shownThisVisit = true, dismissed = false, syncOn = true, locked = false))
        assertFalse(LogbookNotice.visible(shownThisVisit = true, dismissed = true, syncOn = true, locked = false))
        assertFalse(LogbookNotice.visible(shownThisVisit = true, dismissed = false, syncOn = false, locked = false))
        assertFalse(LogbookNotice.visible(shownThisVisit = true, dismissed = false, syncOn = true, locked = true))
        assertFalse(LogbookNotice.visible(shownThisVisit = false, dismissed = false, syncOn = true, locked = false))
    }

    @Test fun theWordsAreTheSpecs() {
        assertEquals(
            "Entries sync to the wing backend, stored encrypted and readable only by the pilot they belong to. Turn off in Settings → Logbook sync.",
            LogbookNotice.TEXT,
        )
    }
}
