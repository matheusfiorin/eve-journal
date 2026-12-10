package com.echelon.eve.fly.widgets

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.SkillQueueItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class PilotWidgetTextTest {
    private val now = 1_795_000_000_000L
    private val hour = 3_600_000L
    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()
    private fun item(skill: Long, level: Int, pos: Int, start: Long?, finish: Long?) =
        SkillQueueItem(skill, level, pos, start?.let(::iso), finish?.let(::iso))

    private val gunnery = item(3300, 4, 0, now - 2 * hour, now + 5 * hour + 20 * 60_000)
    private val mining = item(3386, 5, 1, now + 5 * hour + 20 * 60_000, now + 3 * WIDGET_DAY + 2 * hour)
    private val names = mapOf(3300L to "Gunnery", 3386L to "Mining")

    @Test fun trainingUnderADayTicks() {
        val t = skillWidgetText(WidgetPilot(Pilot.Fiofka, listOf(gunnery, mining), names), now)
        assertEquals("Gunnery IV", t.skill)
        assertEquals("5h 20m", t.left)
        assertEquals(gunnery.finishDate!!.let { Instant.parse(it).toEpochMilli() }, t.countdownTo)
        // The portrait says whose queue it is: the detail is the rest of the queue.
        assertEquals("1 queued · ends in 3d 2h", t.detail)
        assertTrue(t.training)
        assertEquals("Gunnery", t.name); assertEquals("level IV", t.level)
        // Two hours done of the skill's 7h 20m.
        assertEquals(2f / (7f + 1f / 3), t.progress!!, 0.001f)
    }

    @Test fun trainingOverADayReadsAsDays() {
        val long = item(3386, 5, 0, now - hour, now + 2 * WIDGET_DAY + 4 * hour)
        val t = skillWidgetText(WidgetPilot(Pilot.Decxus, listOf(long), emptyMap()), now)
        // An unnamed skill never shows its type id.
        assertEquals("Training · level V", t.skill)
        assertEquals("Training", t.name); assertEquals("level V", t.level)
        assertEquals("2d 4h", t.left)
        assertNull(t.countdownTo)
        assertEquals("last skill in the queue", t.detail)
    }

    @Test fun idlePausedAndUnknown() {
        assertEquals("No pilot flying", skillWidgetText(null, now).skill)
        assertEquals("Fiofka · open Echelon to sync", skillWidgetText(WidgetPilot(Pilot.Fiofka), now).detail)
        val empty = skillWidgetText(WidgetPilot(Pilot.Fiofka, emptyList()), now)
        assertEquals("Nothing training", empty.skill); assertEquals("Fiofka · add skills in EVE", empty.detail); assertFalse(empty.training)
        assertEquals("Nothing training", empty.name); assertEquals("", empty.level); assertNull(empty.progress)
        val paused = skillWidgetText(WidgetPilot(Pilot.Fiofka, listOf(item(3300, 4, 0, null, null))), now)
        assertEquals("Fiofka · the queue is paused", paused.detail)
        // A queue whose last skill finished is idle too.
        assertEquals("Nothing training", skillWidgetText(WidgetPilot(Pilot.Fiofka, listOf(item(3300, 4, 0, now - 2 * hour, now - hour))), now).skill)
    }

    @Test fun nextChangeIsTheClockThenTheEnd() {
        val long = item(3386, 5, 0, now - hour, now + 2 * WIDGET_DAY)
        assertEquals(now + WIDGET_DAY, skillWidgetNextChange(WidgetPilot(Pilot.Fiofka, listOf(long)), now))
        val finish = Instant.parse(gunnery.finishDate!!).toEpochMilli()
        assertEquals(finish, skillWidgetNextChange(WidgetPilot(Pilot.Fiofka, listOf(gunnery)), now))
        assertNull(skillWidgetNextChange(WidgetPilot(Pilot.Fiofka, emptyList()), now))
    }

    @Test fun iskShortWithWhoseItIsAndWhenSynced() {
        assertEquals(IskWidgetText("1.3B", "ISK", "Fiofka", "updated 7 min ago"), iskWidgetText(WidgetPilot(Pilot.Fiofka, wallet = 1_250_000_000.0, syncedAt = now - 7 * 60_000), now))
        assertEquals(IskWidgetText("750k", "ISK", "Decxus", ""), iskWidgetText(WidgetPilot(Pilot.Decxus, wallet = 750_000.0), now))
        assertEquals(IskWidgetText("—", "", "Fiofka", "wallet not shared"), iskWidgetText(WidgetPilot(Pilot.Fiofka, walletDenied = true), now))
        assertEquals(IskWidgetText("—", "", "Fiofka", "not synced yet"), iskWidgetText(WidgetPilot(Pilot.Fiofka), now))
        assertEquals("No pilot flying", iskWidgetText(null, now).who)
    }

    @Test fun summaryReadsShipPlaceAndSync() {
        val p = WidgetPilot(Pilot.Fiofka, listOf(gunnery, mining), names, wallet = 1_250_000_000.0, shipType = "Venture", shipName = "Gas runner",
            system = "Perimeter", sec = .95, docked = false, syncedAt = now - 3 * 60_000)
        val t = summaryWidgetText(p, now)
        assertEquals("Fiofka", t.name); assertEquals("synced 3 min ago", t.synced)
        assertEquals("Gunnery IV", t.skill.skill); assertEquals("1.3B ISK", t.isk)
        // Each row says what it is: the values carry no label, and the security stands apart as its coloured block.
        assertEquals("Venture “Gas runner”", t.ship); assertEquals("Perimeter · In space", t.place); assertEquals(.95, t.sec!!, 0.0)
        // A ship named after its type reads once; docked says so.
        val docked = summaryWidgetText(p.copy(shipName = "Venture", docked = true, sec = null), now)
        assertEquals("Venture", docked.ship); assertEquals("Perimeter · Docked", docked.place); assertNull(docked.sec)
    }

    @Test fun summaryNamesTheSkillOrSaysItIsTraining() {
        val queue = listOf(item(3392, 4, 0, now - hour, now + 2 * hour))
        val named = summaryWidgetText(WidgetPilot(Pilot.Fiofka, queue, mapOf(3392L to "Mechanics")), now)
        assertEquals("Mechanics IV", named.skill.skill)
        val unnamed = summaryWidgetText(WidgetPilot(Pilot.Fiofka, queue), now)
        assertEquals("Training · level IV", unnamed.skill.skill)
        assertFalse(unnamed.skill.skill.contains("3392"))
    }

    @Test fun trainingLabelFallsBackWithoutAnId() {
        assertEquals("Mechanics IV", trainingLabel("Mechanics", 4))
        assertEquals("Training · level I", trainingLabel(null, 1))
        assertEquals("Training · level III", trainingLabel("  ", 3))
    }

    @Test fun shipAndPlaceValues() {
        assertEquals("Venture “gisso”", shipValue("Venture", "gisso"))
        // The type's name not known yet: the custom name still shows, quoted.
        assertEquals("“gisso”", shipValue(null, " gisso "))
        assertEquals("Venture", shipValue("Venture", ""))
        assertNull(shipValue(null, "  "))
        assertEquals("Gicodel · Docked", placeValue("Gicodel", true))
        assertEquals("Tama · In space", placeValue("Tama", false))
        assertEquals("Gicodel", placeValue("Gicodel", null))
        assertNull(placeValue(null, true))
    }

    @Test fun progressIsTheShareOfTheSpanDone() {
        assertEquals(0.25f, progressOf(0, 400, 100)!!, 0f)
        assertEquals(0f, progressOf(100, 400, 50)!!, 0f)
        assertEquals(1f, progressOf(100, 400, 500)!!, 0f)
        assertNull(progressOf(null, 400, 100)); assertNull(progressOf(100, null, 100)); assertNull(progressOf(400, 400, 400))
    }

    @Test fun summarySaysWhatIsNotShared() {
        val t = summaryWidgetText(WidgetPilot(Pilot.Decxus, walletDenied = true), now)
        assertEquals("Not shared", t.isk); assertEquals("Not shared", t.ship); assertEquals("Not shared", t.place); assertNull(t.sec); assertEquals("", t.synced)
        assertEquals("Not synced yet", summaryWidgetText(WidgetPilot(Pilot.Decxus), now).isk)
        assertEquals("No pilot flying", summaryWidgetText(null, now).name)
    }
}
