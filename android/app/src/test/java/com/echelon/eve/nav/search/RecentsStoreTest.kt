package com.echelon.eve.nav.search

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

// DataStoreRecentsStore needs a Context, and no test here runs DataStore (there is no Robolectric), so it is covered
// through RecentsText, the part of it that is not Android.
class RecentsStoreTest {
    @Test fun rememberPutsTheIdFirstWithoutRepeats() = runTest {
        val store = MemoryRecentsStore(listOf("a", "b"))
        store.remember("b")
        assertEquals(listOf("b", "a"), store.recents.first())
        store.remember("c")
        assertEquals(listOf("c", "b", "a"), store.recents.first())
    }

    @Test fun keepsAtMostFive() = runTest {
        val store = MemoryRecentsStore()
        (1..7).forEach { store.remember("id$it") }
        assertEquals(listOf("id7", "id6", "id5", "id4", "id3"), store.recents.first())
    }

    @Test fun theInitialListIsCleanedLikeAStoredOne() = runTest {
        assertEquals(listOf("a", "b", "c", "d", "e"), MemoryRecentsStore(listOf("a", "a", "b", "c", "d", "e", "f")).recents.first())
    }

    @Test fun aBlankIdOrOneWithANewLineIsNotKept() = runTest {
        val store = MemoryRecentsStore(listOf("a"))
        store.remember("")
        store.remember(" ")
        store.remember("b\nc")
        assertEquals(listOf("a"), store.recents.first())
    }

    @Test fun clearEmptiesTheList() = runTest {
        val store = MemoryRecentsStore(listOf("a"))
        store.clear()
        assertEquals(emptyList<String>(), store.recents.first())
    }

    @Test fun theStoredTextRoundTrips() {
        val ids = listOf("system:30000142", "screen:Plan/mine", "action:refresh")
        assertEquals(ids, RecentsText.decode(RecentsText.encode(ids)))
    }

    @Test fun missingOrDamagedTextReadsAsAShortCleanList() {
        assertEquals(emptyList<String>(), RecentsText.decode(null))
        assertEquals(emptyList<String>(), RecentsText.decode(""))
        assertEquals(listOf("a", "b"), RecentsText.decode("a\n\n \nb\na"))
        assertEquals(5, RecentsText.decode((1..9).joinToString("\n")).size)
    }
}
