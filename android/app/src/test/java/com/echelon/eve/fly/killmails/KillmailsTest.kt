package com.echelon.eve.fly.killmails

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The killmail viewer's data: the Worker's summaries (worker/pilotdata.js) and an ESI killmail, as the screen reads them. */
class KillmailsTest {
    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    // As the Worker stores them: losses and kills, newest first in each.
    private val stored = obj(
        """{"losses":[{"id":2,"hash":"b","time":"2026-11-13T00:00:00Z","ship":605,"system":30000142,"attackers":1,"corp":98999902,"damage":2600}],
           "kills":[{"id":4,"hash":"d","time":"2026-11-14T00:00:00Z","ship":670,"system":30000142,"attackers":2,"corp":1000125,"character_id":9000000005,"dealt":10,"flew":587},
                    {"id":1,"hash":"a","time":"2026-11-12T00:00:00Z","ship":16236,"system":30002187,"attackers":2,"corp":98999901,"damage":4200,
                     "character_id":9000000101,"corporation_id":98999902,"alliance_id":99000001,"dealt":3100,"flew":587,"final":true}],
           "seen":[3],"wait":[]}""",
    )

    @Test fun `kills and losses make one list, newest first`() {
        val refs = parseKillmailRefs(stored)
        assertEquals(listOf(4L, 2L, 1L), refs.map { it.id })
        assertEquals(listOf(KillRole.Kill, KillRole.Loss, KillRole.Kill), refs.map { it.role })
        val kill = refs.last()
        assertEquals("a", kill.hash)
        assertEquals(9000000101L, kill.victimId)
        assertEquals(98999902L, kill.victimCorpId)
        assertEquals(99000001L, kill.victimAllianceId)
        assertEquals(3100L, kill.dealt)
        assertEquals(587L, kill.flownTypeId)
        assertTrue(kill.finalBlow)
        assertFalse(refs.first().finalBlow)
        val loss = refs[1]
        assertEquals(2600L, loss.damageTaken)
        assertEquals(98999902L, loss.finalCorpId)
        assertNull(loss.dealt)
    }

    @Test fun `a value synced before kills were kept lists the losses alone`() {
        val refs = parseKillmailRefs(obj("""{"losses":[{"id":2,"hash":"b","time":"t","ship":605,"system":1,"attackers":1},{"hash":"no id"}],"seen":[1,3]}"""))
        assertEquals(listOf(2L), refs.map { it.id })
        assertTrue(parseKillmailRefs(obj("{}")).isEmpty())
    }

    @Test fun `the filter keeps the right role`() {
        val refs = parseKillmailRefs(stored)
        assertEquals(3, refs.count { KillFilter.All.keeps(it.role) })
        assertEquals(listOf(4L, 1L), refs.filter { KillFilter.Kills.keeps(it.role) }.map { it.id })
        assertEquals(listOf(2L), refs.filter { KillFilter.Losses.keeps(it.role) }.map { it.id })
    }

    @Test fun `rows name the final blow on a loss and the victim on a kill`() {
        val names = mapOf(605L to "Heron", 30000142L to "Jita", 98999902L to "E2E Opponents", 9000000101L to "E2E Victim", 16236L to "Coercer")
        val rows = rowsFor(parseKillmailRefs(stored), names).associateBy { it.ref.id }
        assertEquals("Heron", rows.getValue(2).shipName)
        assertEquals("E2E Opponents", rows.getValue(2).counterpart)
        assertEquals("E2E Victim · E2E Opponents", rows.getValue(1).counterpart)
        assertEquals("System 30002187", rows.getValue(1).systemName)
        assertEquals("Pilot 9000000005", rows.getValue(4).counterpart)
        assertEquals("Ship 670", rows.getValue(4).shipName)
    }

    @Test fun `inventory flags map to slot groups`() {
        assertEquals(Slot.Low, slotOf(11)); assertEquals(Slot.Low, slotOf(18))
        assertEquals(Slot.Mid, slotOf(19)); assertEquals(Slot.Mid, slotOf(26))
        assertEquals(Slot.High, slotOf(27)); assertEquals(Slot.High, slotOf(34))
        assertEquals(Slot.Rig, slotOf(92)); assertEquals(Slot.Subsystem, slotOf(125))
        assertEquals(Slot.Drones, slotOf(87)); assertEquals(Slot.Fighters, slotOf(158)); assertEquals(Slot.Fighters, slotOf(159))
        assertEquals(Slot.Implants, slotOf(89)); assertEquals(Slot.Implants, slotOf(88))
        assertEquals(Slot.Cargo, slotOf(5)); assertEquals(Slot.Cargo, slotOf(134)); assertEquals(Slot.Cargo, slotOf(155))
        assertEquals(Slot.Service, slotOf(164)); assertEquals(Slot.Other, slotOf(0))
    }

