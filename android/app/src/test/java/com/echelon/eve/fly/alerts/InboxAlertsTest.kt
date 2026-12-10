package com.echelon.eve.fly.alerts

import com.echelon.eve.fly.calendar.CalendarBook
import com.echelon.eve.fly.calendar.CalendarEvent
import com.echelon.eve.fly.calendar.EventResponse
import com.echelon.eve.fly.mail.MailBox
import com.echelon.eve.fly.mail.MailHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Mail boxes and pilots in a given state. */
object InboxFixture {
    const val ME = 2112000001L
    const val MATE = 2112000002L
    val now: Long = Instant.parse("2026-12-09T12:00:00Z").toEpochMilli()
    fun mail(id: Long, from: Long? = 90000001, read: Boolean = false, subject: String = "Mail $id", ago: Long = 3_600_000) =
        MailHeader(id, from, subject, Instant.ofEpochMilli(now - ago).toString(), listOf(1), read)
    fun box(vararg mails: MailHeader) = MailBox(mails.toList(), emptyList(), emptyList())
    fun inbox(vararg mails: MailHeader, pilot: Long = ME, name: String = "Fiofka") = PilotInbox(pilot, name, mail = box(*mails))
    fun event(id: Long, inHours: Double, title: String = "Event $id", response: EventResponse = EventResponse.Accepted, important: Boolean = false, gone: Boolean = false): CalendarEvent {
        val start = now + (inHours * 3_600_000).toLong()
        return CalendarEvent(id, Instant.ofEpochMilli(start).toString(), start, title, response, important, gone = gone)
    }
    fun calendar(vararg events: CalendarEvent, pilot: Long = ME, name: String = "Fiofka") = PilotInbox(pilot, name, calendar = CalendarBook(events.toList()))
    val names = InboxNames { mapOf(90000001L to "Aura Seeker", 90000002L to "Bo Rin", 90000003L to "Cy Vex")[it] }
}

class InboxAlertsTest {
    private val all = InboxAlertKind.entries.toSet()
    private val f = InboxFixture

    private fun run(vararg inboxes: PilotInbox, memory: InboxMemory = InboxMemory(), enabled: Set<InboxAlertKind> = all) =
        evaluateInboxAlerts(inboxes.toList(), enabled, memory, f.now, f.names)

    @Test fun theFirstLookTakesTheInboxAsItIs() {
        val first = run(f.inbox(f.mail(10), f.mail(11)))
        assertTrue("old unread mail is not told", first.alerts.isEmpty())
        assertEquals(mapOf(f.ME to 11L), first.memory.mailSeen)
    }

    @Test fun anEmptyInboxStillCountsAsLookedAt() {
        val first = run(f.inbox())
        assertEquals(mapOf(f.ME to 0L), first.memory.mailSeen)
        val next = run(f.inbox(f.mail(5)), memory = first.memory)
        assertEquals(listOf("mail:${f.ME}:5"), next.alerts.map { it.key })
    }

    @Test fun oneNewMailNamesItsSenderAndSubjectAndOpensIt() {
        val run = run(f.inbox(f.mail(10), f.mail(12, subject = "Fleet at 20:00")), memory = InboxMemory(mapOf(f.ME to 10L)))
        val a = run.alerts.single()
        assertEquals(InboxAlertKind.Mail, a.kind)
        assertEquals("New mail from Aura Seeker", a.title)
        assertEquals("Fleet at 20:00", a.body)
        assertEquals("Pilot/mail/12", a.route)
        assertEquals(PilotAlerts.CHANNEL_MAIL, a.kind.channel)
        assertEquals(12L, run.memory.mailSeen[f.ME])
    }

    @Test fun aMailIsToldOnce() {
        val inbox = f.inbox(f.mail(10), f.mail(12))
        val told = run(inbox, memory = InboxMemory(mapOf(f.ME to 10L)))
        assertEquals(1, told.alerts.size)
        assertTrue("the next hour is silent", run(inbox, memory = told.memory).alerts.isEmpty())
    }

