package com.echelon.eve.fly.fitting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fitting screen's words and figures (FittingText.kt), without Compose. */
class FittingScreenTest {
    @Test fun figuresReadLikeTheFittingWindow() {
        assertEquals("1,234", whole(1234.4))
        assertEquals("24.4", dpsText(24.38))
        assertEquals("1,234.5", dpsText(1234.46))
        assertEquals("743 m/s", speedText(742.6))
        assertEquals("12.3 HP/s", perSecond(12.34))
        assertEquals("850 m", distanceText(850.0))
        assertEquals("22.5 km", distanceText(22_500.0))
        assertEquals("150 km", distanceText(150_000.0))
        assertEquals("—", distanceText(Double.NaN))
    }

    @Test fun durationsArePreciseUnderAMinuteThenClockLike() {
        assertEquals("8.9 s", secondsText(8.94))
        assertEquals("3m 20s", secondsText(200.0))
        assertEquals("4m", secondsText(240.2))
        assertEquals("1h 5m", secondsText(3_905.0))
    }

    @Test fun resistsArePercentsClampedToTheirRange() {
        assertEquals("0%", percent(0.0))
        assertEquals("53%", percent(0.526))
        assertEquals("100%", percent(1.2))
        assertEquals("0%", percent(-0.1))
    }

    @Test fun capacitorSaysStableOrHowLongItLasts() {
        assertEquals("Stable at 62%", capacitorText(Capacitor(capacity = 375.0, stable = true, stableAt = 0.62)))
        assertEquals("Lasts 3m 20s", capacitorText(Capacitor(capacity = 375.0, use = 4.0, stable = false, stableAt = 0.0, lasts = 200.0)))
        assertEquals("Lasts 45.3 s", capacitorText(Capacitor(capacity = 375.0, use = 9.0, stable = false, stableAt = 0.0, lasts = 45.3)))
        assertEquals("Empty at once", capacitorText(Capacitor(capacity = 0.0, use = 2.0, stable = false, stableAt = 0.0, lasts = 0.0)))
        assertEquals("No capacitor", capacitorText(Capacitor(capacity = 0.0)))
        val rows = capacitor(Capacitor(capacity = 375.0, recharge = 187.5, peak = 5.0, use = 4.0, stable = false, stableAt = 0.0, lasts = 200.0))
        assertEquals(listOf("Capacitor", "Capacity", "Recharge time", "Modules use"), rows.map { it.label })
        assertTrue(rows[0].over)
        assertEquals("3m 8s", rows[2].value)
    }

    @Test fun offenseListsOnlyTheWeaponsTheFitCarries() {
        val rows = offense(Damage(turrets = WeaponGroup(3, 24.38, 120.0), dps = 24.38, volley = 120.0))
        assertEquals(listOf("Damage per second", "Volley", "Turrets"), rows.map { it.label })
        assertEquals("24.4 DPS", rows[0].value)
        assertEquals("3 fitted · volley 120", rows[2].supporting)
    }

    @Test fun defenseShowsEveryLayerAndOnlyTheRepairsThatRun() {
        val tank = Tank(shield = Layer(450.0, ByDamage(0.0, 0.2, 0.4, 0.5), 700.0), armor = Layer(1234.0, ByDamage(0.6, 0.35, 0.25, 0.1), null),
            repair = Repairs(armor = Rate(12.34, 20.0)))
        val l = layers(tank)
        assertEquals(listOf("Shield", "Armor", "Hull"), l.map { it.name })
        assertEquals("1,234 HP", l[1].hp)
        assertEquals("Immune", l[1].ehp)
        assertEquals(listOf("EM", "Therm", "Kin", "Exp"), l[0].resists.map { it.first })
        assertEquals(listOf("Armor repair"), repairs(tank).map { it.label })
        assertEquals("12.3 HP/s", repairs(tank)[0].value)
        assertEquals("1,234 EHP", ehpText(1234.0))
    }

