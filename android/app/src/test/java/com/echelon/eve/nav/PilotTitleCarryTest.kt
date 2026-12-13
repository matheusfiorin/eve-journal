package com.echelon.eve.nav

import com.echelon.eve.core.data.PilotTitle
import org.junit.Assert.assertEquals
import org.junit.Test

/** The title on the shell belongs to the pilot it was told for: a switch never shows the other pilot's. */
class PilotTitleCarryTest {
    private val veteran = PilotTitle.Known("Veteran Industrialist", emptyList())

    @Test fun `the same pilot keeps its title`() {
        assertEquals(veteran, titleFor("Fiofka", "Fiofka" to veteran))
    }

    @Test fun `another pilot waits for its own title`() {
        assertEquals(PilotTitle.Loading, titleFor("Decxus", "Fiofka" to veteran))
        assertEquals(PilotTitle.Loading, titleFor(null, "Fiofka" to veteran))
    }
}