    @Test fun severalNewMailsAreOneNotificationWithALinePerMail() {
        val run = run(f.inbox(f.mail(10), f.mail(11, from = 90000002, subject = "Moon"), f.mail(12, subject = ""), f.mail(13, from = 90000003, subject = "Ops")), memory = InboxMemory(mapOf(f.ME to 10L)))
        val a = run.alerts.single()
        assertEquals("3 new EVE mails", a.title)
        assertEquals("From Cy Vex, Aura Seeker and others", a.body)
        assertEquals(listOf("Cy Vex: Ops", "Aura Seeker: (no subject)", "Bo Rin: Moon"), a.lines)
        assertEquals("the list, not one mail", "Pilot/mail", a.route)
        assertEquals("mail:${f.ME}:13", a.key)
    }

    @Test fun twoSendersAreBothNamed() {
        val a = run(f.inbox(f.mail(11), f.mail(12, from = 90000002)), memory = InboxMemory(mapOf(f.ME to 10L))).alerts.single()
        assertEquals("From Bo Rin and Aura Seeker", a.body)
    }

    @Test fun manyMailsAreCutWithACount() {
        val mails = (11L..18L).map { f.mail(it) }.toTypedArray()
        val a = run(f.inbox(*mails), memory = InboxMemory(mapOf(f.ME to 10L))).alerts.single()
        assertEquals(MAIL_LINES + 1, a.lines.size)
        assertEquals("and 3 more", a.lines.last())
        assertEquals("From Aura Seeker", a.body)
    }

    @Test fun readSentAndOldMailIsNotTold() {
        val run = run(
            f.inbox(f.mail(11, read = true), f.mail(12, from = f.ME), f.mail(13, ago = MAIL_WINDOW_MS + 1), f.mail(14, from = null)),
            memory = InboxMemory(mapOf(f.ME to 10L)),
        )
        val a = run.alerts.single()
        assertEquals("only the mail without a known sender is new", "Pilot/mail/14", a.route)
        assertEquals("New mail from someone", a.title)
        assertEquals(14L, run.memory.mailSeen[f.ME])
    }

    @Test fun anUnreadableMailboxNeitherTellsNorForgets() {
        val memory = InboxMemory(mapOf(f.ME to 10L))
        val blind = run(PilotInbox(f.ME, "Fiofka", mail = null), memory = memory)
        assertTrue(blind.alerts.isEmpty())
        assertEquals(memory, blind.memory)
    }

    @Test fun aSwitchedOffKindIsSilentAndKeepsItsMemory() {
        val memory = InboxMemory(mapOf(f.ME to 10L))
        val off = run(f.inbox(f.mail(12)), memory = memory, enabled = emptySet())
        assertTrue(off.alerts.isEmpty())
        assertEquals(memory, off.memory)
    }

    @Test fun eachPilotKeepsItsOwnMemoryAndIsNamedWhenTwoAreHere() {
        val memory = InboxMemory(mapOf(f.ME to 10L, f.MATE to 50L))
        val run = run(f.inbox(f.mail(11)), f.inbox(f.mail(51, subject = "Hi"), pilot = f.MATE, name = "Decxus"), memory = memory)
        assertEquals(setOf("mail:${f.ME}:11", "mail:${f.MATE}:51"), run.alerts.map { it.key }.toSet())
        assertEquals("Decxus: New mail from Aura Seeker", run.alerts.single { it.pilotId == f.MATE }.title)
        assertEquals(mapOf(f.ME to 11L, f.MATE to 51L), run.memory.mailSeen)
    }

    @Test fun aPilotNotSignedInHereIsNeverRead() {
        // Only the inboxes the job read with this phone's sessions are looked at; the other pilot's memory stays as it was.
        val memory = InboxMemory(mapOf(f.ME to 10L, f.MATE to 50L))
        val run = run(f.inbox(f.mail(11)), memory = memory)
        assertTrue(run.alerts.all { it.pilotId == f.ME })
        assertEquals(50L, run.memory.mailSeen[f.MATE])
    }

    @Test fun theMemoryNeverGoesBack() {
        // A box that lost its newest mail (deleted in game) does not lower the mark, so nothing old is told again.
        val run = run(f.inbox(f.mail(9)), memory = InboxMemory(mapOf(f.ME to 12L)))
        assertTrue(run.alerts.isEmpty())
        assertEquals(12L, run.memory.mailSeen[f.ME])
    }

    // ── Calendar ──

