package com.echelon.eve.core.logbook

import com.echelon.eve.core.model.Pilot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Logbook sync against a Worker-shaped server, with the website's rules (ui/journalsync.js, ui/syncplan.js). */
class LogbookSyncTest {
    @get:Rule val tmp = TemporaryFolder()

    private val server = FakeJournal()
    private val ticks = Ticks()
    private var connected = mutableMapOf(FIO to T_FIO)
    private var flying: Pilot? = Pilot.Fiofka

    private fun store(dir: File = tmp.root) = LogbookStore(dir, TestBridge.calls, ticks::now, Ids("local")::next)
    private fun sync(store: LogbookStore, ids: Ids = Ids("copy")) = LogbookSync(store, TestBridge.calls, server, { connected[it] }, { flying }, ticks::now, ids::next)

    @Test fun offNothingLeavesThePhone() = runTest {
        val s = store(); val sync = sync(s)
        sync.setOn(false)
        s.save(null, fields("Private trip"))
        sync.sync()
        assertEquals(emptyList<String>(), server.log)
        assertEquals("Off: entries stay only on this phone.", sync.status.value.text { "14:32" })
    }

    @Test fun theFirstSyncBringsTheWebsitesEntriesAndSendsThePhones() = runTest {
        server.write(FIO, entryJson("web-1", "Written on the website"))
        val s = store(); val sync = sync(s)
        s.save(null, fields("Written on the phone"))
        sync.sync()
        assertEquals(setOf("Written on the website", "Written on the phone"), s.state.value.entries.map { it.title }.toSet())
        assertEquals("Written on the phone", server.record("local-1")!!.text("title"))
        assertEquals(listOf("pull Fiofka since 0", "push Fiofka 1"), server.log)
        assertNull(sync.status.value.error)
        assertEquals(0, sync.status.value.waiting)
        assertTrue(sync.status.value.text { "14:32" }.startsWith("Synced at 14:32."))
        // Nothing changed since: the next sync only pulls, from where it stopped.
        sync.sync()
        assertEquals("pull Fiofka since 1", server.log.last()) // The cursor moves with pulls, not with sends.
        // A website edit comes down.
        server.write(FIO, entryJson("web-1", "Edited on the website", updatedAt = NOW + 50_000))
        sync.sync()
        assertTrue(s.state.value.entries.any { it.title == "Edited on the website" })
    }

    @Test fun anEntryGoesToThePilotNamedOnIt() = runTest {
        connected[DEC] = T_DEC
        val s = store(); val sync = sync(s)
        s.save(null, fields("Decxus's trip", pilot = "Decxus"))
        s.save(null, fields("A wing night", pilot = "Both pilots"))
        sync.sync()
        assertEquals(DEC, server.rows["entry:local-1"]!!.owner)
        assertEquals(FIO, server.rows["entry:local-2"]!!.owner) // Both pilots: the pilot flying here.
        assertEquals(listOf("pull Fiofka since 0", "pull Decxus since 0", "push Fiofka 1", "push Decxus 1"), server.log)
    }

    @Test fun anEntryForAPilotNotConnectedGoesWithThePilotFlying() = runTest {
        val s = store(); val sync = sync(s)
        s.save(null, fields("Decxus's trip", pilot = "Decxus"))
        sync.sync()
        assertEquals(FIO, server.rows["entry:local-1"]!!.owner)
    }

    @Test fun editedOnBothSidesTheWebsiteKeepsTheIdAndThePhoneKeepsACopy() = runTest {
        val s = store(); val sync = sync(s)
        val mine = (s.save(null, fields("First trip")) as LogbookStore.Outcome.Done).entry!!
        sync.sync()
        server.write(FIO, entryJson(mine.id, "First trip", updatedAt = NOW + 90_000).let { JsonObject(it + ("body" to JsonPrimitive("Edited on the website."))) })
        s.save(mine, EntryFields.of(mine).copy(body = "Edited on the phone."))
        sync.sync()
        val byTitle = s.state.value.entries.associateBy { it.title }
        assertEquals("Edited on the website.", byTitle.getValue("First trip").body)
        val copy = byTitle.getValue("First trip (conflict copy)")
        assertEquals("Edited on the phone.", copy.body)
        assertEquals("copy-1", copy.id)
        assertEquals("Edited on the phone.", server.record("copy-1")!!.text("body")) // The copy goes up as a new entry.
        assertEquals(1, sync.status.value.copies)
        assertTrue(sync.status.value.text { "14:32" }.contains("1 entry edited on two devices at once was kept as a “(conflict copy)”."))
    }

    @Test fun aDeleteHereDeletesOnTheServer() = runTest {
        val s = store(); val sync = sync(s)
        val e = (s.save(null, fields("Short-lived")) as LogbookStore.Outcome.Done).entry!!
        sync.sync()
        s.delete(e.id)
        sync.sync()
        assertEquals(null, server.rows["entry:${e.id}"]!!.record)
        assertEquals(JsonNull, server.sent.last()["record"])
    }

    @Test fun aDeleteOnTheWebsiteLeavesAnEditHere() = runTest {
        val s = store(); val sync = sync(s)
        val e = (s.save(null, fields("Kept")) as LogbookStore.Outcome.Done).entry!!
        sync.sync()
        server.write(FIO, null, id = e.id)
        s.save(e, EntryFields.of(e).copy(body = "Edited after the website deleted it."))
        sync.sync()
        assertEquals("Edited after the website deleted it.", server.record(e.id)!!.text("body"))
        assertEquals(1, s.state.value.entries.size)
    }

