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
        assertEquals("Fiofka · queue ends in 3d 2h", t.detail)
        assertTrue(t.training)
    }

    @Test fun trainingOverADayReadsAsDays() {
        val long = item(3386, 5, 0, now - hour, now + 2 * WIDGET_DAY + 4 * hour)
        val t = skillWidgetText(WidgetPilot(Pilot.Decxus, listOf(long), emptyMap()), now)
        // An unnamed skill never shows its type id.
        assertEquals("Training · level V", t.skill)
        assertEquals("2d 4h", t.left)
        assertNull(t.countdownTo)
        assertEquals("Decxus · last skill in the queue", t.detail)
    }

    @Test fun idlePausedAndUnknown() {
        assertEquals("No pilot flying", skillWidgetText(null, now).skill)
        assertEquals("Fiofka · open Echelon to sync", skillWidgetText(WidgetPilot(Pilot.Fiofka), now).detail)
        val empty = skillWidgetText(WidgetPilot(Pilot.Fiofka, emptyList()), now)
        assertEquals("Nothing training", empty.skill); assertEquals("Fiofka · add skills in EVE", empty.detail); assertFalse(empty.training)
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

    @Test fun iskShortWithWhoseItIs() {
        assertEquals(IskWidgetText("1.3B", "ISK · Fiofka"), iskWidgetText(WidgetPilot(Pilot.Fiofka, wallet = 1_250_000_000.0)))
        assertEquals(IskWidgetText("750k", "ISK · Decxus"), iskWidgetText(WidgetPilot(Pilot.Decxus, wallet = 750_000.0)))
        assertEquals(IskWidgetText("—", "Fiofka · wallet not shared"), iskWidgetText(WidgetPilot(Pilot.Fiofka, walletDenied = true)))
        assertEquals(IskWidgetText("—", "Fiofka · not synced yet"), iskWidgetText(WidgetPilot(Pilot.Fiofka)))
        assertEquals("No pilot flying", iskWidgetText(null).detail)
    }

    @Test fun summaryReadsShipPlaceAndSync() {
        val p = WidgetPilot(Pilot.Fiofka, listOf(gunnery, mining), names, wallet = 1_250_000_000.0, shipType = "Venture", shipName = "Gas runner",
            system = "Perimeter", sec = .95, docked = false, syncedAt = now - 3 * 60_000)
        val t = summaryWidgetText(p, now)
        assertEquals("Fiofka", t.name); assertEquals("synced 3 min ago", t.synced)
        assertEquals("Gunnery IV", t.skill.skill); assertEquals("1.3B ISK", t.isk)
        assertEquals("Ship: Venture “Gas runner”", t.ship); assertEquals("Perimeter (1.0) · In space", t.place)
        // A ship named after its type reads once; docked says so.
        val docked = summaryWidgetText(p.copy(shipName = "Venture", docked = true, sec = null), now)
        assertEquals("Ship: Venture", docked.ship); assertEquals("Perimeter · Docked", docked.place)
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

    @Test fun shipAndPlaceAreLabelled() {
        assertEquals("Ship: Venture “gisso”", shipLabel("Venture", "gisso"))
        // The type's name not known yet: the custom name still says it is a ship.
        assertEquals("Ship: “gisso”", shipLabel(null, " gisso "))
        assertEquals("Ship: Venture", shipLabel("Venture", ""))
        assertEquals("Ship not shared", shipLabel(null, "  "))
        assertEquals("Gicodel (0.9) · Docked", placeLabel("Gicodel", .9, true))
        assertEquals("Tama (0.3) · In space", placeLabel("Tama", .3, false))
        assertEquals("Gicodel (0.9)", placeLabel("Gicodel", .9, null))
        assertEquals("Location not shared", placeLabel(null, .9, true))
    }

    @Test fun summarySaysWhatIsNotShared() {
        val t = summaryWidgetText(WidgetPilot(Pilot.Decxus, walletDenied = true), now)
        assertEquals("Wallet not shared", t.isk); assertEquals("Ship not shared", t.ship); assertEquals("Location not shared", t.place); assertEquals("", t.synced)
        assertEquals("ISK not synced yet", summaryWidgetText(WidgetPilot(Pilot.Decxus), now).isk)
        assertEquals("No pilot flying", summaryWidgetText(null, now).name)
    }
}
