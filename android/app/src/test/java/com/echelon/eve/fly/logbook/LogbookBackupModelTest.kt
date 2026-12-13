package com.echelon.eve.fly.logbook

import com.echelon.eve.core.logbook.Ids
import com.echelon.eve.core.logbook.JournalCalls
import com.echelon.eve.core.logbook.LogbookStore
import com.echelon.eve.core.logbook.SyncStatus
import com.echelon.eve.core.logbook.TestBridge
import com.echelon.eve.core.logbook.Ticks
import com.echelon.eve.core.logbook.entryJson
import com.echelon.eve.core.logbook.fields
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** The sync & backup sheet's words and files: the website's names, wording and backup format. */
class LogbookBackupModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val saoPaulo = ZoneId.of("America/Sao_Paulo")
    // 2026-12-10 17:32 UTC is 14:32 in São Paulo.
    private val at = java.time.ZonedDateTime.of(2026, 12, 10, 17, 32, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()

    private fun goal(id: String, title: String = "Buy a Heron", done: Any? = false, pilot: String? = "Both pilots") = JsonObject(buildMap {
        put("id", JsonPrimitive(id)); put("title", JsonPrimitive(title)); pilot?.let { put("pilot", JsonPrimitive(it)) }
        when (done) { is Boolean -> put("done", JsonPrimitive(done)); is String -> put("done", JsonPrimitive(done)) }
        put("updatedAt", JsonPrimitive(1_795_000_000_000L)); put("category", JsonPrimitive("Ships"))
    })

    @Test fun fileNamesAreTheWebsitesForTheLocalDate() {
        assertEquals("eve-journal-2026-12-10.json", LogbookBackupFiles.backupName(LocalDate.of(2026, 12, 10)))
        assertEquals("eve-journal-recovery-2026-01-05.json", LogbookBackupFiles.recoveryName(LocalDate.of(2026, 1, 5)))
    }

    @Test fun theStatusLineIsTheStoresWithTheTimeInThePhonesZoneAndLocale() {
        assertEquals("14:32", LogbookSyncWords.clock(saoPaulo, Locale.UK)(at))
        // The phone's locale decides the clock: 12-hour in the US (the space before PM depends on the JDK's CLDR data).
        val us = LogbookSyncWords.clock(saoPaulo, Locale.US)(at)
        assertTrue(us, us.startsWith("2:32") && us.endsWith("PM"))
        val synced = LogbookSyncWords.line(SyncStatus(on = true, lastAt = at, waiting = 2), locked = false, zone = saoPaulo, locale = Locale.UK)
        assertEquals("Synced at 14:32. 2 changes waiting.", synced.status)
        assertEquals(LogbookSyncWords.ON, synced.promise)
        assertTrue(synced.on); assertTrue(synced.canSyncNow); assertTrue(synced.canSwitch); assertFalse(synced.error)
    }

    @Test fun offTheSheetPromisesNothingLeavesThePhoneAndOffersNoSyncNow() {
        val off = LogbookSyncWords.line(SyncStatus(on = false), locked = false, zone = saoPaulo)
        assertEquals("Off: entries stay only on this phone.", off.status)
        assertEquals(LogbookSyncWords.OFF, off.promise)
        assertTrue(off.promise.contains("on the website when sync is on there too"))
        assertFalse(off.canSyncNow); assertTrue(off.canSwitch); assertFalse(off.error)
    }

    @Test fun anErrorIsMarkedAndBusyOffersNoSecondSync() {
        val failed = LogbookSyncWords.line(SyncStatus(on = true, error = "Connect a pilot to sync."), locked = false, zone = saoPaulo)
        assertEquals("Not synced: Connect a pilot to sync. Changes stay here and go out on the next sync.", failed.status)
        assertTrue(failed.error); assertTrue(failed.canSyncNow)
        val busy = LogbookSyncWords.line(SyncStatus(on = true, busy = true, error = "old"), locked = false, zone = saoPaulo)
        assertEquals("Syncing…", busy.status)
        assertFalse(busy.error); assertFalse(busy.canSyncNow)
    }

    @Test fun lockedDisablesTheSwitchAndSyncNow() {
        val locked = LogbookSyncWords.line(SyncStatus(on = true), locked = true, zone = saoPaulo)
        assertEquals(LogbookSyncWords.LOCKED, locked.status)
        assertTrue(locked.error); assertFalse(locked.canSyncNow); assertFalse(locked.canSwitch)
    }

    @Test fun mergeWordingCountsAddedNewerAndKept() {
        val w = LogbookRestoreWords.of(LogbookStore.ImportPreview(entries = 5, goals = 0, merge = JournalCalls.Summary(added = 2, newer = 1, kept = 2), lost = 3), syncOn = false)
        assertEquals("This backup has 5 entries.", w.summary)
        assertTrue(w.merge, w.merge.startsWith("Merge keeps the newer copy of each entry: 2 new here, 1 newer than the copy here, 2 older or the same, so the copy here stays."))
        assertTrue(w.merge.endsWith("Merge deletes nothing, so an entry you deleted since this backup comes back."))
        assertEquals("Replace everything makes this phone match the backup exactly. 3 entries not in the backup will be deleted, and newer edits are reverted to the backup’s copies. Export a backup first if you might want them.", w.replace)
        assertNull(w.goals)
        assertEquals("3 entries on this phone will be deleted and any newer edits will be lost. This can’t be undone.", w.confirmText)
    }

    @Test fun replaceWordingWithNothingLostAndSyncOn() {
        val w = LogbookRestoreWords.of(LogbookStore.ImportPreview(entries = 1, goals = 1, merge = JournalCalls.Summary(0, 0, 1), lost = 0), syncOn = true)
        assertEquals("This backup has 1 entry.", w.summary)
        assertTrue(w.replace, w.replace.contains("Nothing here is missing from the backup, and newer edits"))
        assertTrue(w.replace.contains("With sync on, this also happens on your other devices."))
        assertEquals("Any newer edits will be lost, here and on every synced device. This can’t be undone.", w.confirmText)
        assertEquals("1 goal in this file isn’t imported here; restore the file on the website to bring it back.", w.goals)
        val many = LogbookRestoreWords.of(LogbookStore.ImportPreview(1, 4, JournalCalls.Summary(0, 0, 1), 1), syncOn = false)
        assertEquals("4 goals in this file aren’t imported here; restore the file on the website to bring them back.", many.goals)
        assertEquals("1 entry on this phone will be deleted and any newer edits will be lost. This can’t be undone.", many.confirmText)
    }

    @Test fun outcomeNotesFollowTheWebsitesToasts() {
        assertEquals("Backup merged. The merged entries sync next.", LogbookRestoreWords.done("Backup merged.", merged = true, syncOn = true))
        assertEquals("Backup merged. These entries stay only on this phone.", LogbookRestoreWords.done("Backup merged.", merged = true, syncOn = false))
        assertEquals("Logbook replaced with the backup.", LogbookRestoreWords.done("Logbook replaced with the backup.", merged = false, syncOn = true))
        assertEquals("Import failed: This file is not a Flight Journal v1 backup.", LogbookRestoreWords.failed("This file is not a Flight Journal v1 backup."))
        assertEquals("Backup saved. It contains private notes.", LogbookBackupWords.exported(0))
        assertEquals("Backup saved, with 1 wing goal. It contains private notes.", LogbookBackupWords.exported(1))
        val noGoals = LogbookBackupWords.exported(null)
        assertTrue(noGoals.startsWith("Backup saved with entries only"))
        assertTrue(noGoals, noGoals.contains("Replace everything on the website would delete the wing’s goals there"))
        assertTrue(LogbookBackupWords.NO_GOALS_TEXT.contains("Replace everything on the website would delete the wing’s goals there"))
    }

    @Test fun aFailedStepIsANoteNotACrash() {
        assertEquals("Something went wrong on this phone, so that didn’t finish (No space left on device). Try again.", LogbookBackupWords.wentWrong("No space left on device"))
        assertEquals("Something went wrong on this phone, so that didn’t finish. Try again.", LogbookBackupWords.wentWrong(null))
        assertEquals("Something went wrong on this phone, so that didn’t finish. Try again.", LogbookBackupWords.wentWrong("  "))
    }

    @Test fun aPickedFileIsReadLikeTheWebsitesBlobText() = runTest {
        val backup = """{"version":1,"goals":[],"entries":[${entryJson("e-1", "Trip")}]}"""
        val withBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + backup.toByteArray()
        assertEquals(backup, LogbookBackupFiles.decode(withBom))
        assertEquals(backup, LogbookBackupFiles.decode(backup.toByteArray()))
        assertEquals("é", LogbookBackupFiles.decode("é".toByteArray()))
        // A file with a byte order mark restores.
        val s = LogbookStore(File(tmp.root, "bom"), TestBridge.calls, Ticks()::now, Ids()::next)
        assertTrue(s.importPreview(LogbookBackupFiles.decode(withBom)) is JournalCalls.Checked.Ok)
    }

    @Test fun goalsGoIntoTheExportAndOddOnesAreLeftOut() {
        val backup = """{"version":1,"goals":[],"entries":[${entryJson("e-1", "Trip")}],"later":true}"""
        val out = LogbookBackupFiles.withGoals(backup, listOf(goal("g-1"), goal("g-1", title = "Repeat"), goal("g-2", title = " "), goal("g-3", done = "yes"),
            goal("g-4", pilot = null), goal("g-5", done = null), goal("", title = "No id"), goal("g-6", title = "Fit a Venture", done = true)))
        assertEquals(2, out.goals)
        val doc = Json.parseToJsonElement(out.text).jsonObject
        assertEquals(listOf("version", "goals", "entries", "later"), doc.keys.toList())
        assertEquals(listOf("g-1", "g-6"), doc.getValue("goals").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content })
        assertEquals("Ships", doc.getValue("goals").jsonArray[0].jsonObject.getValue("category").jsonPrimitive.content)
        assertEquals(1, doc.getValue("entries").jsonArray.size)
        assertTrue(out.text.contains("\n  \"version\": 1"))
        assertEquals(BackupFile("not json", 0), LogbookBackupFiles.withGoals("not json", listOf(goal("g"))))
    }

    @Test fun theExportWithGoalsIsABackupTheWebsitesRulesAccept() = runTest {
        val here = LogbookStore(File(tmp.root, "here"), TestBridge.calls, Ticks()::now, Ids()::next)
        here.save(null, fields("Trip into low-sec"))
        val file = LogbookBackupFiles.withGoals(here.backupText()!!, listOf(goal("g-1"), goal("g-2", title = "Fit a Venture", done = true)))
        val other = LogbookStore(File(tmp.root, "other"), TestBridge.calls, Ticks()::now, Ids("o")::next)
        val preview = (other.importPreview(file.text) as JournalCalls.Checked.Ok).value
        assertEquals(1, preview.entries)
        assertEquals(2, preview.goals)
        assertEquals(1, preview.merge.added)
    }

    @Test fun wingGoalsAreTheLatestGoalRecordsOfThePulledPages() {
        fun rec(kind: String, id: String, record: JsonObject?) = buildJsonObject {
            put("kind", kind); put("id", id); put("rev", 1); put("record", record ?: JsonNull)
        }
        val first = buildJsonObject {
            put("rev", 7); put("more", true)
            put("records", buildJsonArray { add(rec("goal", "g-1", goal("g-1"))); add(rec("entry", "e-1", entryJson("e-1", "Trip"))); add(rec("goal", "g-2", goal("g-2"))) })
        }
        val last = buildJsonObject {
            put("rev", 9); put("more", false)
            put("records", buildJsonArray { add(rec("goal", "g-1", goal("g-1", title = "Buy two Herons"))); add(rec("goal", "g-2", null)); add(rec("pref", "explored:1", buildJsonObject { })) })
        }
        val goals = WingGoals.from(listOf(first, last))
        assertEquals(listOf("Buy two Herons"), goals.map { it.getValue("title").jsonPrimitive.content })
        assertEquals(emptyList<JsonObject>(), WingGoals.from(listOf(buildJsonObject { })))
        runTest {
            val asked = mutableListOf<Long>()
            val read = WingGoals.read { since -> asked += since; if (since == 0L) first else last }
            assertEquals(listOf(0L, 7L), asked)
            assertEquals(listOf("Buy two Herons"), read!!.map { it.getValue("title").jsonPrimitive.content })
        }
    }

    @Test fun aPartialGoalSetCountsAsUnread() = runTest {
        fun page(rev: Long, more: Boolean) = buildJsonObject { put("rev", rev); put("more", more); put("records", buildJsonArray { }) }
        // Still more after the last page allowed: the goals read so far are only part of the set.
        var pulls = 0
        assertNull(WingGoals.read { since -> pulls++; page(since + 1, more = true) })
        assertEquals(WingGoals.MAX_PAGES, pulls)
        // More, but no rev to go on from.
        assertNull(WingGoals.read { buildJsonObject { put("more", true) } })
        // Exactly the last page allowed says there's no more: the set is whole.
        assertEquals(emptyList<JsonObject>(), WingGoals.read { since -> page(since + 1, more = since + 1 < WingGoals.MAX_PAGES) })
    }
}
