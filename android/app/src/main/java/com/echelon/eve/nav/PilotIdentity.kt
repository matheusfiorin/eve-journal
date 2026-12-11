package com.echelon.eve.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.data.PilotTitle
import com.echelon.eve.core.data.PilotTitles
import com.echelon.eve.core.data.pilotTitles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The pilot's title ("Veteran Industrialist") for the shell's own surfaces (the Pilot hub's card, the pilot chip),
 * told by the app's one [PilotTitles] from the skills the app already holds (the pilot's own snapshot, else the public
 * one), as the profile reads it. [PilotTitle.None] without an app container (previews, screenshots) or skills;
 * [PilotTitle.Loading] while the skill groups are unknown, asked again after [PilotTitles.RETRY_MS]. Callers show
 * nothing unless it is [PilotTitle.Known]. A new snapshot keeps the last answer on screen until the next one is told
 * (a memoised hit, so no flicker).
 */
@Composable
fun rememberPilotTitle(pilot: PilotState?): PilotTitle {
    val c = LocalAppContainer.current ?: return PilotTitle.None
    val skills = pilot?.let { it.private?.skills ?: it.public?.skills }
    val title by produceState<PilotTitle>(PilotTitle.Loading, c, skills) {
        while (true) {
            // Off the main thread: the planner engine's first start reads its script (as ProfileLoader does).
            val told = withContext(Dispatchers.Default) { c.pilotTitles.of(skills) }
            value = told
            if (told != PilotTitle.Loading) break
            delay(PilotTitles.RETRY_MS)
        }
    }
    return title
}
