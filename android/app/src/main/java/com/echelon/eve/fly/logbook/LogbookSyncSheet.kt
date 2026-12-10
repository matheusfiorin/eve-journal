package com.echelon.eve.fly.logbook

import android.content.Context
import android.net.Uri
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

/**
 * "Logbook sync & backup", the website's Backup card for the phone: the sync switch and its status, Sync now, Export
 * backup (entries and the wing's goals, the website's v1 file), Restore or merge a backup (Merge by default; Replace
 * everything asks again), and, when the journal could not be read, Save raw recovery file. Files go through the Storage
 * Access Framework, so the person picks where they live; nothing is shared from here.
 */
@Composable
fun LogbookSyncSheet(logbook: Logbook, onDismiss: () -> Unit) {
    val context = LocalContext.current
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

    LaunchedEffect(logbook) { quietly { logbook.sync.refresh() } }

    fun busy(step: suspend () -> Unit) {
        working = true
        work.launch { try { step() } finally { working = false } }
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LogbookBackupFiles.MIME)) { uri ->
        if (uri != null) busy {
            val text = logbook.store.backupText()
            note = if (text == null) LogbookBackupWords.EXPORT_LOCKED to true else {
                val goals = wingGoals(app)
                val file = if (goals != null) LogbookBackupFiles.withGoals(text, goals) else BackupFile(text, 0)
                if (writeText(context, uri, file.text)) LogbookBackupWords.exported(goals?.let { file.goals }) to false else LogbookBackupWords.NOT_SAVED to true
            }
        }
    }
    val recoverer = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LogbookBackupFiles.MIME)) { uri ->
        if (uri != null) busy {
            val raw = logbook.store.rawText()
            note = when {
                raw == null -> LogbookBackupWords.NO_RAW to true
                writeText(context, uri, raw) -> LogbookBackupWords.RECOVERED to false
                else -> LogbookBackupWords.NOT_SAVED to true
            }
        }
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) busy {
            when (val read = readText(context, uri)) {
                Read.TooBig -> note = LogbookBackupWords.TOO_BIG to true
                Read.Failed -> note = LogbookBackupWords.NOT_READ to true
                is Read.Content -> {
                    when (val p = logbook.store.importPreview(read.text)) {
                        is JournalCalls.Checked.Refused -> note = LogbookRestoreWords.failed(p.message) to true
                        is JournalCalls.Checked.Ok -> { picked = Picked(read.text, p.value); note = null }
                    }
                }
            }
        }
    }

    fun finish(merged: Boolean) {
        val file = picked ?: return
        confirming = false
        busy {
            val out = if (merged) logbook.store.import(file.text) else logbook.store.replace(file.text)
            picked = null
            note = when (out) {
                is LogbookStore.Outcome.Done -> LogbookRestoreWords.done(out.message, merged, logbook.sync.status.value.on) to false
                is LogbookStore.Outcome.Refused -> LogbookRestoreWords.failed(out.message) to true
            }
        }
    }

    val today = { LocalDate.now(zone) }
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
        export = { note = null; exporter.launch(LogbookBackupFiles.backupName(today())) },
        restore = { note = null; opener.launch(arrayOf(LogbookBackupFiles.MIME, "*/*")) },
        recover = { note = null; recoverer.launch(LogbookBackupFiles.recoveryName(today())) },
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
}

/** A backup file that was picked and previewed, waiting for Merge or Replace everything. */
private class Picked(val text: String, val preview: LogbookStore.ImportPreview)

private sealed interface Read {
    class Content(val text: String) : Read
    data object TooBig : Read
    data object Failed : Read
}

/** Runs [step]; a failure is left for the status line (the sync reports its own errors), never a crash. */
private suspend fun quietly(step: suspend () -> Unit) {
    try { step() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
}

/**
 * The wing's goals as the website keeps them, pulled fresh from the journal with a connected pilot's session (goals
 * belong to the wing, so any pilot's session reads them); null when they can't be read (no pilot connected, no
 * network, too slow), so the export has entries only.
 */
private suspend fun wingGoals(app: AppContainer?): List<JsonObject>? {
    if (app == null) return null
    val token = (listOfNotNull(app.selectedPilot.value) + Pilot.entries).firstNotNullOfOrNull { app.sessions.token(it.id) } ?: return null
    return try {
        withTimeout(GOALS_TIMEOUT) {
            val pages = mutableListOf<JsonObject>()
            var since: Long? = 0L
            while (since != null && pages.size < WingGoals.MAX_PAGES) {
                val page = app.api.journalPull(token, since)
                pages += page
                since = WingGoals.next(page)
            }
            WingGoals.from(pages)
        }
    } catch (_: TimeoutCancellationException) { null } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}

private const val GOALS_TIMEOUT = 8_000L

private suspend fun writeText(context: Context, uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
    val bytes = text.toByteArray(Charsets.UTF_8)
    val resolver = context.contentResolver
    // "wt" truncates a file being replaced; a provider that doesn't take it gets the plain mode.
    val stream = try { resolver.openOutputStream(uri, "wt") } catch (_: Exception) { null }
        ?: try { resolver.openOutputStream(uri) } catch (_: Exception) { null }
    try { stream?.use { it.write(bytes) } != null } catch (_: Exception) { false }
}

private suspend fun readText(context: Context, uri: Uri): Read = withContext(Dispatchers.IO) {
    try {
        val input = context.contentResolver.openInputStream(uri) ?: return@withContext Read.Failed
        input.use {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > LogbookBackupFiles.MAX_BYTES) return@withContext Read.TooBig
            }
            Read.Content(out.toString(Charsets.UTF_8.name()))
        }
    } catch (_: Exception) { Read.Failed }
}