    // An ESI killmail: two attackers (the pilot with the most damage and the final blow), an NPC, items fitted, in cargo,
    // in a container, and the same charge split across two lines.
    private val esi = obj(
        """{"killmail_id":1,"killmail_time":"2026-11-12T00:00:00Z","solar_system_id":30002187,
           "victim":{"character_id":9000000101,"corporation_id":98999902,"alliance_id":99000001,"ship_type_id":16236,"damage_taken":4500,
             "items":[{"item_type_id":5003,"flag":19,"quantity_destroyed":1,"singleton":0},
                      {"item_type_id":5006,"flag":92,"quantity_dropped":1,"singleton":0},
                      {"item_type_id":34,"flag":5,"quantity_dropped":1200,"singleton":0},
                      {"item_type_id":34,"flag":5,"quantity_destroyed":300,"singleton":0},
                      {"item_type_id":3467,"flag":5,"quantity_destroyed":1,"singleton":0,
                       "items":[{"item_type_id":35,"flag":0,"quantity_dropped":50,"singleton":0}]},
                      {"item_type_id":5004,"flag":27,"quantity_destroyed":1,"singleton":0},
                      {"item_type_id":9,"flag":27,"singleton":0}]},
           "attackers":[{"corporation_id":98999902,"character_id":9000000102,"ship_type_id":587,"weapon_type_id":3001,"damage_done":1100,"final_blow":false,"security_status":-2.0},
                        {"faction_id":500001,"ship_type_id":23707,"damage_done":300,"final_blow":false},
                        {"character_id":2124810474,"corporation_id":98999901,"ship_type_id":587,"weapon_type_id":587,"damage_done":3100,"final_blow":true,"security_status":1.2}]}""",
    )

    @Test fun `a killmail sorts attackers by damage and groups items by slot`() {
        val km = parseKillmail(esi)!!
        assertEquals(1L, km.id)
        assertEquals(listOf(2124810474L, 9000000102L, null), km.attackers.map { it.characterId })
        assertEquals(2124810474L, km.finalBlow?.characterId)
        assertEquals(4500L, km.totalDamage)
        assertEquals(listOf(Slot.High, Slot.Mid, Slot.Rig, Slot.Cargo), km.bySlot.map { it.first })
        val cargo = km.bySlot.first { it.first == Slot.Cargo }.second
        val trit = cargo.single { it.typeId == 34L }
        assertEquals(300L, trit.destroyed); assertEquals(1200L, trit.dropped)
        val inside = cargo.single { it.typeId == 35L }
        assertTrue(inside.inContainer); assertEquals(50L, inside.dropped)
        assertFalse(km.items.any { it.typeId == 9L })
        assertEquals(1 + 300 + 1 + 1L, km.destroyedCount)
        assertEquals(1 + 1200 + 50L, km.droppedCount)
        assertTrue(km.ids.containsAll(listOf(30002187L, 16236L, 9000000101L, 98999902L, 99000001L, 500001L, 23707L, 3001L, 34L, 35L, 3467L)))
    }

    @Test fun `a blueprint copy keeps its own line and is marked as a copy`() {
        val km = parseKillmail(obj(
            """{"killmail_id":2,"killmail_time":"2026-11-12T00:00:00Z","solar_system_id":30002187,
               "victim":{"ship_type_id":16236,"damage_taken":10,
                 "items":[{"item_type_id":999,"flag":5,"quantity_dropped":1,"singleton":2},
                          {"item_type_id":999,"flag":5,"quantity_destroyed":1,"singleton":1},
                          {"item_type_id":999,"flag":5,"quantity_dropped":1,"singleton":2}]},
               "attackers":[{"faction_id":500001,"damage_done":10,"final_blow":true}]}""",
        ))!!
        val (copies, originals) = km.items.partition { it.isCopy }
        assertEquals(2L, copies.single().dropped)
        assertEquals(1L, originals.single().destroyed)
        assertFalse(parseKillmail(esi)!!.items.any { it.isCopy })
    }

    @Test fun `a killmail without a victim ship is not read`() {
        assertNull(parseKillmail(obj("""{"killmail_id":1,"victim":{},"attackers":[]}""")))
        assertNull(parseKillmail(obj("""{"killmail_id":1}""")))
    }

    @Test fun `the detail names attackers, marks the pilot and the final blow, and shares the damage`() {
        val km = parseKillmail(esi)!!
        val ref = parseKillmailRefs(stored).first { it.id == 1L }
        val names = mapOf(16236L to "Coercer", 30002187L to "Amarr", 9000000101L to "E2E Victim", 98999902L to "E2E Opponents",
            2124810474L to "Fiofka", 98999901L to "E2E Test Corporation", 587L to "Rifter", 500001L to "Caldari State", 34L to "Tritanium")
        val ui = buildDetail(ref, km, names, pilotId = 2124810474L)
        assertEquals("Coercer", ui.shipName)
        assertEquals("Amarr", ui.systemName)
        assertEquals("E2E Victim", ui.victimName)
        assertEquals("E2E Opponents · Alliance 99000001", ui.victimAffiliation)
        val first = ui.attackers.first()
        assertEquals("Fiofka", first.name)
        assertTrue(first.isPilot); assertTrue(first.attacker.finalBlow)
        assertNull("a weapon that is the ship itself is not repeated", first.weaponName)
        assertEquals(3100f / 4500f, first.share, 0.0001f)
        assertEquals("Caldari State", ui.attackers.last().name)
        assertEquals("Ship 23707", ui.attackers.last().shipName)
        assertEquals("Type 3001", ui.attackers[1].weaponName)
        assertFalse(ui.attackers[1].isPilot)
        val cargo = ui.slots.first { it.first == Slot.Cargo }.second
        assertEquals(listOf("Tritanium", "Type 3467", "Type 35"), cargo.map { it.name })
    }

    @Test fun `a killmail with no damage still shares without dividing by zero`() {
        val km = parseKillmail(obj("""{"killmail_id":5,"victim":{"ship_type_id":670},"attackers":[{"character_id":7,"damage_done":0,"final_blow":true}]}"""))!!
        val ui = buildDetail(parseKillmailRefs(stored).first(), km, emptyMap(), pilotId = null)
        assertEquals(0f, ui.attackers.single().share, 0f)
        assertEquals("Pilot 7", ui.attackers.single().name)
        assertEquals("Unknown", ui.victimName)
        assertTrue(ui.slots.isEmpty())
    }
}
