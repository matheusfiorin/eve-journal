package com.echelon.eve.fly

import com.echelon.eve.core.model.IndustryJob
import com.echelon.eve.core.model.Skill
import com.echelon.eve.core.model.SkillQueueItem
import com.echelon.eve.core.model.Skills
import com.echelon.eve.fly.calendar.CalendarBook
import com.echelon.eve.fly.calendar.CalendarEvent
import com.echelon.eve.fly.calendar.EventDetail
import com.echelon.eve.fly.calendar.EventResponse
import com.echelon.eve.fly.clones.ClonesInfo
import com.echelon.eve.fly.clones.JumpClone
import com.echelon.eve.fly.contracts.ContractEntry
import com.echelon.eve.fly.killmails.KillRole
import com.echelon.eve.fly.killmails.KillmailRef
import com.echelon.eve.fly.mail.MailBox
import com.echelon.eve.fly.mail.MailHeader
import com.echelon.eve.fly.orders.OrderEntry
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.FeatureRegistry
import com.echelon.eve.nav.RowLive
import com.echelon.eve.ui.components.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** What the Pilot tab's rows say beside their titles, from what the app already holds (fly/PilotHubLive.kt). */
class PilotHubRowsTest {
    private val now = Instant.parse("2026-12-20T10:00:00Z").toEpochMilli()
    private val hour = 3_600_000L
    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()

    @Test fun thePilotRowsThatGoLive() {
        val live = FeatureRegistry().all(Destination.Pilot).filter { it.live != null }.map { it.key }.toSet()
        assertEquals(setOf("clones", "skills", "skillbrowser", "wallet", "orders", "contracts", "jobs", "mail", "calendar", "killmails", "logbook"), live)
    }

    @Test fun theSkillQueueNamesWhatTrainsAndTheTimeLeft() {
        val queue = listOf(
            SkillQueueItem(3413, 4, 0, iso(now - hour), iso(now + 52 * hour)),
            SkillQueueItem(3300, 5, 1, iso(now + 52 * hour), iso(now + 90 * hour)),
        )
        assertEquals(RowLive("Training Mechanics IV", "2d 4h", Tone.Neutral, "2 days 4 hours left"), skillQueueRow(queue, mapOf(3413L to "Mechanics"), now))
        assertEquals("Training · level IV", skillQueueRow(queue, emptyMap(), now)?.supporting)
        val idle = skillQueueRow(emptyList(), emptyMap(), now)!!
        assertEquals("Idle" to Tone.Warn, idle.value to idle.tone)
        assertEquals("Queue paused · 1 skill waiting", skillQueueRow(listOf(SkillQueueItem(3413, 4, 0, null, null)), emptyMap(), now)?.supporting)
        assertNull("no queue loaded: the row keeps its summary", skillQueueRow(null, emptyMap(), now))
    }

    @Test fun allSkillsShowsTheSkillPoints() {
        val skills = Skills(18_400_000, 250_000, listOf(Skill(3413, 4, 4), Skill(3300, 5, 5)))
        assertEquals(RowLive("2 skills trained · 250k SP unallocated", "18.4M SP", Tone.Neutral, "18.4 million skill points"), allSkillsRow(skills))
        assertNull(allSkillsRow(Skills()))
        assertNull(allSkillsRow(null))
    }

    @Test fun clonesSayWhenTheNextJumpIsPossible() {
        val clones = ClonesInfo(jumpClones = listOf(JumpClone(1), JumpClone(2)), lastCloneJumpDate = iso(now - 20 * hour))
        assertEquals(RowLive("2 jump clones", "Jump in 4h", Tone.Neutral, "Clone jump in 4 hours"), clonesRow(clones, 0, now))
        assertEquals("Infomorph Synchronizing V takes 5 hours off", "Jump ready", clonesRow(clones, 5, now)?.value)
        assertEquals(Tone.Ok, clonesRow(clones.copy(lastCloneJumpDate = null), 0, now)?.tone)
        assertEquals("minutes round up, as the screen's cooldown line", "Jump in 3h 12m", clonesRow(clones.copy(lastCloneJumpDate = iso(now - 20 * hour - 48 * 60_000 - 30_000)), 0, now)?.value)
        assertEquals(RowLive(supporting = "No jump clones"), clonesRow(ClonesInfo(), 0, now))
        assertNull(clonesRow(null, 0, now))
    }

    @Test fun theWalletShowsTheBalanceShort() {
        assertEquals(RowLive(value = "1.2B ISK", spoken = "1.2 billion ISK"), walletRow(1_234_000_000.0))
        assertNull(walletRow(null))
    }

