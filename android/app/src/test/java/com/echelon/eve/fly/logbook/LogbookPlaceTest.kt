package com.echelon.eve.fly.logbook

import org.junit.Assert.assertEquals
import org.junit.Test

class LogbookPlaceTest {
    @Test fun everyPlaceRoundTrips() {
        for (p in listOf(LogbookPlace.List, LogbookPlace.Read("e-1"), LogbookPlace.Edit("e-1"), LogbookPlace.New(), LogbookPlace.New(123456789L)))
            assertEquals(p, LogbookPlace.parse(LogbookPlace.arg(p)))
    }

    @Test fun argumentsFromRoutes() {
        assertEquals(LogbookPlace.New(42L), LogbookPlace.parse("new?loss=42"))
        assertEquals(LogbookPlace.New(), LogbookPlace.parse("new?loss=x"))
        assertEquals(LogbookPlace.List, LogbookPlace.parse(" "))
    }
}
