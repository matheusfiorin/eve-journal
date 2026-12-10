package com.echelon.eve.fly.clones

import com.echelon.eve.core.model.Skill
import com.echelon.eve.core.model.Skills
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** The jump clone cooldown: 24 hours less one per level of Infomorph Synchronizing, as the web's nextJump. */
class ClonesCooldownTest {
    private val jump = "2026-12-01T10:00:00Z"
    private val at = Instant.parse(jump).toEpochMilli()
    private val hour = 3_600_000L

    @Test fun eachLevelOfInfomorphSynchronizingTakesAnHourOff() {
        assertEquals(at + 24 * hour, cloneJumpReadyAt(jump, 0))
        assertEquals(at + 21 * hour, cloneJumpReadyAt(jump, 3))
        assertEquals(at + 19 * hour, cloneJumpReadyAt(jump, 5))
        assertEquals(at + 19 * hour, cloneJumpReadyAt(jump, 9)) // never past level V
    }

    @Test fun noOrUnreadableLastJumpHasNoCooldown() {
        assertNull(cloneJumpReadyAt(null, 5))
        assertNull(cloneJumpReadyAt("yesterday", 5))
        assertEquals("Ready", cloneCooldownText(null, at))
    }

    @Test fun theLineCountsDownAndTurnsReady() {
        val ready = at + 19 * hour
        assertEquals("19h 0m remaining", cloneCooldownText(ready, at))
        assertEquals("3h 12m remaining", cloneCooldownText(ready, ready - 3 * hour - 12 * 60_000))
        assertEquals("1m remaining", cloneCooldownText(ready, ready - 1)) // rounded up: never "0m"
        assertEquals("59m remaining", cloneCooldownText(ready, ready - 59 * 60_000))
        assertEquals("Ready", cloneCooldownText(ready, ready))
        assertEquals("Ready", cloneCooldownText(ready, ready + hour))
    }

    @Test fun readsTheActiveLevel() {
        val skills = Skills(skills = listOf(Skill(INFOMORPH_SYNCHRONIZING, trainedLevel = 4, activeLevel = 2), Skill(3300, 5, 5)))
        assertEquals(2, skills.levelOf(INFOMORPH_SYNCHRONIZING))
        assertEquals(0, Skills().levelOf(INFOMORPH_SYNCHRONIZING))
        assertEquals(0, (null as Skills?).levelOf(INFOMORPH_SYNCHRONIZING))
    }
}
