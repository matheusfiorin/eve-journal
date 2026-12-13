package com.echelon.eve.fly.widgets

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The widgets' disk cache: what a process the launcher starts draws before ESI or the image server answer. */
class WidgetStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun namesOutliveTheProcess() {
        val dir = File(tmp.root, "widgets")
        assertTrue(WidgetStore(dir).remember(mapOf(3392L to "Mechanics", 32880L to "Venture")))
        // A new process (a new store on the same folder) reads them back.
        assertEquals(mapOf(3392L to "Mechanics", 32880L to "Venture"), WidgetStore(dir).names())
    }

    @Test fun onlyNewNamesWrite() {
        val store = WidgetStore(tmp.root)
        assertTrue(store.remember(mapOf(3392L to "Mechanics")))
        assertFalse(store.remember(mapOf(3392L to "Mechanics")))
        assertFalse(store.remember(mapOf(3393L to " ")))
        assertFalse(store.remember(emptyMap()))
    }

    @Test fun aMissingOrBrokenFileIsNoNames() {
        assertEquals(emptyMap<Long, String>(), WidgetStore(File(tmp.root, "none")).names())
        File(tmp.root, "names.json").writeText("not json")
        assertEquals(emptyMap<Long, String>(), WidgetStore(tmp.root).names())
    }

    @Test fun keepsTheNewestNamesWhenFull() {
        val store = WidgetStore(tmp.root)
        store.remember((1L..WidgetStore.MAX_NAMES).associateWith { "Type $it" })
        store.remember(mapOf(9_999L to "Newest"))
        val names = WidgetStore(tmp.root).names()
        assertEquals(WidgetStore.MAX_NAMES, names.size)
        assertNull(names[1L]); assertEquals("Newest", names[9_999L])
    }

    @Test fun portraitsRoundTrip() {
        val store = WidgetStore(tmp.root)
        assertNull(store.portrait(2112625428L))
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)
        store.savePortrait(2112625428L, jpeg)
        assertArrayEquals(jpeg, WidgetStore(tmp.root).portrait(2112625428L))
        store.savePortrait(2112625428L, ByteArray(0))
        assertArrayEquals(jpeg, store.portrait(2112625428L))
    }
}
