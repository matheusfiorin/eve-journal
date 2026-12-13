package com.echelon.eve.fly.logbook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogbookTrailTest {
    @Test fun aScreenTheListOpenedKnowsTheListIsUnderIt() {
        val t = LogbookTrail()
        t.leavingList("abc")
        assertTrue(t.take("abc"))
        assertFalse("read once", t.take("abc"))
    }

    @Test fun aScreenOpenedFromElsewhereHasNoListUnderIt() {
        val t = LogbookTrail()
        assertFalse("a killmail's Add to journal", t.take("new?loss=5"))
        t.leavingList("new")
        assertFalse("another screen than the one the list opened", t.take("new?loss=5"))
        assertFalse("and the mark doesn't linger", t.take("new"))
    }

    @Test fun theListIsPassedOnThroughTheEditor() {
        val t = LogbookTrail()
        t.leavingList("new?loss=5")
        val editorFromList = t.take("new?loss=5")
        assertTrue(editorFromList)
        // The editor saves and opens the entry in its place, telling it the list is still under it.
        if (editorFromList) t.leavingList("e1")
        assertTrue(t.take("e1"))
    }
}
