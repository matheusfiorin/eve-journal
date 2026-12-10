package com.echelon.eve.fly.profile

import com.echelon.eve.core.data.PilotRole
import com.echelon.eve.core.data.PilotTitle
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import org.junit.Rule
import org.junit.Test

/** The Pilot profile header with the website's title under the name. No birthday, so the age never drifts the golden. */
class ProfileSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi(tall = true)

    private val info = CharacterPublicInfo(
        name = "Fiofka", raceId = 1, bloodlineId = 1, gender = "female", corporationId = 98000001,
        securityStatus = 1.25, title = "Director of Gas",
    )
    private val ui = ProfileUi(
        pilot = Pilot.Fiofka, info = info,
        attributes = CharacterAttributes(charisma = 19, intelligence = 23, memory = 21, perception = 20, willpower = 20),
        pilotTitle = PilotTitle.Known("Veteran Industrialist", listOf(PilotRole("industry", "Industrialist", 9_000_000, 0.6))),
        totalSp = 21_400_000, unallocatedSp = 120_000,
    )

    @Test fun profileWithTitle() = paparazzi.echelon { ProfileScreen(Pilot.Fiofka, ui, mapOf(98000001L to "Echelon Industries"), scroll = false) }
}