    @Test fun fittingShowsUseOfTotalAndMarksWhatIsOver() {
        val m = meters(Resources(cpu = Use(212.5, 200.0), power = Use(30.0, 40.0)))
        assertEquals(listOf("CPU", "Powergrid"), m.map { it.label })
        assertEquals("212.5 / 200 tf", m[0].value)
        assertTrue(m[0].over); assertEquals(1f, m[0].fraction)
        assertFalse(m[1].over); assertEquals(0.75f, m[1].fraction)
        val slots = slotFigures(Slots(high = Use(3.0, 4.0), mid = Use(4.0, 3.0), low = Use(0.0, 2.0), turret = Use(3.0, 3.0)))
        assertEquals(listOf("High slots", "Mid slots", "Low slots", "Turret hardpoints"), slots.map { it.label })
        assertEquals("3 / 4", slots[0].value)
        assertTrue(slots[1].over)
    }

    @Test fun navigationAndTargetingUseEveUnits() {
        assertEquals(listOf("743 m/s", "8.9 s", "35 m", "5 AU/s", "1,067,000 kg"), navigation(Navigation(742.6, 1_067_000.0, 3.2, 8.94, 35.0, 5.0)).map { it.value })
        assertEquals(listOf("22.5 km", "660 mm", "5", "Ladar 12"), targeting(Targeting(22_500.0, 660.0, 5.0, Sensor("ladar", 12.0))).map { it.value })
        assertEquals("4.5 AU/s", navigation(Navigation(warp = 4.5))[3].value)
    }

    @Test fun modulesGroupByRackInFittingOrder() {
        val mods = listOf(
            ModuleStats(index = 2, type = 1, name = "Plate", slot = "low"), ModuleStats(index = 1, type = 2, name = "Gun B", slot = "high", state = "overload"),
            ModuleStats(index = 0, type = 3, name = "Gun A", slot = "high", state = "active"), ModuleStats(index = 3, type = 4, name = "Rig", slot = "rig"),
            ModuleStats(index = 4, type = 5, name = "AB", slot = "mid", state = "offline"),
        )
        val r = racks(mods)
        assertEquals(listOf("High slots", "Mid slots", "Low slots", "Rigs"), r.map { it.first })
        assertEquals(listOf("Gun A", "Gun B"), r[0].second.map { it.name })
        assertEquals(listOf("Active", "Overheated", "Offline", "Online"), listOf("active", "overload", "offline", "online").map(::stateLabel))
    }

    @Test fun eftOutcomesBecomePlainNotes() {
        assertEquals("EVE doesn’t know a ship called Rifterr.", eftNote(EftResult.UnknownShip("Rifterr")))
        assertTrue(eftNote(EftResult.NotEft)!!.startsWith("That text isn’t an EFT fit"))
        assertEquals("EVE’s data couldn’t be read; check the connection.", eftNote(EftResult.Offline))
        assertEquals("Left out: Foo, Bar", leftOutText(listOf("Foo", " Bar ", "Foo", "")))
        assertNull(leftOutText(emptyList()))
        assertEquals("2 items EVE couldn’t read are left out of the numbers.", missingText(2))
        assertNull(missingText(0))
    }

    @Test fun anEftReadBecomesTheScreenState() {
        val fit = ImportedFit("My Rifter", FitSpec(ship = 587), emptyList(), listOf("Mystery Module"), listOf(EftProblem(4, "garbage line", "unreadable")))
        val ui = fittingUi(EftResult.Read(fit), FitStats(ship = TypeRef(587, "Rifter")), FitSource.Pasted)
        assertEquals("Rifter", ui.shipName); assertEquals("My Rifter", ui.title)
        assertEquals(listOf("Mystery Module", "garbage line"), ui.leftOut)
        assertEquals(FitSource.Pasted, ui.source); assertNull(ui.note)
        val offline = fittingUi(EftResult.Read(fit), null, FitSource.Current)
        assertNull(offline.stats); assertEquals(eftNote(EftResult.Offline), offline.note)
        assertEquals(eftNote(EftResult.NotEft), fittingUi(EftResult.NotEft, null, FitSource.Pasted).note)
    }

    @Test fun onlyAnEftHeaderFillsThePasteBox() {
        assertTrue(looksLikeEft("\n[Rifter, My Rifter]\n200mm AutoCannon I"))
        assertFalse(looksLikeEft("Rifter x1"))
        assertFalse(looksLikeEft(""))
    }
}
