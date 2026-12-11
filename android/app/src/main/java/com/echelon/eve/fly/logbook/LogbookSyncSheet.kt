package com.echelon.eve.fly.logbook

import android.content.ContentResolver
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.AppContainer
import com.echelon.eve.core.logbook.JournalCalls
import com.echelon.eve.core.logbook.Logbook
import com.echelon.eve.core.logbook.LogbookStore
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * "Logbook sync & backup", the website's Backup card for the phone: the sync switch and its status, Sync now, Export
 * backup (entries and the wing's goals, the website's v1 file), Restore or merge a backup (Merge by default; Replace
 * everything asks again), and, when the journal could not be read, Save raw recovery file. Files go through the Storage
 * Access Framework, so the person picks where they live; nothing is shared from here.
 */
@Composable
fun LogbookSyncSheet(logbook: Logbook, onDismiss: () -> Unit) {
    // The application's context, never the Activity's: work in the app's scope can outlive the screen.
    val appContext = LocalContext.current.applicationContext
    val resolver = remember(appContext) { appContext.contentResolver }
    val app = LocalAppContainer.current
    val status by logbook.sync.status.collectAsStateWithLifecycle()
    val state by logbook.store.state.collectAsStateWithLifecycle()
    val local = rememberCoroutineScope()
    // Changes run in the app's scope, so closing the sheet never cuts a sync, an import or a file write short.
    val work: CoroutineScope = app?.scope ?: local
    val zone = remember { ZoneId.systemDefault() }
    var note by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var picked by remember { mutableStateOf<Picked?>(null) }
    var confirming by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    // The goals read for the export whose file is being picked (null goals: the person chose to save without them).
    var exportGoals by remember { mutableStateOf<ExportGoals?>(null) }
    var askNoGoals by remember { mutableStateOf(false) }
    // Whether the sheet is still showing: an outcome that arrives after it closed is shown as a toast instead.
    val showing = remember { AtomicBoolean(true) }
    DisposableEffect(Unit) {
        showing.set(true)
        onDispose { showing.set(false) }
    }

    LaunchedEffect(logbook) { quietly { logbook.sync.refresh() } }

    fun tell(outcome: Pair<String, Boolean>) {
        if (showing.get()) note = outcome else Toast.makeText(appContext, outcome.first, Toast.LENGTH_LONG).show()
    }

    // Runs [step] with the buttons disabled; a failure (the rules engine's limits, a full disk) becomes a note, never a crash.
    fun busy(scope: CoroutineScope = work, step: suspend () -> Unit) {
        working = true
        scope.launch {
            try {
                step()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tell(LogbookBackupWords.wentWrong(e.message) to true)
            } finally {
                working = false
            }
        }
    }

    val today = { LocalDate.now(zone) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LogbookBackupFiles.MIME)) { uri ->
        val chosen = exportGoals
        exportGoals = null
        if (uri != null) busy {
            val text = withContext(Dispatchers.Default) { logbook.store.backupText() }
            if (text == null) {
                tell(LogbookBackupWords.EXPORT_LOCKED to true)
            } else {
                // The goals read before the file was picked; read again if the sheet was rebuilt while the picker was open.
                val goals = if (chosen != null) chosen.goals else wingGoals(app)
                val file = withContext(Dispatchers.Default) { if (goals != null) LogbookBackupFiles.withGoals(text, goals) else BackupFile(text, 0) }
                tell(if (writeBytes(resolver, uri, file.text.toByteArray(Charsets.UTF_8))) LogbookBackupWords.exported(goals?.let { file.goals }) to false
                    else LogbookBackupWords.NOT_SAVED to true)
            }
        }
    }
    // Reads the wing's goals first, so a file that would be missing them is only saved once the person says so.
    fun startExport() {
        note = null
        busy(local) {
            val goals = wingGoals(app)
            if (goals == null) askNoGoals = true else {
                exportGoals = ExportGoals(goals)
                exporter.launch(LogbookBackupFiles.backupName(today()))
            }
        }
    }
    fun exportWithoutGoals() {
        askNoGoals = false
        exportGoals = ExportGoals(null)
        busy(local) { exporter.launch(LogbookBackupFiles.backupName(today())) }
    }

    val recoverer = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LogbookBackupFiles.MIME)) { uri ->
        if (uri != null) busy {
            // The file's bytes as they are, so bytes that aren't valid text (often why it can't be read) are kept too.
            val raw = logbook.store.rawBytes()
            tell(when {
                raw == null -> LogbookBackupWords.NO_RAW to true
                writeBytes(resolver, uri, raw) -> LogbookBackupWords.RECOVERED to false
                else -> LogbookBackupWords.NOT_SAVED to true
            })
        }
    }
    fun startRecovery() {
        note = null
        busy(local) {
            if (logbook.store.rawBytes() == null) tell(LogbookBackupWords.NO_RAW to true)
            else recoverer.launch(LogbookBackupFiles.recoveryName(today()))
        }
    }

    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) busy {
            when (val read = readBytes(resolver, uri)) {
                Read.TooBig -> tell(LogbookBackupWords.TOO_BIG to true)
                Read.Failed -> tell(LogbookBackupWords.NOT_READ to true)
                is Read.Content -> {
                    val text = withContext(Dispatchers.Default) { LogbookBackupFiles.decode(read.bytes) }
                    when (val p = withContext(Dispatchers.Default) { logbook.store.importPreview(text) }) {
                        is JournalCalls.Checked.Refused -> tell(LogbookRestoreWords.failed(p.message) to true)
                        is JournalCalls.Checked.Ok -> { picked = Picked(text, p.value); note = null }
                    }
                }
            }
        }
    }

    fun finish(merged: Boolean) {
        val file = picked ?: return
        confirming = false
        busy {
            val out = withContext(Dispatchers.Default) { if (merged) logbook.store.import(file.text) else logbook.store.replace(file.text) }
            picked = null
            tell(when (out) {
                is LogbookStore.Outcome.Done -> LogbookRestoreWords.done(out.message, merged, logbook.sync.status.value.on) to false
                is LogbookStore.Outcome.Refused -> LogbookRestoreWords.failed(out.message) to true
            })
        }
    }

    val ui = LogbookSyncUi(
        sync = LogbookSyncWords.line(status, state.locked, zone),
        locked = state.locked,
        problem = state.problem,
        restore = picked?.let { LogbookRestoreWords.of(it.preview, status.on) },
        note = note?.first,
        noteError = note?.second ?: false,
        working = working,
    )
    val actions = LogbookSyncActions(
        setOn = { on -> note = null; work.launch { quietly { logbook.sync.setOn(on) } } },
        syncNow = { work.launch { quietly { logbook.sync.sync() } } },
        export = { startExport() },
        restore = { note = null; busy(local) { opener.launch(arrayOf(LogbookBackupFiles.MIME, "*/*")) } },
        recover = { startRecovery() },
        merge = { finish(merged = true) },
        replace = { confirming = true },
        cancelRestore = { picked = null; confirming = false },
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Echelon.colors.surface1) {
        LogbookSyncContent(ui, actions, Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter).padding(bottom = Spacing.xxl))
    }

    val restore = ui.restore
    if (confirming && restore != null) {
        AlertDialog(onDismissRequest = { confirming = false }, containerColor = Echelon.colors.surface2,
            title = { Text(restore.confirmTitle) },
            text = { Text(restore.confirmText) },
            confirmButton = { PrimaryButton(LogbookRestoreWords.CONFIRM_REPLACE, { finish(merged = false) }) },
            dismissButton = { LinkButton(LogbookRestoreWords.KEEP, { confirming = false }, tone = Tone.Neutral) })
    }
    if (askNoGoals) {
        AlertDialog(onDismissRequest = { askNoGoals = false }, containerColor = Echelon.colors.surface2,
            title = { Text(LogbookBackupWords.NO_GOALS_TITLE) },
            text = { Text(LogbookBackupWords.NO_GOALS_TEXT) },
            confirmButton = { PrimaryButton(LogbookBackupWords.TRY_AGAIN, { askNoGoals = false; startExport() }) },
            dismissButton = { LinkButton(LogbookBackupWords.SAVE_WITHOUT_GOALS, { exportWithoutGoals() }, tone = Tone.Neutral) })
    }
}

