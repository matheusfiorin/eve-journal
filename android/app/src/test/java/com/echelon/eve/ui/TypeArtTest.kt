package com.echelon.eve.ui

import androidx.compose.ui.unit.dp
import com.echelon.eve.ui.components.EveImages
import com.echelon.eve.ui.components.TypeArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which picture of a type the image server is asked for: blueprints have `bp`/`bpc`, never `icon`. */
class TypeArtTest {
    private fun assertPath(expected: String, url: String) = assertTrue("$url should end with $expected", url.endsWith(expected))

    @Test fun `a normal item asks for its icon`() {
        assertPath("/types/34/icon?size=64", EveImages.typeIcon(34, 32.dp))
        assertPath("/types/34/icon?size=64", EveImages.typeIcon(34, 32.dp, TypeArt.guess("Tritanium")))
    }

    @Test fun `a blueprint original asks for bp and a copy for bpc`() {
        assertPath("/types/1137/bp?size=64", EveImages.typeIcon(1137, 40.dp, TypeArt.Original))
        assertPath("/types/1137/bpc?size=64", EveImages.typeIcon(1137, 40.dp, TypeArt.Copy))
        assertPath("/types/1137/bp?size=32", EveImages.typeIcon(1137, 16.dp, TypeArt.Original))
    }

    @Test fun `blueprint pictures stay within the icon sizes`() {
        assertPath("/types/1137/bp?size=64", EveImages.typeIcon(1137, 64.dp, TypeArt.Original))
    }

    @Test fun `the category decides when a screen knows it`() {
        assertEquals(TypeArt.Original, TypeArt.ofCategory(9))
        assertEquals(TypeArt.Copy, TypeArt.ofCategory(9, copy = true))
        assertEquals(TypeArt.Relic, TypeArt.ofCategory(34))
        assertEquals(TypeArt.Icon, TypeArt.ofCategory(6))
        assertEquals(TypeArt.Icon, TypeArt.ofCategory(null))
    }

    @Test fun `the name is the fallback signal`() {
        assertEquals(TypeArt.Original, TypeArt.guess("Scourge Heavy Missile Blueprint"))
        assertEquals(TypeArt.Copy, TypeArt.guess("Scourge Heavy Missile Blueprint", copy = true))
        assertEquals(TypeArt.Original, TypeArt.guess("Carbon Fiber Reaction Formula"))
        assertEquals(TypeArt.Icon, TypeArt.guess("Scourge Heavy Missile"))
        assertEquals(TypeArt.Icon, TypeArt.guess("Blueprint Library"))
        assertEquals(TypeArt.Icon, TypeArt.guess(null))
    }

    @Test fun `a failed picture falls back to the other kind`() {
        val icon = EveImages.typeIcons(1137, 32.dp, TypeArt.Icon)
        assertPath("/types/1137/icon?size=64", icon[0])
        assertPath("/types/1137/bp?size=64", icon[1])
        val copy = EveImages.typeIcons(1137, 32.dp, TypeArt.Copy)
        assertPath("/types/1137/bpc?size=64", copy[0])
        assertPath("/types/1137/bp?size=64", copy[1])
        assertPath("/types/1137/icon?size=64", EveImages.typeIcons(1137, 32.dp, TypeArt.Original)[1])
        assertPath("/types/1137/icon?size=64", EveImages.typeIcons(1137, 32.dp, TypeArt.Relic)[1])
    }
}
