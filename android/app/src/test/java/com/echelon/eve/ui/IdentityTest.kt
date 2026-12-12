package com.echelon.eve.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.echelon.eve.fly.contacts.StandingPalette
import com.echelon.eve.ui.motion.StaggerClock
import com.echelon.eve.ui.theme.Durations
import com.echelon.eve.ui.theme.EchelonColors
import com.echelon.eve.ui.theme.PilotColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The Hull palette's promises: WCAG AA text on every surface, AA labels on every filled state, and pilots that never look alike. */
class ColorContrastTest {
    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance().toDouble(), b.luminance().toDouble()).sortedDescending()
        return (hi + .05) / (lo + .05)
    }

    @Test fun textIsAaOnEverySurface() {
        for (palette in listOf(EchelonColors.Space, EchelonColors.Oled)) {
            val grounds = listOf(palette.bg, palette.surface1, palette.surface2, palette.surface3)
            val texts = mapOf("text" to palette.text, "textMuted" to palette.textMuted, "textFaint" to palette.textFaint, "accent" to palette.accent,
                "accentStrong" to palette.accentStrong, "ok" to palette.ok, "warn" to palette.warn, "danger" to palette.danger, "info" to palette.info,
                "Fiofka" to PilotColors.Fiofka.color, "Decxus" to PilotColors.Decxus.color)
            for (g in grounds) for ((name, t) in texts) assertTrue("$name on $g is ${contrast(t, g)}", contrast(t, g) >= 4.5)
        }
    }

    @Test fun primaryButtonLabelIsAa() = assertTrue(contrast(EchelonColors.Space.textOnAccent, EchelonColors.Space.accent) >= 4.5)

    @Test fun labelsOnFilledStatesAreAa() {
        val c = EchelonColors.Space
        for ((name, fill) in mapOf("accent" to c.accent, "ok" to c.ok, "warn" to c.warn, "danger" to c.danger))
            assertTrue("textOnAccent on $name is ${contrast(c.textOnAccent, fill)}", contrast(c.textOnAccent, fill) >= 4.5)
    }

    @Test fun standingBadgesAreAaOnEveryCardSurface() {
        for (palette in listOf(EchelonColors.Space, EchelonColors.Oled)) {
            // Excellent: dark text on a solid fill
            assertTrue("Excellent label is ${contrast(palette.textOnAccent, StandingPalette.Excellent)}", contrast(palette.textOnAccent, StandingPalette.Excellent) >= 4.5)
            // Good and Bad: the band's colour over its own wash, on each card surface
            for (g in listOf(palette.surface1, palette.surface2, palette.surface3)) for ((name, t) in mapOf("Good" to palette.info, "Bad" to palette.danger)) {
                val wash = t.copy(alpha = StandingPalette.TINT_ALPHA).compositeOver(g)
                assertTrue("$name on $g is ${contrast(t, wash)}", contrast(t, wash) >= 4.5)
            }
        }
        // Excellent still outshines Good: its fill is brighter than Good's wash on any surface
        assertTrue(StandingPalette.Excellent.luminance() > EchelonColors.Space.info.copy(alpha = StandingPalette.TINT_ALPHA).compositeOver(EchelonColors.Space.surface3).luminance())
    }

    @Test fun pilotsAreFarApartInHue() {
        val fio = hsv(PilotColors.Fiofka.color); val dec = hsv(PilotColors.Decxus.color)
        fun gap(a: Float, b: Float) = abs(a - b).let { if (it > 180) 360 - it else it }
        assertTrue(gap(fio, dec) > 90)
    }

    /** The selected accent is a near-neutral steel, so it can never be read as a pilot's colour or as a state. */
    @Test fun selectedAccentHasNoPilotHue() {
        val c = EchelonColors.Space.accent
        val max = maxOf(c.red, c.green, c.blue); val min = minOf(c.red, c.green, c.blue)
        assertTrue("accent saturation ${(max - min) / max}", (max - min) / max < .1f)
    }

    private fun hsv(c: Color): Float {
        val r = c.red; val g = c.green; val b = c.blue
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
        if (d == 0f) return 0f
        val h = when (max) { r -> ((g - b) / d) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 } * 60
        return if (h < 0) h + 360 else h
    }
}

class StaggerClockTest {
    @Test fun delaysStepThenCap() {
        assertEquals(0L, StaggerClock.delayOf(0))
        assertEquals(3L * Durations.stagger, StaggerClock.delayOf(3))
        assertEquals(StaggerClock.MAX_SLOTS.toLong() * Durations.stagger, StaggerClock.delayOf(50))
        assertEquals(0L, StaggerClock.delayOf(-2))
    }

    @Test fun theLastSlotStillStartsWellUnderHalfASecond() = assertTrue(StaggerClock.delayOf(Int.MAX_VALUE) < 500)
}
