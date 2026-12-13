package com.echelon.eve.fly.logbook

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.logbook.SyncStatus
import com.echelon.eve.core.logbook.logbook
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.ui.components.SectionHeader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Settings, "Logbook sync" (the section the first-open notice points to): the sync switch and its status line, the same
 * as on the Logbook's sync sheet. The Settings screen calls this one line. Without the app (previews, screenshots) it
 * shows the default: on, waiting for the first sync.
 */
@Composable
fun LogbookSettingsSection() {
    val app = LocalAppContainer.current
    val zone = remember { ZoneId.systemDefault() }
    SectionHeader("Logbook sync")
    if (app == null) {
        LogbookSyncSwitchCard(LogbookSyncWords.line(SyncStatus(), locked = false, zone = zone), onSet = {})
        return
    }
    val logbook = remember(app) { app.logbook }
    val status by logbook.sync.status.collectAsStateWithLifecycle()
    val state by logbook.store.state.collectAsStateWithLifecycle()
    LaunchedEffect(logbook) { quietly { logbook.sync.refresh() } }
    // The app's scope: leaving Settings never cuts the sync that turning it on starts.
    LogbookSyncSwitchCard(LogbookSyncWords.line(status, state.locked, zone), onSet = { on -> app.scope.launch { quietly { logbook.sync.setOn(on) } } })
}

private suspend fun quietly(step: suspend () -> Unit) {
    try { step() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
}
