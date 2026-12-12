package com.echelon.eve.fly

import com.echelon.eve.ui.components.EchelonPage
import com.echelon.eve.ui.theme.Layout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.data.PilotState
import com.echelon.eve.core.model.Operation
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.theme.Spacing

/**
 * A Fly screen's frame: an [EchelonPage] whose blocks sit [Layout.blockGap] apart, until each screen is built from
 * PageSections (Paparazzi's tall pages pass scroll = false).
 */
@Composable
fun FlyPage(modifier: Modifier = Modifier, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) =
    EchelonPage(modifier, scroll, gap = Layout.blockGap, content = content)

/** Pull-to-refresh for a pilot's list screen: whether a sync runs, and how to ask for one. */
@Immutable
data class PilotRefresh(val refreshing: Boolean, val refresh: () -> Unit)

/**
 * Pull-to-refresh as the hubs have it: asks the shell's sync (the Worker reads ESI again). A route that reloads when
 * the pilots change (they all key their LaunchedEffect on them) then shows the new data by itself. Null without the
 * app container (previews, screenshots).
 */
@Composable
fun rememberPilotRefresh(): PilotRefresh? {
    val container = LocalAppContainer.current ?: return null
    val syncing = container.sync.state.collectAsStateWithLifecycle().value.syncing
    return PilotRefresh(syncing) { container.sync.refresh(force = true) }
}

/** Whose data the screen shows: the two wing pilots as chips. */
@Composable
fun PilotPicker(selected: Pilot, onSelect: (Pilot) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Pilot.entries.forEach { p -> ChoiceChip(p.displayName, selected = p == selected, onClick = { onSelect(p) }) }
    }
}

/**
 * Why one pilot's ESI-backed field has nothing to show, in the web's words: not connected here (and not shared), the
 * scope not granted (Reconnect in Settings), not synced yet, or the sync's error. Null when there is data.
 */
fun missing(state: PilotState?, op: Operation?, what: String, sharedByWing: Boolean = false): String? {
    if (sharedByWing) return null
    val name = state?.name ?: "This pilot"
    return when {
        state == null || (!state.connected && state.private == null) -> "$name does not share $what with the wing yet. They turn it on when connecting on their own phone."
        state.problem != null && state.private == null -> state.problem.message
        op == null -> "Not synced yet. Pull down on a tab’s hub to sync."
        op.permission == false -> "$name has not allowed Echelon to read $what. Reconnect them in Settings to grant it."
        op.error != null && !op.hasValue -> "EVE did not answer for $what: ${op.error}"
        !op.hasValue -> "Nothing to show yet."
        else -> null
    }
}
