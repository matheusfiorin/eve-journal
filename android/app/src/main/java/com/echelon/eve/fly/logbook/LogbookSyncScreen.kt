package com.echelon.eve.fly.logbook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing

/**
 * What the "Logbook sync & backup" sheet shows. [problem] is why the journal is locked (it could not be read), [restore]
 * the restore step for a file that was picked, [note] the outcome of the last export, restore or recovery.
 */
data class LogbookSyncUi(
    val sync: LogbookSyncLine,
    val locked: Boolean = false,
    val problem: String? = null,
    val restore: RestoreWords? = null,
    val note: String? = null,
    val noteError: Boolean = false,
    val working: Boolean = false,
)

/** The sheet's actions; each defaults to nothing so a snapshot renders the sheet without the app. */
class LogbookSyncActions(
    val setOn: (Boolean) -> Unit = {},
    val syncNow: () -> Unit = {},
    val export: () -> Unit = {},
    val restore: () -> Unit = {},
    val recover: () -> Unit = {},
    val merge: () -> Unit = {},
    /** Asks the second confirmation; the sheet replaces only once it is given. */
    val replace: () -> Unit = {},
    val cancelRestore: () -> Unit = {},
)

/** The sheet's content: the sync switch and status, then backup (export, restore or merge, recovery when locked). */
@Composable
fun LogbookSyncContent(ui: LogbookSyncUi, actions: LogbookSyncActions, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text("Logbook sync & backup", style = Echelon.type.screenTitle, color = c.text, modifier = Modifier.semantics { heading() })
        LogbookSyncSwitchCard(ui.sync, actions.setOn, onSyncNow = actions.syncNow.takeIf { ui.sync.on }, enabled = !ui.working)
        val restore = ui.restore
        if (restore != null) RestoreStep(restore, actions, enabled = !ui.working) else BackupCard(ui, actions)
        ui.note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = if (ui.noteError) c.danger else c.ok,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

/** The sync switch with the website's promise, the status line, and Sync now when [onSyncNow] is given (sync is on). */
@Composable
fun LogbookSyncSwitchCard(line: LogbookSyncLine, onSet: (Boolean) -> Unit, onSyncNow: (() -> Unit)? = null, enabled: Boolean = true) {
    val c = Echelon.colors
    val canSwitch = line.canSwitch && enabled
    EchelonCard(padding = false) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 64.dp).toggleable(line.on, enabled = canSwitch, role = Role.Switch, onValueChange = onSet)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f)) {
                Text(LogbookSyncWords.SWITCH, style = MaterialTheme.typography.titleSmall, color = c.text)
                Text(line.promise, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            }
            Switch(line.on, null, enabled = canSwitch, colors = SwitchDefaults.colors(checkedTrackColor = c.accent))
        }
        Hairline()
        Row(Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(line.status, style = MaterialTheme.typography.bodySmall, color = if (line.error) c.danger else c.textMuted,
                modifier = Modifier.weight(1f).padding(vertical = Spacing.sm).semantics { liveRegion = LiveRegionMode.Polite })
            if (onSyncNow != null && line.canSyncNow && enabled) LinkButton(LogbookBackupWords.SYNC_NOW, onSyncNow)
        }
    }
}

@Composable
private fun BackupCard(ui: LogbookSyncUi, actions: LogbookSyncActions) {
    val c = Echelon.colors
    EchelonCard(tone = if (ui.locked) Tone.Danger else Tone.Neutral) {
        Text("Backup", style = MaterialTheme.typography.titleSmall, color = c.text)
        Text("A backup file has your entries and the wing’s goals in the website’s format, and contains private notes. Restore it here or on the website.",
            style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        ui.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.danger) }
        val free = !ui.working && !ui.locked
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton(LogbookBackupWords.EXPORT, actions.export, Modifier.fillMaxWidth(), enabled = free)
            SecondaryButton(LogbookBackupWords.RESTORE, actions.restore, Modifier.fillMaxWidth(), enabled = free)
            if (ui.locked) PrimaryButton(LogbookBackupWords.RECOVER, actions.recover, Modifier.fillMaxWidth(), enabled = !ui.working)
        }
    }
}

/** The website's "Restore a backup" drawer: Merge is the default; Replace everything asks again before it deletes. */
@Composable
private fun RestoreStep(w: RestoreWords, actions: LogbookSyncActions, enabled: Boolean) {
    val c = Echelon.colors
    EchelonCard(tone = Tone.Warn) {
        Text(w.title, style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.semantics { heading() })
        Text(w.summary, style = MaterialTheme.typography.bodyMedium, color = c.text)
        Text(w.merge, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        w.goals?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMuted) }
        Text(w.replace, style = MaterialTheme.typography.bodySmall, color = c.danger)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            PrimaryButton(LogbookRestoreWords.MERGE, actions.merge, Modifier.fillMaxWidth(), enabled = enabled)
            SecondaryButton(LogbookRestoreWords.REPLACE, actions.replace, Modifier.fillMaxWidth(), enabled = enabled)
            LinkButton(LogbookRestoreWords.CANCEL, actions.cancelRestore, Modifier.align(Alignment.End), tone = Tone.Neutral)
        }
    }
}
