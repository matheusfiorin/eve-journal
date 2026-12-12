package com.echelon.eve.fly.wing

import org.junit.Assert.assertEquals
import org.junit.Test

class EndSessionPromptTest {
    @Test fun theDialogSaysWhatEndsAndThatItEndsForBoth() {
        assertEquals("End Gas huffing?" to "126M ISK over 4 sites. It ends for both pilots.", endSessionPrompt("Gas huffing", 126_000_000L, 4))
        assertEquals("End Gas huffing in Tama?" to "12.5M ISK over 1 site. It ends for both pilots.", endSessionPrompt("Gas huffing in Tama", 12_500_000L, 1))
    }

    @Test fun aSessionWithNoSitesSaysWhatItHasSoFar() {
        assertEquals("End Ratting?" to "0 ISK so far. It ends for both pilots.", endSessionPrompt("Ratting", 0L, 0))
    }
}