    @Test fun anEventWithinADayIsToldWithItsTimeAndOpensIt() {
        val run = run(f.calendar(f.event(1, 5.0, "Fleet op", EventResponse.NotResponded, important = true), f.event(2, 30.0)))
        val a = run.alerts.single()
        assertEquals(InboxAlertKind.Calendar, a.kind)
        assertEquals("Fleet op in 5h", a.title)
        assertEquals("Today at 17:00 EVE · Important · No reply yet", a.body)
        assertEquals("Pilot/calendar/1", a.route)
        assertEquals(PilotAlerts.CHANNEL_CALENDAR, a.kind.channel)
        assertEquals(setOf(eventKey(f.ME, f.event(1, 5.0))), run.memory.told)
    }

    @Test fun anEventIsToldOnceThenWhenItComesIntoTheWindow() {
        val first = run(f.calendar(f.event(1, 5.0), f.event(2, 30.0)))
        assertEquals(1, first.alerts.size)
        val again = run(f.calendar(f.event(1, 5.0), f.event(2, 30.0)), memory = first.memory)
        assertTrue("the next hour is silent", again.alerts.isEmpty())
        val later = run(f.calendar(f.event(1, 5.0), f.event(2, 23.0, "Tomorrow's op")), memory = again.memory)
        assertEquals("Tomorrow's op in 23h", later.alerts.single().title)
        assertEquals("Tomorrow at 11:00 EVE", later.alerts.single().body)
    }

    @Test fun declinedDeletedAndStartedEventsAreNotTold() {
        val run = run(f.calendar(f.event(1, 2.0, response = EventResponse.Declined), f.event(2, 2.0, gone = true), f.event(3, -0.5), f.event(4, 24.0, "Edge", EventResponse.Tentative)))
        assertEquals(listOf("Pilot/calendar/4"), run.alerts.map { it.route })
        assertEquals("Edge in 1d", run.alerts.single().title)
    }

    @Test fun aMovedEventIsANewAlertAndAPastOneIsForgotten() {
        val told = run(f.calendar(f.event(1, 5.0)))
        val moved = run(f.calendar(f.event(1, 8.0)), memory = told.memory)
        assertEquals(1, moved.alerts.size)
        assertEquals("only the new start is remembered", setOf(eventKey(f.ME, f.event(1, 8.0))), moved.memory.told)
        val over = run(f.calendar(f.event(1, -1.0)), memory = moved.memory)
        assertTrue(over.alerts.isEmpty()); assertTrue(over.memory.told.isEmpty())
    }

    @Test fun anUnreadableCalendarOrASwitchedOffKindKeepsWhatWasTold() {
        val told = run(f.calendar(f.event(1, 5.0)))
        val blind = run(PilotInbox(f.ME, "Fiofka"), memory = told.memory)
        assertTrue(blind.alerts.isEmpty()); assertEquals(told.memory.told, blind.memory.told)
        val off = run(f.calendar(f.event(1, 5.0), f.event(2, 6.0)), memory = told.memory, enabled = setOf(InboxAlertKind.Mail))
        assertTrue(off.alerts.isEmpty()); assertEquals(told.memory.told, off.memory.told)
    }

    @Test fun eachPilotsEventsStayTheirOwn() {
        val both = run(f.calendar(f.event(1, 5.0)), f.calendar(f.event(1, 5.0, "Mining"), pilot = f.MATE, name = "Decxus"))
        assertEquals(2, both.alerts.size)
        assertEquals("Decxus: Mining in 5h", both.alerts.single { it.pilotId == f.MATE }.title)
        // Only one pilot read this hour: the other's told events are kept.
        val one = run(f.calendar(), memory = both.memory)
        assertEquals(setOf(eventKey(f.MATE, f.event(1, 5.0))), one.memory.told)
    }

    @Test fun mailAndCalendarWorkSideBySide() {
        val inbox = PilotInbox(f.ME, "Fiofka", mail = InboxFixture.box(f.mail(11)), calendar = CalendarBook(listOf(f.event(1, 5.0))))
        val run = run(inbox, memory = InboxMemory(mapOf(f.ME to 10L)))
        assertEquals(setOf(InboxAlertKind.Mail, InboxAlertKind.Calendar), run.alerts.map { it.kind }.toSet())
        assertEquals(11L, run.memory.mailSeen[f.ME])
    }
}
