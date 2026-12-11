package com.echelon.eve.fly.cockpit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Spacing
import org.junit.Rule
import org.junit.Test

/** The Cockpit's Next up line on its own: with a figure and its note, a long title, and a row with no figure. */
class NextUpLineSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi()

    @Test fun lines() = paparazzi.echelon {
        Column(Modifier.padding(Spacing.gutter), verticalArrangement = Arrangement.spacedBy(Layout.blockGap)) {
            NextUpLine(NextUpLineFixtures.jobs, {}, {})
            NextUpLine(NextUpLineFixtures.industry, {}, {})
            NextUpLine(NextUpLineFixtures.goal, {}, {})
        }
    }

    @Test fun withoutFigure() = paparazzi.echelon {
        Column(Modifier.padding(Spacing.gutter)) { NextUpLine(NextUpLineFixtures.training, {}, {}) }
    }
}
