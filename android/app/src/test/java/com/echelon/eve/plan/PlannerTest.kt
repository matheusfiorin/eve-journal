package com.echelon.eve.plan

import com.echelon.eve.plan.explore.bandsLabel
import org.junit.Assert.assertEquals
import org.junit.Test

/** The ParamBar's pill texts. */
class PlannerTest {
    @Test fun aStartPillNamesTheStartOrSaysElsewhere() {
        val starts = listOf(30000144L to "Perimeter · here", 30000142L to "Jita")
        assertEquals("Perimeter · here", startLabel(starts, 30000144))
        assertEquals("Jita", startLabel(starts, 30000142))
        assertEquals("Elsewhere", startLabel(starts, 30002187))
    }

    @Test fun theSpacePillListsTheBandsInTheirUsualOrder() {
        assertEquals("High-sec", bandsLabel(setOf("hi")))
        assertEquals("High-sec + low-sec + null-sec", bandsLabel(setOf("null", "hi", "low")))
        assertEquals("Low-sec", bandsLabel(setOf("low")))
        assertEquals("No space", bandsLabel(emptySet()))
    }
}
