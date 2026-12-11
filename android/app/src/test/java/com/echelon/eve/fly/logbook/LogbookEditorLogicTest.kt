package com.echelon.eve.fly.logbook

import com.echelon.eve.core.logbook.Draft
import com.echelon.eve.core.logbook.EntryFields
import com.echelon.eve.core.logbook.LogbookRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class LogbookEditorLogicTest {
    private val R = LogbookEditorRules
    private val ok = EntryFields(title = "First trip", body = "We went to low-sec.", date = "2026-12-01", pilot = "Fiofka", category = "Fleet")
    private val blank = R.blank("2026-12-10", "Fiofka")
    private val loss = ok.copy(title = "Lost a Heron in Tama", category = "Lesson learned")

    @Test fun limitsClipLikeTheWebsitesMaxlength() {
        assertEquals(160, R.clipTitle("x".repeat(200)).length)
        assertEquals(20_000, R.clipNotes("x".repeat(25_000)).length)
        assertEquals("short", R.clipTitle("short"))
    }

    @Test fun counterShowsNearTheLimitOnly() {
        assertNull(R.counter("x".repeat(17_999), R.NOTES_MAX))
        assertEquals("18,000 / 20,000", R.counter("x".repeat(18_000), R.NOTES_MAX))
        assertEquals("20,000 / 20,000", R.counter("x".repeat(20_000), R.NOTES_MAX))
        assertNull(R.counter("x".repeat(143), R.TITLE_MAX))
        assertEquals("144 / 160", R.counter("x".repeat(144), R.TITLE_MAX))
    }

    @Test fun everyRuleMessageBelongsToItsField() {
        assertEquals(EditorField.Title, R.fieldOf(LogbookRules.problem(ok.copy(title = " "))))
        assertEquals(EditorField.Title, R.fieldOf(LogbookRules.problem(ok.copy(title = "x".repeat(161)))))
        assertEquals(EditorField.Notes, R.fieldOf(LogbookRules.problem(ok.copy(body = ""))))
        assertEquals(EditorField.Notes, R.fieldOf(LogbookRules.problem(ok.copy(body = "x".repeat(20_001)))))
        assertEquals(EditorField.Date, R.fieldOf(LogbookRules.problem(ok.copy(date = "12/01/2026"))))
        assertEquals(EditorField.Pilot, R.fieldOf(LogbookRules.problem(ok.copy(pilot = ""))))
        assertEquals(EditorField.Focus, R.fieldOf(LogbookRules.problem(ok.copy(category = "x".repeat(41)))))
    }

    @Test fun otherMessagesGoAboveTheButtons() {
        assertNull(R.fieldOf("This entry no longer exists. Save it as a new entry instead."))
        assertNull(R.fieldOf("Invalid journal entry."))
        assertNull(R.fieldOf(null))
    }

    @Test fun pilotOptionsFollowTheWebsite() {
        assertEquals(listOf("Both pilots", "Fiofka", "Decxus", "Old alt"), R.pilotOptions(listOf("Fiofka", "Decxus"), listOf("Fiofka", "Old alt", ""), "Decxus"))
        assertEquals(listOf("Both pilots", "Fiofka", "Decxus", "Someone"), R.pilotOptions(listOf("Fiofka", "Decxus"), emptyList(), "Someone"))
    }

    @Test fun focusOptionsKeepAnUnknownFocus() {
        assertEquals(LogbookRules.CATEGORIES, R.focusOptions("Fleet"))
        assertEquals(LogbookRules.CATEGORIES + "Exploration", R.focusOptions("Exploration"))
    }

    @Test fun blankFormIsTodayAndTheFlyingPilot() {
        assertEquals(EntryFields(date = "2026-12-10", pilot = "Fiofka"), blank)
        assertEquals(LogbookRules.BOTH, R.blank("2026-12-10", null).pilot)
        assertEquals("Adventure", blank.category)
    }

    @Test fun todayIsTheDevicesDay() {
        val late = Instant.parse("2026-12-10T23:30:00Z")
        assertEquals("2026-12-10", R.today(ZoneId.of("America/Sao_Paulo"), late))
        assertEquals("2026-12-11", R.today(ZoneId.of("Asia/Tokyo"), late))
    }

    @Test fun pickerDaysRoundTrip() {
        val ms = R.pickerMillis("2026-02-28")!!
        assertEquals("2026-02-28", R.pickedDate(ms))
        assertNull(R.pickerMillis(""))
    }

    @Test fun newEntryRestoresItsDraft() {
        val s = R.start(EditorMode.New, Draft(ok), setOf("a"), null, null, blank)
        assertEquals(EditorStart.Fill(ok, recovered = true), s)
    }

    @Test fun newEntryWithoutTextStartsBlank() {
        assertEquals(EditorStart.Fill(blank), R.start(EditorMode.New, null, emptySet(), null, null, blank))
        assertEquals(EditorStart.Fill(blank), R.start(EditorMode.New, Draft(blank.copy(title = "  ")), emptySet(), null, null, blank))
    }

    @Test fun newEntryAsksBeforeReplacingAnEditsDraft() {
        val s = R.start(EditorMode.New, Draft(ok, editingId = "a"), setOf("a"), null, null, blank)
        assertEquals(EditorStart.AskReplace(R.REPLACE_WITH_NEW, blank), s)
    }

    @Test fun aDraftOfADeletedEntryComesBackAsNew() {
        val s = R.start(EditorMode.New, Draft(ok, editingId = "gone"), setOf("a"), null, null, blank)
        assertEquals(EditorStart.Fill(ok, recovered = true), s)
    }

    @Test fun editRestoresItsOwnDraft() {
        val entry = ok.copy(body = "Saved text")
        assertEquals(EditorStart.Fill(ok, recovered = true), R.start(EditorMode.Edit("a"), Draft(ok, "a"), setOf("a"), entry, null, blank))
        assertEquals(EditorStart.Fill(entry), R.start(EditorMode.Edit("a"), Draft(entry, "a"), setOf("a"), entry, null, blank))
        assertEquals(EditorStart.Fill(entry), R.start(EditorMode.Edit("a"), null, setOf("a"), entry, null, blank))
    }

    @Test fun editAsksBeforeReplacingAnotherDraft() {
        val entry = ok.copy(body = "Saved text")
        assertEquals(EditorStart.AskReplace(R.REPLACE_WITH_ENTRY, entry), R.start(EditorMode.Edit("a"), Draft(ok, null), setOf("a"), entry, null, blank))
        assertEquals(EditorStart.AskReplace(R.REPLACE_WITH_ENTRY, entry), R.start(EditorMode.Edit("a"), Draft(ok, "b"), setOf("a", "b"), entry, null, blank))
    }

    @Test fun editOfAMissingEntry() {
        assertTrue(R.start(EditorMode.Edit("a"), null, emptySet(), null, null, blank) is EditorStart.Missing)
    }

    @Test fun lossFillsTheFormWithTheCursorInTheNotes() {
        assertEquals(EditorStart.Fill(loss, focusNotes = true), R.start(EditorMode.FromLoss(7), null, emptySet(), null, loss, blank))
        assertEquals(EditorStart.Fill(loss, focusNotes = true), R.start(EditorMode.FromLoss(7), Draft(blank), emptySet(), null, loss, blank))
    }

    @Test fun lossAsksBeforeReplacingADraftWithText() {
        assertEquals(EditorStart.AskReplace(R.REPLACE_WITH_LOSS, loss, focusNotes = true), R.start(EditorMode.FromLoss(7), Draft(ok), emptySet(), null, loss, blank))
        assertEquals(EditorStart.AskReplace(R.REPLACE_WITH_LOSS, loss, focusNotes = true), R.start(EditorMode.FromLoss(7), Draft(blank.copy(body = "notes"), "a"), setOf("a"), null, loss, blank))
    }

    @Test fun lossThatIsntHere() {
        val s = R.start(EditorMode.FromLoss(7), Draft(ok), emptySet(), null, null, blank)
        assertEquals(EditorStart.Missing("Loss not found", R.LOSS_MISSING), s)
    }

    @Test fun modeFromTheRoute() {
        assertEquals(EditorMode.Edit("a"), EditorMode.of("a", null))
        assertEquals(EditorMode.FromLoss(5), EditorMode.of(null, 5))
        assertEquals(EditorMode.New, EditorMode.of(null, null))
        assertEquals("a", EditorMode.Edit("a").editingId)
        assertNull(EditorMode.FromLoss(5).editingId)
    }

    @Test fun backAsksOnlyForUnsavedText() {
        assertFalse(R.unsaved(blank, null))
        assertTrue(R.unsaved(blank.copy(title = "A"), null))
        assertFalse(R.unsaved(ok, ok))
        assertTrue(R.unsaved(ok.copy(body = "more"), ok))
        assertFalse(R.unsaved(ok.copy(title = "", body = ""), ok))
    }

    @Test fun aLossEditorShownAgainRecoversItsDraftInsteadOfAskingToReplaceIt() {
        val edited = loss.copy(body = loss.body + " We should have aligned out sooner.")
        assertEquals(EditorMode.New, EditorMode.FromLoss(7).resumed(started = true))
        assertEquals(EditorMode.FromLoss(7), EditorMode.FromLoss(7).resumed(started = false))
        val again = R.start(EditorMode.FromLoss(7).resumed(started = true), Draft(edited), emptySet(), null, loss, blank)
        assertEquals(EditorStart.Fill(edited, recovered = true), again)
        // Before the form was filled (the question was still open), it asks again.
        assertEquals(EditorStart.AskReplace(R.REPLACE_WITH_LOSS, loss, focusNotes = true),
            R.start(EditorMode.FromLoss(7).resumed(started = false), Draft(ok), emptySet(), null, loss, blank))
    }

    @Test fun newAndEditAreTheSameWhenShownAgain() {
        assertEquals(EditorMode.New, EditorMode.New.resumed(true))
        assertEquals(EditorMode.Edit("a"), EditorMode.Edit("a").resumed(true))
    }

    @Test fun saveAsNewIsOfferedOnlyForAnEditWhoseEntryIsGone() {
        assertTrue(R.offerSaveAsNew(EditorMode.Edit("a"), loaded = true, entryIds = setOf("b")))
        assertFalse(R.offerSaveAsNew(EditorMode.Edit("a"), loaded = true, entryIds = setOf("a", "b")))
        assertFalse("not before the journal is read", R.offerSaveAsNew(EditorMode.Edit("a"), loaded = false, entryIds = emptySet()))
        assertFalse(R.offerSaveAsNew(EditorMode.New, loaded = true, entryIds = emptySet()))
        assertFalse(R.offerSaveAsNew(EditorMode.FromLoss(7), loaded = true, entryIds = emptySet()))
    }
}
