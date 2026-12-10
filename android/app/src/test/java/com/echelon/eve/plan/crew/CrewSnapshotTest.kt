package com.echelon.eve.plan.crew

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing
import org.junit.Rule
import org.junit.Test

/**
 * The Crew screen on crew.plan's fixture answers (plan-fixture.json): both pilots sharing, a wingmate who doesn't
 * share, no pilot yet, loading, and one activity's sheet (drawn on its own: Paparazzi doesn't render the modal).
 */
class CrewSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi(tall = true)

    private val names = mapOf(605L to "Heron", 649L to "Tayra", 32880L to "Venture", 34L to "Tritanium", 35L to "Pyerite", 5008L to "Nanite Repair Paste")
    private fun ui(i: Int) = CrewUi(plan = CrewLogicTest.answers[i], names = names, me = "Fiofka", status = "Readiness from live market data, 12 min old")

    @Test fun bothPilots() = paparazzi.echelon { CrewScreen(ui(0), CrewActions(), scroll = false) }

    @Test fun wingmateNotSharing() = paparazzi.echelon { CrewScreen(ui(1), CrewActions(), scroll = false) }

    @Test fun allHoldings() = paparazzi.echelon { CrewScreen(ui(0).copy(showAll = true), CrewActions(), scroll = false) }

    @Test fun noPilotYet() = paparazzi.echelon { CrewScreen(CrewUi(plan = CrewPlan()), CrewActions(), scroll = false) }

    @Test fun loading() = paparazzi.echelon { CrewScreen(CrewUi(loading = true), CrewActions(), scroll = false) }

    @Test fun activitySheet() = paparazzi.echelon {
        val plan = CrewLogicTest.answers[0]
        Box(Modifier.background(Echelon.colors.surface1).padding(Spacing.gutter)) {
            ActivitySheet(plan.activities.first { it.key == "mining" }, plan, {})
        }
    }
}
