package com.echelon.eve.plan.planets

import com.echelon.eve.plan.planets.PlanetsFixtures.NOW
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import com.echelon.eve.ui.theme.PilotColors
import org.junit.Rule
import org.junit.Test

class PlanetsSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi(tall = true)

    @Test fun colonies() = paparazzi.echelon(pilot = PilotColors.Decxus) {
        PlanetsScreen(PlanetsUi(PlanetsFixtures.data), PlanetsFixtures.names, PlanetsActions(), scroll = false, now = NOW)
    }

    @Test fun deepLinkedAndFiltered() = paparazzi.echelon(pilot = PilotColors.Decxus) {
        PlanetsScreen(PlanetsUi(PlanetsFixtures.data, query = "jita", focus = PlanetsFixtures.barren.id), PlanetsFixtures.names, PlanetsActions(), scroll = false, now = NOW)
    }

    @Test fun notes() = paparazzi.echelon {
        PlanetsScreen(PlanetsUi(PlanetsFixtures.notes), PlanetsFixtures.names, PlanetsActions(), scroll = false, now = NOW)
    }

    @Test fun failed() = paparazzi.echelon {
        PlanetsScreen(PlanetsUi(problem = "The planner did not start."), PlanetsFixtures.names, PlanetsActions(), scroll = false, now = NOW)
    }
}
