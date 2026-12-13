package com.echelon.eve.ui

import com.echelon.eve.ui.components.typeGlyphInitial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The letter a type tile falls back to while its picture is missing: a real name's initial, never a placeholder's. */
class TypeGlyphTest {
    @Test fun `a known name shows its initial`() {
        assertEquals('T', typeGlyphInitial("Tritanium"))
        assertEquals('S', typeGlyphInitial("  scourge Heavy Missile Blueprint"))
    }

    @Test fun `an unknown name shows the cube`() {
        assertNull(typeGlyphInitial(null))
        assertNull(typeGlyphInitial(""))
    }

    @Test fun `the unresolved Type N placeholder shows the cube, not T`() {
        assertNull(typeGlyphInitial("Type 35832"))
        assertEquals('T', typeGlyphInitial("Type 3 Construction Component"))
    }

    @Test fun `a name that starts with a figure shows the cube`() {
        assertNull(typeGlyphInitial("150mm Light AutoCannon II"))
    }
}