    @Test fun anEntryThatIsTheOtherPilotsIsLeftForTheirSession() = runTest {
        server.write(DEC, entryJson("shared", "Both merged this backup", pilot = "Decxus"))
        val s = store(); val sync = sync(s)
        s.import("""{"version":1,"goals":[],"entries":[${entryJson("shared", "Both merged this backup", pilot = "Fiofka")}]}""")
        sync.sync()
        assertEquals(listOf("pull Fiofka since 0", "push Fiofka 1"), server.log)
        assertEquals(DEC, server.rows["entry:shared"]!!.owner) // Never replaced.
        assertEquals(0, sync.status.value.waiting) // Handed over: not sent again by Fiofka.
        sync.sync()
        assertEquals("pull Fiofka since 1", server.log.last())
    }

    @Test fun withoutAPilotTheEntriesWaitOnThePhone() = runTest {
        connected.clear()
        val s = store(); val sync = sync(s)
        s.save(null, fields("Before connecting"))
        sync.sync()
        assertEquals(emptyList<String>(), server.log)
        assertEquals("Not synced: Connect a pilot to sync. Changes stay here and go out on the next sync.", sync.status.value.text { "14:32" })
        connected[FIO] = T_FIO
        sync.sync()
        assertEquals("Before connecting", server.record("local-1")!!.text("title"))
    }

    @Test fun moreThanFortyChangesGoInBatches() = runTest {
        val s = store(); val sync = sync(s)
        repeat(45) { s.save(null, fields("Entry $it")) }
        sync.refresh()
        assertEquals(45, sync.status.value.waiting)
        sync.sync()
        assertEquals(listOf("pull Fiofka since 0", "push Fiofka 40", "push Fiofka 5"), server.log)
        assertEquals(0, sync.status.value.waiting)
    }

    @Test fun manyPagesArePulledUntilTheServerHasNoMore() = runTest {
        val paged = FakeJournal(page = 2)
        repeat(5) { paged.write(FIO, entryJson("web-$it", "Website entry $it")) }
        val s = store()
        LogbookSync(s, TestBridge.calls, paged, { connected[it] }, { flying }, ticks::now, Ids("copy")::next).sync()
        assertEquals(5, s.state.value.entries.size)
        assertEquals(listOf("pull Fiofka since 0", "pull Fiofka since 2", "pull Fiofka since 4"), paged.log)
    }

    @Test fun aRecordThePhoneWouldRefuseIsLeftOut() = runTest {
        server.write(FIO, JsonObject(entryJson("bad", "Bad") + ("date" to JsonPrimitive("not a date"))))
        server.write(FIO, entryJson("good", "Good"))
        val s = store(); val sync = sync(s)
        sync.sync()
        assertEquals(listOf("Good"), s.state.value.entries.map { it.title })
        assertFalse(s.state.value.locked)
    }

    @Test fun aSyncAskedForWhileOneRunsRunsOnceMoreAtTheEnd() = runTest {
        val s = store(); val sync = sync(s)
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        var pulls = 0
        server.beforePull = { if (pulls++ == 0) { entered.complete(Unit); release.await() } }
        val first = async { sync.sync() }
        entered.await()
        s.save(null, fields("Saved while the first sync was out"))
        val second = async { sync.sync() }
        val third = async { sync.sync() }
        testScheduler.advanceUntilIdle()
        release.complete(Unit)
        first.await(); second.await(); third.await()
        // One run, then one more for both asks; the cursor moves with pulls, so the second pull starts at 0 again.
        assertEquals(listOf("pull Fiofka since 0", "push Fiofka 1", "pull Fiofka since 0"), server.log)
        assertEquals("Saved while the first sync was out", server.record("local-1")!!.text("title"))
    }

    @Test fun anErrorKeepsTheChangesForTheNextSync() = runTest {
        val s = store()
        val failing = object : JournalApi {
            override suspend fun pull(token: String, since: Long): JsonObject = throw RuntimeException("The backend is down.")
            override suspend fun push(token: String, changes: kotlinx.serialization.json.JsonArray): JsonObject = error("not reached")
        }
        val sync = LogbookSync(s, TestBridge.calls, failing, { connected[it] }, { flying }, ticks::now, Ids("copy")::next)
        s.save(null, fields("Waiting"))
        sync.sync()
        assertEquals("Not synced: The backend is down. Changes stay here and go out on the next sync.", sync.status.value.text { "14:32" })
        assertEquals(1, sync.status.value.waiting)
        assertEquals(1, s.state.value.entries.size)
    }

    @Test fun statusLinesReadLikeTheWebsite() {
        assertEquals("On. Waiting for the first sync…", SyncStatus().text { "" })
        assertEquals("Syncing…", SyncStatus(busy = true).text { "" })
        assertEquals("Synced at 14:32. 2 changes waiting. 2 entries edited on two devices at once were kept as a “(conflict copy)”.",
            SyncStatus(lastAt = 1, waiting = 2, copies = 2).text { "14:32" })
        assertEquals("Synced at 14:32. 1 change waiting.", SyncStatus(lastAt = 1, waiting = 1).text { "14:32" })
    }

    @Test fun theCursorSurvivesARestart() = runTest {
        server.write(FIO, entryJson("web-1", "Website"))
        sync(store()).sync()
        val again = store()
        sync(again).sync()
        assertEquals("pull Fiofka since 1", server.log.last())
        assertEquals(1, again.state.value.entries.size)
        assertEquals(1L, again.syncMeta().meta["cursor"].let { (it as JsonObject)[FIO.toString()]!!.jsonPrimitive.content.toLong() })
    }
}
