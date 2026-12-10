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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The editor: a new entry, an edit, or a new entry from a loss ([lossId]). The form is kept as a draft on this phone
 * 400 ms after the typing stops and when the editor is left, and comes back the next time the editor opens for the
 * same entry ("Recovered your draft."). System back and Cancel with unsaved text ask "Keep draft" or "Discard"; the
 * shell's back arrow leaves at once and keeps the draft. Nothing is saved in the Logbook until Save. After a save the
 * draft is cleared: a new entry opens in its reading screen in the editor's place, an edit goes back to the screen it
 * was opened from (the entry's reading screen, which shows the saved change).
 */
@Composable
fun LogbookEditorRoute(ctx: ScreenContext, logbook: Logbook, editingId: String?, lossId: Long?) {
    val c = LocalAppContainer.current
    val store = logbook.store
    val mode = remember(editingId, lossId) { EditorMode.of(editingId, lossId) }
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
        val loss = (mode as? EditorMode.FromLoss)?.let { m ->
            c?.let { app -> try { LogbookLosses(app).find(m.lossId) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } }
        }
        val blank = LogbookEditorRules.blank(LogbookEditorRules.today(), ctx.pilot?.displayName)
        saved = entry
        ui = when (val start = LogbookEditorRules.start(mode, draft, entries.map { it.id }.toSet(), entry, loss?.entryFields(), blank)) {
            is EditorStart.Missing -> ui.copy(phase = EditorPhase.Missing(start.title, start.message))
            is EditorStart.Fill -> {
                // A loss's text isn't kept anywhere yet: it becomes the draft, as on the website.
                touched = mode is EditorMode.FromLoss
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
    BackHandler(enabled = ui.phase == EditorPhase.Ready && !finished && ui.question == null) {
        if (unsaved) ui = ui.copy(question = EditorQuestion.Leave) else leave()
    }

    val pilots = LogbookEditorRules.pilotOptions(Pilot.entries.map { it.displayName }, state.entries.map { it.pilot }, ui.fields.pilot)
    LogbookEditorScreen(ui.copy(pilots = pilots), LogbookEditorActions(
        fields = { f -> touched = true; ui = ui.copy(fields = f, error = null) },
        save = save@{
            if (ui.saving || finished) return@save
            ui = ui.copy(saving = true, error = null)
            scope.launch {
                // An edit names the entry it changes; the store refuses it if the entry is gone ("Save it as a new entry instead").
                val prior = mode.editingId?.let { id -> store.state.value.entries.firstOrNull { it.id == id } ?: Entry(JsonObject(mapOf("id" to JsonPrimitive(id)))) }
                val outcome = try { store.save(prior, ui.fields) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    LogbookStore.Outcome.Refused("The entry could not be saved: ${e.message ?: "the phone's storage refused it"}. Your draft is kept.")
                }
                when (outcome) {
                    is LogbookStore.Outcome.Refused -> ui = ui.copy(saving = false, error = outcome.message)
                    is LogbookStore.Outcome.Done -> {
                        finished = true
                        clearDraft()
                        val id = outcome.entry?.id
                        // ScreenContext.open pushes, so the editor goes first: Back from the entry then lands where the
                        // editor was opened from (the list, or the killmail), never on the editor again.
                        ctx.back()
                        if (mode !is EditorMode.Edit && id != null) ctx.open(Destination.Pilot, "logbook", LogbookPlace.arg(LogbookPlace.Read(id)))
                    }
                }
            }
        },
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
        replace = { touched = true; ui = ui.copy(question = null, note = null) },
        dismissQuestion = { ui = ui.copy(question = null) },
    ))
}

private const val DRAFT_DELAY_MS = 400L
