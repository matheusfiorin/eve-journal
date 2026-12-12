package com.echelon.eve.fly.logbook

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * Delete with Undo: a delete asked for on the reading screen waits [wait] ms before [delete] runs, so the list's
 * "Entry deleted." snackbar can take it back. It runs in [scope] (the app's), so leaving the Logbook before the time is
 * up still deletes the entry. A second delete while one waits sends the first one at once. Pure, for tests.
 */
class LogbookUndo(
    private val scope: CoroutineScope,
    private val wait: Long = UNDO_MILLIS,
    private val delete: suspend (String) -> Unit,
) {
    /** An entry deleted on screen and not yet in the store. */
    data class Pending(val id: String, val title: String)

    private val _pending = MutableStateFlow<Pending?>(null)
    /** The delete that can still be undone; the list hides this entry meanwhile. */
    val pending: StateFlow<Pending?> = _pending.asStateFlow()
    private var job: Job? = null
    private var sending: Pending? = null

    /**
     * Deletes [id] after [wait] ms, unless [undo] comes first. The same entry asked for again while it waits or is
     * being sent changes nothing; another entry sends the waiting one at once (once: never one already being sent).
     */
    fun request(id: String, title: String) {
        val prior = _pending.value
        if (prior?.id == id) return
        if (prior != null) { job?.cancel(); if (sending != prior) send(prior) }
        val p = Pending(id, title)
        _pending.value = p
        job = scope.launch { delay(wait); send(p) }
    }

    /** Keeps the entry. False when it is too late: the delete was already sent. */
    fun undo(): Boolean {
        val p = _pending.value ?: return false
        if (sending == p) return false
        job?.cancel(); job = null
        _pending.compareAndSet(p, null)
        return true
    }

    private fun send(p: Pending): Job {
        sending = p
        return scope.launch {
            // Once sent, a delete finishes even if the screen that asked for it is gone.
            withContext(NonCancellable) {
                try { delete(p.id) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                _pending.compareAndSet(p, null)
                if (sending == p) sending = null
            }
        }
    }

    companion object {
        /** How long Undo is offered. */
        const val UNDO_MILLIS = 5_000L
    }
}
