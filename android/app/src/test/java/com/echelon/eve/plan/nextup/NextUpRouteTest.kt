package com.echelon.eve.plan.nextup

import com.echelon.eve.core.nextup.NextUpOpen
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.FeatureRegistry
import com.echelon.eve.nav.ScreenContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Where Next up sits (the Plan hub's first block) and where its rows go. */
class NextUpRouteTest {
    private val opened = mutableListOf<Triple<Destination, String, String?>>()
    private val ctx = ScreenContext(null, null, { d, k, a -> opened += Triple(d, k, a) }, {})

    @Test fun aRowOpensItsScreen() {
        nextUpOpen(ctx, NextUpOpen("Fly", "jobs"))
        nextUpOpen(ctx, NextUpOpen("Plan", "haul", "Jita"))
        assertEquals(listOf(Triple(Destination.Fly, "jobs", null), Triple(Destination.Plan, "haul", "Jita")), opened)
    }

    @Test fun anUnknownDestinationOpensNothing() {
        nextUpOpen(ctx, NextUpOpen("Logbook", "home"))
        assertEquals(emptyList<Any>(), opened)
    }

    @Test fun theCardLeadsThePlanHub() {
        val registry = FeatureRegistry()
        val first = registry.entries(Destination.Plan).first()
        assertEquals("nextup", first.key)
        assertNotNull(first.card)
        assertNull(registry.home(Destination.Plan))
    }
}
