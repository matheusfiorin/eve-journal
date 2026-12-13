package com.echelon.eve.fly.timers

import com.echelon.eve.core.wing.WingTimer
import org.junit.Assert.assertEquals
import org.junit.Test

class RemovePromptTest {
    private fun timer(label: String, shared: Boolean, kind: String = "gas") = WingTimer(id = "t", kind = kind, label = label, startedAt = 0, durationMs = 60_000, owner = 1, shared = shared)

    @Test fun aSharedTimerSaysTheWingmateLosesItToo() {
        assertEquals("Remove ‘Gas site’?" to "It is removed for your wingmate too.", removePrompt(timer("Gas site", shared = true)))
    }

    @Test fun aPrivateTimerSaysItCannotBeUndone() {
        assertEquals("Remove ‘Wreck’?" to "It is only on your devices. This can’t be undone.", removePrompt(timer("Wreck", shared = false, kind = "despawn")))
    }

    @Test fun anUnlabelledTimerIsNamedByItsKind() {
        assertEquals("Remove ‘Cyno’?", removePrompt(timer("", shared = true, kind = "cyno")).first)
    }
}
