package com.echelon.eve.fly.logbook

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.logbook.Draft
import com.echelon.eve.core.logbook.Entry
import com.echelon.eve.core.logbook.EntryFields
import com.echelon.eve.core.logbook.Logbook
import com.echelon.eve.core.logbook.LogbookStore
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The editor: a new entry, an edit, or a new entry from a loss ([lossId]). The form is kept as a draft on this phone
 * 400 ms after the typing stops and when the editor is left, and comes back the next time the editor opens for the
 * same entry ("Recovered your draft."). System back and Cancel with unsaved text ask "Keep draft" or "Discard"; the
 * shell's back arrow leaves at once and keeps the draft. Nothing is saved in the Logbook until Save. After a save the
 * draft is cleared: a new entry opens in its reading screen in the editor's place, an edit goes back to the screen it
 * was opened from (the entry's reading screen, which shows the saved change).
 *
 * The save runs in the app's scope and can't be cancelled, so leaving the editor mid-save never leaves the file written
 * and the store's memory behind; the editor moves on only if it is still on screen. Shown again after a tab switch,
 * process death or a configuration change, an editor that already filled its form starts from the draft
 * ([EditorMode.resumed]): a loss's edits are never replaced by the loss again.
 */
@Composable
fun LogbookEditorRoute(ctx: ScreenContext, logbook: Logbook, editingId: String?, lossId: Long?) {
    val c = LocalAppContainer.current
    val store = logbook.store
    val mode = remember(editingId, lossId) { EditorMode.of(editingId, lossId) }
    // The form was filled once (a loss became the form): a restart recovers the draft instead of asking again.
    var started by rememberSaveable(editingId, lossId) { mutableStateOf(false) }
    // Opened from the list: the entry saved here then opens with the list under it (see LogbookTrail).
    val fromList = rememberSaveable(editingId, lossId) { LogbookTrail.shared.take(ctx.arg) }
    // Still on screen: a save that ends after the editor is gone doesn't navigate.
    val alive = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    DisposableEffect(Unit) { alive.set(true); onDispose { alive.set(false) } }
    val state by store.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // A draft written on leaving outlives the screen, so it is written in the app's scope.
    val appScope: CoroutineScope = c?.scope ?: scope
    var ui by remember(mode) { mutableStateOf(LogbookEditorUi(phase = EditorPhase.Loading, editing = mode is EditorMode.Edit)) }
    // The entry as saved (an edit), to tell unsaved words from saved ones.
    var saved by remember(mode) { mutableStateOf<EntryFields?>(null) }
    // The form changed since it opened, or came from a loss: worth a draft.
    var touched by remember(mode) { mutableStateOf(false) }
    // Saved, discarded or left on purpose: nothing more is written. Read directly (not through a snapshot of the
    // composition) by the writes that run after the screen is gone, so a Discard is never undone by a late write.
    var finished by remember(mode) { mutableStateOf(false) }

    suspend fun writeDraft(f: EntryFields, savedFields: EntryFields?) {
        try {
            if (LogbookEditorRules.unsaved(f, savedFields)) store.saveDraft(Draft(f, mode.editingId)) else store.clearDraft()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { /* The form is still on screen; the next write tries again. */ }
    }
    fun clearDraft() = appScope.launch { try { store.clearDraft() } catch (e: CancellationException) { throw e } catch (_: Exception) { } }

    LaunchedEffect(mode) {
        store.load()
        val draft = try { store.draft() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        val entries = store.state.value.entries
        val entry = mode.editingId?.let { id -> entries.firstOrNull { it.id == id } }?.let(EntryFields::of)
        val loss = (mode.resumed(started) as? EditorMode.FromLoss)?.let { m ->
            c?.let { app -> try { LogbookLosses(app).find(m.lossId) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } }
        }
        val blank = LogbookEditorRules.blank(LogbookEditorRules.today(), ctx.pilot?.displayName)
        saved = entry
        val from = mode.resumed(started)
        ui = when (val start = LogbookEditorRules.start(from, draft, entries.map { it.id }.toSet(), entry, loss?.entryFields(), blank)) {
            is EditorStart.Missing -> ui.copy(phase = EditorPhase.Missing(start.title, start.message))
            is EditorStart.Fill -> {
                // A loss's text isn't kept anywhere yet: it becomes the draft, as on the website.
                touched = from is EditorMode.FromLoss
                started = true
                ui.copy(phase = EditorPhase.Ready, fields = start.fields, focusNotes = start.focusNotes,
                    note = if (start.recovered) LogbookEditorRules.RECOVERED else null)
            }
            is EditorStart.AskReplace -> ui.copy(phase = EditorPhase.Ready, fields = start.fields, focusNotes = start.focusNotes,
                question = EditorQuestion.Replace(start.question))
        }
    }

    // Nothing is written while the editor still asks whether to replace the draft that is there.
    val writing = touched && !finished && ui.question !is EditorQuestion.Replace
    LaunchedEffect(ui.fields, writing) {
        if (!writing) return@LaunchedEffect
        delay(DRAFT_DELAY_MS)
        if (!finished) writeDraft(ui.fields, saved)
    }
    val leaving by rememberUpdatedState(Triple(ui.fields, writing, saved))
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { val (f, w, s) = leaving; if (w && !finished) appScope.launch { writeDraft(f, s) } }
    DisposableEffect(mode) { onDispose { val (f, w, s) = leaving; if (w && !finished) appScope.launch { writeDraft(f, s) } } }

    fun leave() { finished = true; ctx.back() }
    val unsaved = ui.phase == EditorPhase.Ready && LogbookEditorRules.unsaved(ui.fields, saved)
    // While saving, back does nothing: the save decides where the editor goes.
    BackHandler(enabled = ui.phase == EditorPhase.Ready && !finished && (ui.question == null || ui.saving)) {
        when {
            ui.saving -> Unit
            unsaved -> ui = ui.copy(question = EditorQuestion.Leave)
            else -> leave()
        }
    }

    /**
     * Saves the form over [prior] (null: a new entry), in the app's scope and not cancellable: the store's file, memory
     * and sync always finish together. Moves on only if the editor is still on screen.
     */
    fun save(prior: Entry?, asNew: Boolean) {
        if (ui.saving || finished) return
        val fields = ui.fields
        ui = ui.copy(saving = true, error = null)
        appScope.launch {
            val outcome = withContext(NonCancellable) {
                try { store.save(prior, fields) } catch (e: Exception) {
                    LogbookStore.Outcome.Refused("The entry could not be saved: ${e.message ?: "the phone's storage refused it"}. Your draft is kept.")
                }
            }
            when (outcome) {
                is LogbookStore.Outcome.Refused -> ui = ui.copy(saving = false, error = outcome.message)
                is LogbookStore.Outcome.Done -> {
                    finished = true
                    clearDraft()
                    if (!alive.get()) return@launch
                    val id = outcome.entry?.id
                    // ScreenContext.open pushes, so the editor goes first: Back from the entry then lands where the
                    // editor was opened from (the list, or the killmail), never on the editor again.
                    ctx.back()
                    if ((asNew || mode !is EditorMode.Edit) && id != null) {
                        val arg = LogbookPlace.arg(LogbookPlace.Read(id))
                        if (fromList && !asNew) LogbookTrail.shared.leavingList(arg)
                        ctx.open(Destination.Pilot, "logbook", arg)
                    }
                }
            }
        }
    }

    val pilots = LogbookEditorRules.pilotOptions(Pilot.entries.map { it.displayName }, state.entries.map { it.pilot }, ui.fields.pilot)
    val saveAsNew = ui.phase == EditorPhase.Ready && LogbookEditorRules.offerSaveAsNew(mode, state.loaded, state.entries.map { it.id }.toSet())
    LogbookEditorScreen(ui.copy(pilots = pilots, saveAsNew = saveAsNew), LogbookEditorActions(
        fields = { f -> touched = true; ui = ui.copy(fields = f, error = null) },
        save = {
            // An edit names the entry it changes; the store refuses it if the entry is gone ("Save it as a new entry instead").
            val prior = mode.editingId?.let { id -> store.state.value.entries.firstOrNull { it.id == id } ?: Entry(JsonObject(mapOf("id" to JsonPrimitive(id)))) }
            save(prior, asNew = false)
        },
        saveAsNew = { save(null, asNew = true) },
        cancel = { if (unsaved) ui = ui.copy(question = EditorQuestion.Leave) else leave() },
        close = { leave() },
        keepDraft = {
            val (f, w, s) = leaving
            ui = ui.copy(question = null)
            if (w) appScope.launch { writeDraft(f, s) }
            leave()
        },
        discard = {
            ui = ui.copy(question = null)
            finished = true
            clearDraft()
            ctx.back()
        },
        replace = { touched = true; started = true; ui = ui.copy(question = null, note = null) },
        dismissQuestion = { ui = ui.copy(question = null) },
    ))
}

private const val DRAFT_DELAY_MS = 400L
