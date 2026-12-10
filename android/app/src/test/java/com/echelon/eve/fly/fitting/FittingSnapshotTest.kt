package com.echelon.eve.fly.fitting

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.itembrowser.Group
import com.echelon.eve.fly.itembrowser.ItemRow
import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import com.echelon.eve.ui.theme.Spacing
import org.junit.Rule
import org.junit.Test

/**
 * The fitting screen: a brawling Rifter's numbers (a little over on powergrid), as changed here, one module's sheet (with
 * its charges listed), a drone's sheet, a new fit's empty racks, a module picker inside a group, and before any fit is read.
 */
class FittingSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi(tall = true)

    private val rifter = FitStats(
        ship = TypeRef(587, "Rifter"),
        slots = Slots(high = Use(3.0, 4.0), mid = Use(3.0, 3.0), low = Use(3.0, 3.0), rig = Use(2.0, 3.0), turret = Use(3.0, 3.0), launcher = Use(0.0, 2.0)),
        resources = Resources(cpu = Use(118.5, 130.0), power = Use(42.3, 41.0), calibration = Use(200.0, 400.0), bandwidth = Use(5.0, 5.0), droneBay = Use(5.0, 5.0)),
        tank = Tank(
            shield = Layer(527.0, ByDamage(0.0, 0.2, 0.4, 0.5), 727.0),
            armor = Layer(1290.0, ByDamage(0.6, 0.45, 0.35, 0.1), 2580.0),
            hull = Layer(350.0, ByDamage(0.33, 0.33, 0.33, 0.33), 522.0),
            ehp = 3829.0, hp = 2167.0, repair = Repairs(armor = Rate(24.0, 48.0)),
        ),
        damage = Damage(turrets = WeaponGroup(3, 118.4, 207.2), drones = WeaponGroup(1, 9.0, 36.0), dps = 127.4, volley = 243.2, split = ByDamage(52.0, 0.0, 25.4, 50.0)),
        capacitor = Capacitor(250.0, 125.0, 5.0, 7.9, -2.9, stable = false, stableAt = 0.0, lasts = 200.0),
        navigation = Navigation(speed = 1384.0, mass = 1_542_000.0, agility = 3.2, align = 6.8, sig = 35.0, warp = 5.0),
        targeting = Targeting(range = 22_500.0, scanRes = 660.0, maxTargets = 4.0, sensor = Sensor("ladar", 8.0)),
        modules = listOf(
            ModuleStats(0, 484, "150mm Light AutoCannon II", "high", "active", TypeRef(12608, "Hail S"), canActivate = true, canOverload = true),
            ModuleStats(1, 484, "150mm Light AutoCannon II", "high", "active", TypeRef(12608, "Hail S"), canActivate = true, canOverload = true),
            ModuleStats(2, 484, "150mm Light AutoCannon II", "high", "overload", TypeRef(12608, "Hail S"), canActivate = true, canOverload = true),
            ModuleStats(3, 12052, "5MN Quad LiF Restrained Microwarpdrive", "mid", "active", canActivate = true),
            ModuleStats(4, 3244, "Warp Disruptor II", "mid", "active", canActivate = true),
            ModuleStats(5, 527, "Stasis Webifier II", "mid", "offline", canActivate = true),
            ModuleStats(6, 3530, "Small Armor Repairer II", "low", "active", canActivate = true),
            ModuleStats(7, 11293, "200mm Steel Plates II", "low", "online"),
            ModuleStats(8, 519, "Gyrostabilizer II", "low", "online"),
        ),
        drones = listOf(DroneStats(2486, "Warrior II", qty = 1, flying = 1)),
        problems = listOf("Powergrid over by 1.3 MW"),
    )

    @Test fun aFitsNumbers() = paparazzi.echelon {
        FittingScreen(FittingUi("Brawler", "Rifter", rifter, source = FitSource.Pasted, leftOut = listOf("Nanite Repair Paste")), Pilot.Fiofka, {}, {}, {}, scroll = false)
    }

    @Test fun aModuleSheet() = paparazzi.echelon {
        val variants = listOf(TypeRef(486, "125mm Gatling AutoCannon I"), TypeRef(484, "150mm Light AutoCannon I"), TypeRef(2873, "150mm Light AutoCannon II"),
            TypeRef(13773, "Domination 150mm Light AutoCannon"), TypeRef(488, "200mm AutoCannon I"))
        Column(Modifier.padding(Spacing.gutter)) { ModuleOptions(rifter.modules[2].copy(type = 2873), OpenModule(2, variants), {}, {}, {}) }
    }

    @Test fun anEditedFit() = paparazzi.echelon {
        FittingScreen(FittingUi("Brawler", "Rifter", rifter, source = FitSource.Pasted, edited = true), Pilot.Fiofka, {}, {}, {}, scroll = false)
    }

    /** A Rifter just picked for a new fit: every rack empty, a drone bay with nothing in it. */
    private val newRifter = FitStats(
        ship = TypeRef(587, "Rifter"),
        slots = Slots(high = Use(0.0, 4.0), mid = Use(0.0, 3.0), low = Use(0.0, 3.0), rig = Use(0.0, 3.0), turret = Use(0.0, 3.0), launcher = Use(0.0, 2.0)),
        resources = Resources(cpu = Use(0.0, 130.0), power = Use(0.0, 41.0), calibration = Use(0.0, 400.0), bandwidth = Use(0.0, 5.0), droneBay = Use(0.0, 5.0)),
        tank = Tank(shield = Layer(450.0, ByDamage(0.0, 0.2, 0.4, 0.5), 690.0), armor = Layer(350.0, ByDamage(0.5, 0.35, 0.25, 0.1), 530.0),
            hull = Layer(350.0, ByDamage(0.33, 0.33, 0.33, 0.33), 522.0), ehp = 1742.0, hp = 1150.0),
        capacitor = Capacitor(250.0, 125.0, 5.0),
        navigation = Navigation(speed = 350.0, mass = 1_067_000.0, agility = 3.2, align = 4.7, sig = 35.0, warp = 5.0),
        targeting = Targeting(range = 22_500.0, scanRes = 660.0, maxTargets = 4.0, sensor = Sensor("ladar", 8.0)),
    )

    @Test fun aNewFitWithEmptySlots() = paparazzi.echelon {
        FittingScreen(FittingUi(shipName = "Rifter", stats = newRifter, source = FitSource.New), Pilot.Fiofka, {}, {}, {}, scroll = false)
    }

    @Test fun aModulePickerInAGroup() = paparazzi.echelon {
        val groups = listOf(Group(46, "Propulsion Module", 7, listOf(12052L, 5973L)), Group(38, "Shield Extender", 7, listOf(380L)))
        val items = listOf(ItemRow(12052, "1MN Afterburner I", 46), ItemRow(12054, "1MN Afterburner II", 46), ItemRow(5973, "5MN Microwarpdrive I", 46))
        Column(Modifier.padding(Spacing.gutter)) {
            PickerContent(PickerUi(PickKind.Module, "mid", groups, 46, "Propulsion Module", items, note = "That module goes in a high slot."), FitEditActions())
        }
    }

    @Test fun aModuleSheetWithItsCharges() = paparazzi.echelon {
        val charges = listOf(TypeRef(185, "EMP S"), TypeRef(12608, "Hail S"), TypeRef(195, "Phased Plasma S"))
        Column(Modifier.padding(Spacing.gutter)) { ModuleOptions(rifter.modules[0], OpenModule(0, emptyList(), charges = charges, showCharges = true), {}, {}, {}) }
    }

    @Test fun aDroneSheet() = paparazzi.echelon {
        Column(Modifier.padding(Spacing.gutter)) { DroneOptions(DroneStats(2486, "Warrior II", qty = 3, flying = 2), {}, {}, {}) }
    }

    @Test fun noFitYet() = paparazzi.echelon {
        FittingScreen(FittingUi(note = "No fit has synced yet."), Pilot.Fiofka, {}, {}, {}, scroll = false)
    }
}
