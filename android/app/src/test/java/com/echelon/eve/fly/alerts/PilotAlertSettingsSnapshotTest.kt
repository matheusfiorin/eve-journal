package com.echelon.eve.fly.alerts

import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import org.junit.Rule
import org.junit.Test

/** Settings › Pilot alerts: mail and calendar, then the colony extractor switches (Expired on, ending soon off by default). */
class PilotAlertSettingsSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi()

    @Test fun switches() = paparazzi.echelon {
        PilotAlertSettingsCard(
            InboxAlertKind.entries.associateWith { true }, { _, _ -> },
            ExtractorAlertKind.entries.associateWith { it.onByDefault }, { _, _ -> },
        )
    }
}
