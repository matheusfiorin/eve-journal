package com.echelon.eve.fly.logbook

import com.echelon.eve.core.logbook.EntryFields
import com.echelon.eve.core.logbook.LogbookRules
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.killmails.KillRole
import com.echelon.eve.fly.killmails.KillmailRef
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import org.junit.Rule
import org.junit.Test

/** Fixed data for the editor's goldens. */
object LogbookEditorFixtures {
    val pilots = LogbookEditorRules.pilotOptions(Pilot.entries.map { it.displayName }, listOf("Fiofka", "Old alt"), "Fiofka")
    val empty = LogbookEditorUi(fields = LogbookEditorRules.blank("2026-12-10", "Fiofka"), pilots = pilots)
    val filled = empty.copy(
        editing = true,
        fields = EntryFields(
            title = "Our first trip into low-sec",
            body = "Undocked from Jita in the Heron, scanned down two relic sites in Tama and warped out when a Catalyst landed on grid.\n\nNext time: bookmark a safe spot before the first site.",
            date = "2026-12-08", pilot = "Fiofka", category = "Adventure",
        ),
    )
    val error = empty.copy(fields = empty.fields.copy(body = "Lost track of the gate camp."), error = LogbookRules.problem(empty.fields.copy(body = "x")))
    val aboveButtons = filled.copy(error = "This entry no longer exists. Save it as a new entry instead.")
    private val loss = LossItem(
        KillmailRef(id = 129_000_001L, hash = "h", time = "2026-12-05T21:30:00Z", role = KillRole.Loss, shipTypeId = 605, systemId = 30002813, attackers = 3, finalCorpId = 98000001),
        Pilot.Fiofka, ship = "Heron", system = "Tama", finalBlowCorp = "Snuffed Out",
    )
    val fromLoss = empty.copy(fields = loss.entryFields(), focusNotes = true)
    val recovered = filled.copy(editing = false, note = LogbookEditorRules.RECOVERED)
    val nearLimit = filled.copy(fields = filled.fields.copy(body = "Long notes. ".repeat(1_550)))
}

class LogbookEditorSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi()

    @Test fun editorEmpty() = paparazzi.echelon { LogbookEditorScreen(LogbookEditorFixtures.empty) }
    @Test fun editorFilled() = paparazzi.echelon { LogbookEditorScreen(LogbookEditorFixtures.filled) }
    @Test fun editorError() = paparazzi.echelon { LogbookEditorScreen(LogbookEditorFixtures.error) }
    @Test fun editorErrorAboveButtons() = paparazzi.echelon { LogbookEditorScreen(LogbookEditorFixtures.aboveButtons) }
    @Test fun editorFromLoss() = paparazzi.echelon { LogbookEditorScreen(LogbookEditorFixtures.fromLoss) }
    @Test fun editorRecoveredDraft() = paparazzi.echelon { LogbookEditorScreen(LogbookEditorFixtures.recovered) }
    @Test fun editorNearTheLimit() = paparazzi.echelon { LogbookEditorScreen(LogbookEditorFixtures.nearLimit) }
    @Test fun editorLossMissing() = paparazzi.echelon {
        LogbookEditorScreen(LogbookEditorUi(phase = EditorPhase.Missing("Loss not found", LogbookEditorRules.LOSS_MISSING)))
    }
}