/** The wing's goals read for an export; [goals] is null when the person chose to save the file without them. */
private class ExportGoals(val goals: List<JsonObject>?)

/** A backup file that was picked and previewed, waiting for Merge or Replace everything. */
private class Picked(val text: String, val preview: LogbookStore.ImportPreview)

private sealed interface Read {
    class Content(val bytes: ByteArray) : Read
    data object TooBig : Read
    data object Failed : Read
}

/** Runs [step]; a failure is left for the status line (the sync reports its own errors), never a crash. */
private suspend fun quietly(step: suspend () -> Unit) {
    try { step() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
}

/**
 * The wing's goals as the website keeps them, pulled fresh from the journal with a connected pilot's session (goals
 * belong to the wing, so any pilot's session reads them); null when the whole set can't be read (no pilot connected, no
 * network, too slow, more pages than [WingGoals.MAX_PAGES]).
 */
private suspend fun wingGoals(app: AppContainer?): List<JsonObject>? {
    if (app == null) return null
    val token = (listOfNotNull(app.selectedPilot.value) + Pilot.entries).firstNotNullOfOrNull { app.sessions.token(it.id) } ?: return null
    return try {
        withTimeout(GOALS_TIMEOUT) { WingGoals.read { since -> app.api.journalPull(token, since) } }
    } catch (_: TimeoutCancellationException) { null } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}

private const val GOALS_TIMEOUT = 8_000L

private suspend fun writeBytes(resolver: ContentResolver, uri: Uri, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
    // "wt" truncates a file being replaced; a provider that doesn't take it gets the plain mode.
    val stream = try { resolver.openOutputStream(uri, "wt") } catch (_: Exception) { null }
        ?: try { resolver.openOutputStream(uri) } catch (_: Exception) { null }
    try { stream?.use { it.write(bytes) } != null } catch (_: Exception) { false }
}

private suspend fun readBytes(resolver: ContentResolver, uri: Uri): Read = withContext(Dispatchers.IO) {
    try {
        val input = resolver.openInputStream(uri) ?: return@withContext Read.Failed
        input.use {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > LogbookBackupFiles.MAX_BYTES) return@withContext Read.TooBig
            }
            Read.Content(out.toByteArray())
        }
    } catch (_: Exception) { Read.Failed }
}
