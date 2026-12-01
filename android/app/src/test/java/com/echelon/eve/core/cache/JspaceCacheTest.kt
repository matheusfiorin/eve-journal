package com.echelon.eve.core.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JspaceCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun keepsOnlyTheNewestJspaceVersionAndNeverTouchesTheUniverseFiles() {
        val dir = tmp.newFolder("shared")
        val universe = UniverseCache(dir); val jspace = JspaceCache(dir)
        universe.put("u1", "{\"u\":1}")
        jspace.put("j1", "{\"j\":1}")
        jspace.put("j2", "{\"j\":2}")
        assertNull(jspace.get("j1"))
        assertEquals("{\"j\":2}", jspace.get("j2"))
        assertEquals(listOf("j2"), jspace.versions())
        // Each cache deletes only its own prefix: a new universe version leaves the J-space file alone.
        universe.put("u2", "{\"u\":2}")
        assertEquals("{\"j\":2}", jspace.get("j2"))
        assertEquals(listOf("u2"), universe.versions())
    }
}
