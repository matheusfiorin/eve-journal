package com.echelon.eve.fly.logbook

import com.echelon.eve.core.logbook.Entry
import com.echelon.eve.core.logbook.SyncStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Fixed Logbook data for the list's tests and goldens: today is 2026-12-10. */
internal object LogbookListFixtures {
    const val TODAY = "2026-12-10"

    fun entry(id: String, title: String, pilot: String, date: String, category: String?, body: String, updatedAt: Long = 1_795_000_000_000L) = Entry(JsonObject(buildMap {
        put("id", JsonPrimitive(id)); put("title", JsonPrimitive(title)); put("pilot", JsonPrimitive(pilot)); put("date", JsonPrimitive(date))
        put("body", JsonPrimitive(body)); if (category != null) put("category", JsonPrimitive(category)); put("updatedAt", JsonPrimitive(updatedAt))
    }))

    val first = entry("first", "First mining op", "Fiofka", "2026-11-20", "Milestone", "Two Ventures in a belt in Perimeter. We filled the ore hold twice before downtime.")
    val wormhole = entry("wh", "Wormhole discovery", "Decxus", "2026-12-08", "Adventure",
        "Found a connection to Thera from a C2. Scanned it down with Fiofka and bookmarked the exits.\nhttps://zkillboard.com/kill/123456/")
    val lesson = entry("lesson", "Lost the Heron to a gate camp", "Fiofka", "2026-12-02", "Lesson learned",
        "Lost a Heron in Tama to 3 attackers (final blow: Snuff Box).\nhttps://zkillboard.com/kill/9001/\n\nWhat happened, and what would I do differently? Check dscan before the gate.")
    val fleet = entry("fleet", "Fleet night", "Both pilots", "2026-12-08", "Fleet", "Joined a corp roam to Amamake.")
    /** Saved by an older website build with no focus: shown as an Adventure, but not matched by the Adventure filter. */
    val noFocus = entry("nofocus", "Industry plan", "Decxus", "2026-10-01", null, "Build Hobgoblins and sell them in Jita.")
    /** In saved order (not by date), as the store keeps them. */
    val entries = listOf(first, wormhole, lesson, fleet, noFocus)

    val heron = LossLine(9001, "2026-12-05", "Fiofka", "Heron", "Tama", 3, "Snuff Box")
    val venture = LossLine(9002, "2026-12-08", "Decxus", "Venture", "Amamake", 1, null)
    val losses = listOf(heron, venture)
    val pilots = listOf("Fiofka", "Decxus")
}

class LogbookListModelTest {
    private val f = LogbookListFixtures
    private fun ids(list: List<Entry>) = list.map { it.id }
    private fun keys(v: LogbookView) = v.rows.map { it.key }
    private fun view(filter: LogbookFilter = LogbookFilter(), entries: List<Entry> = f.entries, losses: List<LossLine> = f.losses, synced: Boolean = true) =
        LogbookList.view(entries, losses, filter, f.TODAY, synced, f.pilots)

    @Test fun entriesAreNewestFirstAndADayKeepsItsSavedOrder() =
        assertEquals(listOf("wh", "fleet", "lesson", "first", "nofocus"), ids(LogbookList.filterEntries(f.entries)))

    @Test fun theSearchLooksInTitlesAndNotesIgnoringCaseAndSpaces() {
        assertEquals(listOf("wh"), ids(LogbookList.filterEntries(f.entries, query = "  CONNECTION ")))
        assertEquals(listOf("first"), ids(LogbookList.filterEntries(f.entries, query = "mining op")))
        assertEquals(listOf("wh", "lesson"), ids(LogbookList.filterEntries(f.entries, query = "zkillboard")))
        assertEquals(emptyList<String>(), ids(LogbookList.filterEntries(f.entries, query = "no-match")))
    }

    @Test fun pilotAndFocusMatchExactlyAsSaved() {
        assertEquals(listOf("wh", "nofocus"), ids(LogbookList.filterEntries(f.entries, pilot = "Decxus")))
        assertEquals(listOf("fleet"), ids(LogbookList.filterEntries(f.entries, pilot = "Both pilots")))
        // model.js compares the saved focus: an entry saved with none is not an Adventure to the filter.
        assertEquals(listOf("wh"), ids(LogbookList.filterEntries(f.entries, category = "Adventure")))
        // e2e/journal.spec.js: Decxus, Adventure, "connection" finds the wormhole; Milestone finds nothing.
        assertEquals(listOf("wh"), ids(LogbookList.filterEntries(f.entries, "connection", "Decxus", "Adventure")))
        assertEquals(emptyList<String>(), ids(LogbookList.filterEntries(f.entries, "connection", "Decxus", "Milestone")))
    }

    @Test fun entriesAndLossesMergeByDateEntriesFirstOnTheSameDay() {
        val v = view()
        assertEquals(listOf("entry:wh", "entry:fleet", "loss:9002", "loss:9001", "entry:lesson", "entry:first", "entry:nofocus"), keys(v))
        assertNull(v.empty)
    }

    @Test fun theSummaryCountsEntriesTheLastDayThisMonthAndLosses() {
        assertEquals(LogbookStats(entries = 5, lastEntry = "2026-12-08", thisMonth = 3, losses = 2), view().stats)
        assertEquals(LogbookStats(0, null, 0, 0), view(entries = emptyList(), losses = emptyList()).stats)
        // The summary is the whole journal, whatever the filter shows.
        assertEquals(view().stats, view(LogbookFilter(query = "thera")).stats)
    }

