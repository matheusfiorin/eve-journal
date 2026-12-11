package com.echelon.eve.core.logbook

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The Logbook's files on the phone: the website's backup format, written whole, never written over when unreadable. */
class LogbookStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store(dir: File = tmp.root, ticks: Ticks = Ticks(), ids: Ids = Ids()) = LogbookStore(dir, TestBridge.calls, ticks::now, ids::next)
    private fun saved(dir: File = tmp.root) = Json.parseToJsonElement(File(dir, LogbookStore.JOURNAL).readText()).jsonObject

    @Test fun aNewInstallStartsWithSyncOn() = runTest {
        val s = store()
        s.load()
        assertTrue(s.syncMeta().on)
        assertTrue(s.state.value.loaded)
        assertEquals(emptyList<Entry>(), s.state.value.entries)
        assertFalse(File(tmp.root, LogbookStore.JOURNAL).exists())
    }

    @Test fun aSavedEntryIsAWebsiteBackupThatSurvivesARestart() = runTest {
        val s = store()
        val out = s.save(null, fields("First trip into low-sec"))
        assertTrue(out is LogbookStore.Outcome.Done)
        val doc = saved()
        assertEquals(1L, doc.getValue("version").jsonPrimitive.long)
        assertEquals(0, doc.getValue("goals").jsonArray.size)
        val e = doc.getValue("entries").jsonArray.single().jsonObject
        assertEquals(listOf("id", "title", "pilot", "date", "body", "category", "updatedAt"), e.keys.toList())
        assertEquals("id-1", e.text("id"))
        assertEquals(NOW, e.getValue("updatedAt").jsonPrimitive.long)
        val again = store()
        again.load()
        assertEquals(listOf("First trip into low-sec"), again.state.value.entries.map { it.title })
        assertEquals(0L, again.changes.value) // A load is not a change.
    }

    @Test fun anEditKeepsFieldsTheAppDoesNotKnowAndNeverStampsBackwards() = runTest {
        val future = NOW + 60_000
        File(tmp.root, LogbookStore.JOURNAL).writeText("""{"version":1,"goals":[],"entries":[${entryJson("e-a", "Old title", updatedAt = future, extra = mapOf("mood" to JsonPrimitive("calm")))}]}""")
        val s = store()
        s.load()
        val prior = s.state.value.entries.single()
        val out = s.save(prior, EntryFields.of(prior).copy(title = "  New title  ", category = "Lesson learned")) as LogbookStore.Outcome.Done
        assertEquals("New title", out.entry!!.title)
        assertEquals(future + 1, out.entry.updatedAt)
        assertEquals("calm", saved().getValue("entries").jsonArray.single().jsonObject.text("mood"))
        assertEquals("Entry updated.", out.message)
    }

    @Test fun aFormTheWebsiteWouldRefuseIsNotSaved() = runTest {
        val s = store()
        assertEquals("Give the entry a title.", (s.save(null, fields("  ")) as LogbookStore.Outcome.Refused).message)
        assertEquals("Pick the entry's date.", (s.save(null, fields("Trip", date = "2026-13-40")) as LogbookStore.Outcome.Refused).message)
        assertEquals("Write a few words in the entry.", (s.save(null, fields("Trip").copy(body = " ")) as LogbookStore.Outcome.Refused).message)
        assertFalse(File(tmp.root, LogbookStore.JOURNAL).exists())
    }

    @Test fun anEntryDeletedMeanwhileIsNotRecreatedByAnEdit() = runTest {
        val s = store()
        val e = (s.save(null, fields("Trip")) as LogbookStore.Outcome.Done).entry!!
        s.delete(e.id)
        assertTrue(s.save(e, fields("Trip, edited")) is LogbookStore.Outcome.Refused)
        assertEquals(0, s.state.value.entries.size)
    }

    @Test fun anUnreadableJournalLocksAndIsNeverWrittenOver() = runTest {
        val file = File(tmp.root, LogbookStore.JOURNAL).apply { writeText("{\"version\":1,\"entries\":[{\"id\":") }
        val s = store()
        s.load()
        assertTrue(s.state.value.locked)
        assertTrue(s.state.value.problem!!.contains("could not be read"))
        assertTrue(s.save(null, fields("Trip")) is LogbookStore.Outcome.Refused)
        assertTrue(s.delete("x") is LogbookStore.Outcome.Refused)
        assertNull(s.backupText())
        assertNull(s.snapshot())
        assertEquals("{\"version\":1,\"entries\":[{\"id\":", file.readText())
        assertEquals(file.readText(), s.rawText())
    }

    @Test fun theRawRecoveryBytesAreTheFileByteForByte() = runTest {
        assertNull(store().rawBytes())
        // Not valid UTF-8 (a lone 0xFF and a cut-off two-byte sequence): decoding would turn these into U+FFFD.
        val bytes = "{\"version\":1,\"entries\":[".toByteArray() + byteArrayOf(0xFF.toByte(), 0x41, 0xC3.toByte())
        File(tmp.root, LogbookStore.JOURNAL).writeBytes(bytes)
        val s = store()
        s.load()
        assertTrue(s.state.value.locked)
        assertTrue(bytes.contentEquals(s.rawBytes()))
        assertFalse(bytes.contentEquals(s.rawText()!!.toByteArray()))
        assertTrue(bytes.contentEquals(File(tmp.root, LogbookStore.JOURNAL).readBytes()))
    }

    @Test fun aJournalWithAnEntryTheWebsiteWouldRefuseLocksToo() = runTest {
        File(tmp.root, LogbookStore.JOURNAL).writeText("""{"version":1,"goals":[],"entries":[{"id":"e","title":"","pilot":"Fiofka","date":"x","body":"","updatedAt":1}]}""")
        val s = store()
        s.load()
        assertTrue(s.state.value.locked)
    }

    @Test fun aBackupMergesNewerCopiesAndDeletesNothing() = runTest {
        val s = store()
        s.save(null, fields("Kept here"))
        val backup = """{"version":1,"goals":[],"entries":[${entryJson("e-b", "From the website")}]}"""
        assertEquals(JournalCalls.Checked.Ok(LogbookStore.ImportPreview(entries = 1, goals = 0, merge = JournalCalls.Summary(added = 1, newer = 0, kept = 0), lost = 1)), s.importPreview(backup))
        assertTrue(s.import(backup) is LogbookStore.Outcome.Done)
        assertEquals(setOf("Kept here", "From the website"), s.state.value.entries.map { it.title }.toSet())
        assertEquals("This file is not a Flight Journal v1 backup.", (s.import("not json") as LogbookStore.Outcome.Refused).message)
        assertTrue(s.import("""{"version":2}""") is LogbookStore.Outcome.Refused)
    }

    @Test fun replacingMakesTheLogbookMatchTheBackup() = runTest {
        val s = store()
        s.save(null, fields("Only here"))
        val before = s.changes.value
        val backup = """{"version":1,"goals":[{"id":"g","title":"Goal","pilot":"Fiofka","done":false,"updatedAt":1}],"entries":[${entryJson("e-b", "From the website")}]}"""
        val preview = (s.importPreview(backup) as JournalCalls.Checked.Ok).value
        assertEquals(1, preview.entries)
        assertEquals(1, preview.goals)
        assertEquals(1, preview.lost)
        assertTrue(s.replace(backup) is LogbookStore.Outcome.Done)
        assertEquals(listOf("From the website"), s.state.value.entries.map { it.title })
        assertEquals(before + 1, s.changes.value)
        assertEquals(listOf("From the website"), store().also { it.load() }.state.value.entries.map { it.title })
        assertTrue(s.importPreview("not json") is JournalCalls.Checked.Refused)
        assertTrue(s.replace("""{"version":1,"goals":[],"entries":[{"id":"x"}]}""") is LogbookStore.Outcome.Refused)
        assertEquals(listOf("From the website"), s.state.value.entries.map { it.title })
    }

    @Test fun theBackupFileIsOneTheWebsiteImports() = runTest {
        val s = store()
        s.save(null, fields("Trip"))
        val doc = Json.parseToJsonElement(s.backupText()!!).jsonObject
        assertEquals(saved(), doc)
        assertTrue(s.backupText()!!.contains("\n  \"version\": 1"))
    }

    @Test fun theDraftSurvivesARestartUntilCleared() = runTest {
        val s = store()
        assertNull(s.draft())
        s.saveDraft(Draft(fields("Half written"), editingId = "e-a"))
        assertEquals(Draft(fields("Half written"), "e-a"), store().draft())
        s.clearDraft()
        assertNull(store().draft())
    }

    @Test fun theSyncSwitchAndBookkeepingSurviveARestart() = runTest {
        val s = store()
        s.setSyncOn(false)
        assertFalse(store().syncMeta().on)
        File(tmp.root, LogbookStore.SYNC).writeText("garbage")
        val fresh = store().syncMeta()
        assertTrue(fresh.on) // A damaged bookkeeping file starts over, on; the server copy is intact.
        assertEquals(SyncMeta.EMPTY_META, fresh.meta)
    }

    @Test fun theFirstOpenNoteIsRememberedAndKeepsTheBookkeeping() = runTest {
        val s = store()
        assertFalse(s.syncMeta().noticed) // A new install hasn't shown the first-open line about sync.
        s.markNoticed()
        assertTrue(store().syncMeta().noticed)
        s.setSyncOn(false)
        val again = store().syncMeta()
        assertTrue(again.noticed) // Turning sync off (or on) doesn't bring the line back.
        assertFalse(again.on)
        assertEquals(SyncMeta.EMPTY_META, again.meta) // The flag sits beside the bookkeeping, not inside it.
        // A bookkeeping file written before the flag existed reads as not shown yet.
        File(tmp.root, LogbookStore.SYNC).writeText("""{"on":true,"cursor":{},"known":{}}""")
        assertFalse(store().syncMeta().noticed)
    }

    @Test fun theFirstOpenNoteIsClaimedOnceAndOnlyWithSyncOn() = runTest {
        val s = store()
        s.setSyncOn(false)
        assertFalse(s.claimNotice()) // Sync off: nothing is said, and nothing is spent.
        assertFalse(store().syncMeta().noticed)
        s.setSyncOn(true)
        assertTrue(s.claimNotice())
        assertFalse(s.claimNotice()) // Once only, also from another list opening at the same time.
        assertFalse(store().claimNotice())
    }

    @Test fun lossEntryReadsLikeTheWebsite() {
        val loss = com.echelon.eve.fly.killmails.KillmailRef(id = 123456789, hash = "h", time = "2026-12-03T21:15:00Z",
            role = com.echelon.eve.fly.killmails.KillRole.Loss, shipTypeId = 605, systemId = 30002537, attackers = 3)
        val f = LossEntry.fields(loss, com.echelon.eve.core.model.Pilot.Decxus, "Heron", "Amamake", "Snuffed Out")
        assertEquals("Lost a Heron in Amamake", f.title)
        assertEquals("Lost a Heron in Amamake to 3 attackers (final blow: Snuffed Out).\nhttps://zkillboard.com/kill/123456789/\n\nWhat happened, and what would I do differently?", f.body)
        assertEquals("2026-12-03", f.date)
        assertEquals("Decxus", f.pilot)
        assertEquals("Lesson learned", f.category)
        assertNull(LogbookRules.problem(f))
        val solo = LossEntry.fields(loss.copy(attackers = 1), com.echelon.eve.core.model.Pilot.Fiofka, "Heron", "Amamake")
        assertEquals("Lost a Heron in Amamake to 1 attacker.\nhttps://zkillboard.com/kill/123456789/\n\nWhat happened, and what would I do differently?", solo.body)
    }

    @Test(expected = IllegalArgumentException::class) fun aKillIsNotAddedToTheJournal() {
        val kill = com.echelon.eve.fly.killmails.KillmailRef(id = 1, hash = "h", time = "2026-12-03T21:15:00Z",
            role = com.echelon.eve.fly.killmails.KillRole.Kill, shipTypeId = 605, systemId = 30002537, attackers = 3)
        LossEntry.fields(kill, com.echelon.eve.core.model.Pilot.Fiofka, "Heron", "Amamake")
    }

}
