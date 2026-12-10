package com.echelon.eve.fly.alerts

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.SectionHeader
import com.echelon.eve.ui.motion.rememberHaptics
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing

/**
 * Settings, "Pilot alerts": one switch per kind, mail and calendar first, then colony extractors. Stateful wrapper over [PilotAlertSettingsCard]; the Settings screen
 * calls this one line. Turning a kind on asks for the notification permission on Android 13+.
 */
@Composable
fun PilotAlertSettingsSection() {
    val context = LocalContext.current
    val inspecting = androidx.compose.ui.platform.LocalInspectionMode.current
    val prefs = remember { if (inspecting) InMemoryPilotAlertPrefs() else SharedPilotAlertPrefs(context) }
    var on by remember { mutableStateOf(InboxAlertKind.entries.associateWith { prefs.enabled(it) }) }
    var extractor by remember { mutableStateOf(ExtractorAlertKind.entries.associateWith { prefs.enabled(it) }) }
    // No activity (previews, screenshots) means no permission launcher; the inspection flag never changes within a composition.
    val ask = if (inspecting) null else rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val haptics = rememberHaptics()
    SectionHeader("Pilot alerts", subtitle = "Checked every hour, with a network, even when the app is closed. Only on the phone the pilot signed in on: your wingmate never gets them.")
    fun askIfNeeded(value: Boolean) {
        haptics.select()
        if (value && android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) ask?.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    PilotAlertSettingsCard(on, { kind, value -> on = on + (kind to value); prefs.setEnabled(kind, value); askIfNeeded(value) },
        extractor, { kind, value -> extractor = extractor + (kind to value); prefs.setEnabled(kind, value); askIfNeeded(value) })
}

/** The pilot's alert switches: mail and calendar ([InboxAlertKind]), then colony extractors ([ExtractorAlertKind]). */
@Composable
fun PilotAlertSettingsCard(
    on: Map<InboxAlertKind, Boolean>,
    onSet: (InboxAlertKind, Boolean) -> Unit,
    extractor: Map<ExtractorAlertKind, Boolean> = emptyMap(),
    onExtractor: (ExtractorAlertKind, Boolean) -> Unit = { _, _ -> },
) {
    EchelonCard(padding = false) {
        InboxAlertKind.entries.forEachIndexed { i, kind ->
            if (i > 0) Hairline()
            AlertSwitch(kind.label, kind.summary, on[kind] ?: true) { onSet(kind, it) }
        }
        // The extractor rows show where the caller passes their state (Settings does); kinds it never set keep their default.
        if (extractor.isNotEmpty()) ExtractorAlertKind.entries.forEach { kind ->
            Hairline()
            AlertSwitch(kind.label, kind.summary, extractor[kind] ?: kind.onByDefault) { onExtractor(kind, it) }
        }
    }
}

@Composable
private fun AlertSwitch(label: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Echelon.colors
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 64.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = c.text)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        Switch(checked, null, colors = SwitchDefaults.colors(checkedTrackColor = c.accent))
    }
}