    @Test fun ordersAndContractsCountWhatIsOpen() {
        val orders = listOf(OrderEntry(1, isBuyOrder = true), OrderEntry(2), OrderEntry(3))
        assertEquals(RowLive("2 sell · 1 buy", "3 open", Tone.Neutral, "3 open orders"), ordersRow(orders))
        assertEquals(RowLive(supporting = "No open orders"), ordersRow(emptyList()))
        assertNull(ordersRow(null))

        val contracts = listOf(ContractEntry(1, status = "outstanding"), ContractEntry(2, status = "in_progress"), ContractEntry(3, status = "finished"))
        assertEquals(RowLive("1 in progress", "2 outstanding", Tone.Neutral, "2 outstanding contracts"), contractsRow(contracts))
        assertEquals(RowLive(supporting = "No outstanding contracts"), contractsRow(listOf(ContractEntry(3, status = "finished"))))
        assertNull(contractsRow(null))
    }

    @Test fun jobsShowWhatIsReadyElseTheNextEnd() {
        fun job(id: Long, status: String, end: Long) = IndustryJob(id, 1, 100, status = status, startDate = iso(now - 10 * hour), endDate = iso(end))
        val done = job(1, "active", now - 60_000)
        val running = job(2, "active", now + 2 * hour)
        val paused = job(3, "paused", now + 5 * hour)
        val delivered = job(4, "delivered", now - 5 * hour)
        assertEquals(RowLive("1 running · 1 paused", "1 ready", Tone.Ok, "1 job ready to deliver"), jobsRow(listOf(done, running, paused, delivered), now))
        assertEquals(RowLive("1 running", "2h", Tone.Neutral, "Next job done in 2 hours"), jobsRow(listOf(running, delivered), now))
        assertEquals(RowLive(supporting = "No jobs running"), jobsRow(listOf(delivered), now))
        assertNull(jobsRow(null, now))
    }

    @Test fun mailCountsTheUnread() {
        fun mail(id: Long, read: Boolean) = MailHeader(id, 1, "Subject $id", "2026-12-19T10:00:00Z", listOf(1), read)
        assertEquals(RowLive(null, "2 unread", Tone.Info, "2 unread mails"), mailRow(MailBox(listOf(mail(1, false), mail(2, false), mail(3, true)), emptyList(), emptyList())))
        assertEquals(RowLive(supporting = "No unread mail"), mailRow(MailBox(listOf(mail(3, true)), emptyList(), emptyList())))
        assertNull(mailRow(null))
    }

    @Test fun theCalendarNamesTheNextEventInEveTime() {
        fun event(id: Long, start: Long, title: String, minutes: Int? = null, gone: Boolean = false) =
            CalendarEvent(id, iso(start), start, title, EventResponse.Accepted, detail = minutes?.let { EventDetail(it) }, gone = gone)
        val fleet = event(2, Instant.parse("2026-12-21T19:00:00Z").toEpochMilli(), "Fleet")
        val book = CalendarBook(listOf(event(1, now - 2 * hour, "Over", 30), event(3, now + hour, "Deleted", gone = true), fleet))
        assertEquals(RowLive("Tomorrow 19:00 · Fleet", "in 1d 9h", Tone.Neutral, "Starts in 1 day 9 hours"), calendarRow(book, now))
        val live = calendarRow(CalendarBook(listOf(event(4, now - 10 * 60_000, "Mining op", 60))), now)!!
        assertEquals(RowLive("Today 09:50 · Mining op", "Now", Tone.Ok, "Happening now"), live)
        assertEquals(RowLive(supporting = "No upcoming events"), calendarRow(CalendarBook(emptyList()), now))
        assertNull(calendarRow(null, now))
    }

    @Test fun killmailsSayWhenTheLastOneHappened() {
        fun ref(id: Long, role: KillRole, at: Long) = KillmailRef(id, "h", iso(at), role, 587, 30000142, 3)
        assertEquals(RowLive(supporting = "Last loss 2d ago"), killmailsRow(listOf(ref(1, KillRole.Kill, now - 5 * 24 * hour), ref(2, KillRole.Loss, now - 50 * hour)), now))
        assertEquals(RowLive(supporting = "No kills or losses yet"), killmailsRow(emptyList(), now))
        assertNull(killmailsRow(null, now))
    }

    @Test fun valuesReadAloudInWords() {
        assertEquals("40 minutes", spokenDuration(40 * 60_000L))
        assertEquals("1 minute", spokenDuration(5_000))
        assertEquals("5 hours 20 minutes", spokenDuration(5 * hour + 20 * 60_000))
        assertEquals("2 days", spokenDuration(48 * hour))
        assertEquals("205 million", spokenCompact(205_400_000.0))
        assertEquals("750 thousand", spokenCompact(750_000.0))
        assertEquals("999", spokenCompact(999.0))
    }
}