    @Test fun theCountLineSaysWhatIsShown() {
        assertEquals("5 entries and 2 losses · private, synced", view().count)
        assertEquals("5 entries and 2 losses · private to this phone", view(synced = false).count)
        assertEquals("1 entry · private, synced", view(entries = listOf(f.first), losses = emptyList()).count)
        assertEquals("1 of 5 entries match", view(LogbookFilter(query = "connection"), losses = emptyList()).count)
        assertEquals("1 of 5 entries and 0 of 2 losses match", view(LogbookFilter(query = "connection")).count)
        assertEquals("5 of 5 entries match", view(LogbookFilter(show = LogbookShow.Entries)).count)
        assertEquals("2 of 2 losses match", view(LogbookFilter(show = LogbookShow.Losses)).count)
        assertEquals("1 of 1 loss match", view(LogbookFilter(show = LogbookShow.Losses, query = "heron"), losses = listOf(f.heron)).count)
    }

    @Test fun choosingAFocusHidesTheLosses() {
        val v = view(LogbookFilter(category = "Milestone"))
        assertEquals(listOf("entry:first"), keys(v))
        assertEquals("1 of 5 entries and 0 of 2 losses match", v.count)
    }

    @Test fun lossesMatchTheirTitleTheFinalBlowCorpAndThePilot() {
        assertEquals(listOf("loss:9001"), keys(view(LogbookFilter(show = LogbookShow.Losses, query = "snuff box"))))
        assertEquals(listOf("loss:9002"), keys(view(LogbookFilter(show = LogbookShow.Losses, query = "AMAMAKE"))))
        assertEquals(listOf("loss:9001", "entry:lesson", "entry:first"), keys(view(LogbookFilter(pilot = "Fiofka"))))
    }

    @Test fun showChoosesEntriesOrLosses() {
        assertEquals(listOf("entry:wh", "entry:fleet", "entry:lesson", "entry:first", "entry:nofocus"), keys(view(LogbookFilter(show = LogbookShow.Entries))))
        assertEquals(listOf("loss:9002", "loss:9001"), keys(view(LogbookFilter(show = LogbookShow.Losses))))
    }

    @Test fun anEmptyListSaysWhy() {
        assertEquals(LogbookEmpty(LogbookList.EMPTY_TITLE, LogbookList.EMPTY_TEXT), view(entries = emptyList(), losses = emptyList()).empty)
        assertEquals("Every capsuleer starts somewhere.", LogbookList.EMPTY_TITLE)
        assertEquals("Write your first entry: what you flew, where you went, what you learned.", LogbookList.EMPTY_TEXT)
        assertEquals(LogbookEmpty("No entries match.", "Try a different search or filter."), view(LogbookFilter(query = "no-match")).empty)
        assertEquals(LogbookEmpty(LogbookList.NO_LOSSES_TITLE, LogbookList.NO_LOSSES_TEXT), view(LogbookFilter(show = LogbookShow.Losses), losses = emptyList()).empty)
        assertEquals(LogbookEmpty("No losses match.", "Try a different search or filter."), view(LogbookFilter(show = LogbookShow.Losses, query = "no-match")).empty)
        // Losses alone are a list, not an empty journal.
        assertNull(view(entries = emptyList()).empty)
    }

    @Test fun thePilotChipsAreTheAppsPilotsThenEveryAuthor() {
        assertEquals(listOf("Fiofka", "Decxus", "Both pilots"), view().pilots)
        val v = view(LogbookFilter(pilot = "Someone gone"))
        assertEquals("a pilot no longer offered falls back to all pilots", "", v.filter.pilot)
        assertEquals(7, v.rows.size)
    }

    @Test fun anEntryRowReadsPilotFocusAndTheStartOfTheNotes() {
        assertEquals("Decxus · Adventure · Found a connection to Thera from a C2. Scanned it down with Fiofka and bookmarked the exits. https://zkillboard.com/kill/123456/",
            LogbookList.entryLine(f.wormhole))
        assertEquals("an entry with no focus reads as an Adventure", "Decxus · Adventure · Build Hobgoblins and sell them in Jita.", LogbookList.entryLine(f.noFocus))
        val long = "abcdefghij".repeat(30)
        assertEquals(221, LogbookList.excerpt(long).length)
        assertEquals('…', LogbookList.excerpt(long).last())
        assertEquals("a b c", LogbookList.excerpt("  a\n\nb\t c "))
    }

    @Test fun aLossReadsLikeTheWebsite() {
        assertEquals("Lost a Heron in Tama", f.heron.title)
        assertEquals("3 attackers · final blow by Snuff Box", f.heron.line)
        assertEquals("1 attacker", f.venture.line)
    }

    @Test fun theHubRowCountsEntriesOrSaysSyncFailed() {
        assertEquals(LogbookList.HubValue("12 entries"), LogbookList.hubValue(true, false, 12, SyncStatus(lastAt = 1)))
        assertEquals(LogbookList.HubValue("1 entry"), LogbookList.hubValue(true, false, 1, SyncStatus(on = false)))
        assertEquals(LogbookList.HubValue("Not synced", warn = true), LogbookList.hubValue(true, false, 12, SyncStatus(error = "The backend didn’t answer.")))
        assertEquals("an old error doesn't count once sync is off", LogbookList.HubValue("12 entries"), LogbookList.hubValue(true, false, 12, SyncStatus(on = false, error = "x")))
        assertNull(LogbookList.hubValue(false, false, 0, SyncStatus()))
        assertEquals(true, LogbookList.hubValue(true, true, 0, SyncStatus())?.warn)
    }

    @Test fun theAddToJournalButtonSaysWhichLoss() {
        assertEquals("Add the loss of Heron to the journal", f.heron.addLabel)
    }
}
