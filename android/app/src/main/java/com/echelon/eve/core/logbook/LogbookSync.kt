package com.echelon.eve.core.logbook

import com.echelon.eve.core.api.EchelonApi
import com.echelon.eve.core.model.Pilot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** The two journal requests the sync makes (worker/index.js journal()). */
interface JournalApi {
    /** Records after rev [since]: `{rev, more, records:[{kind, id, rev, record}]}`. */
    suspend fun pull(token: String, since: Long): JsonObject
    /** 1 to 40 changes: `{applied:[{kind, id, rev}], denied:[{kind, id}], conflicts:[records]}`. */
    suspend fun push(token: String, changes: JsonArray): JsonObject
}

class EchelonJournalApi(private val api: EchelonApi) : JournalApi {
    override suspend fun pull(token: String, since: Long) = api.journalPull(token, since)
    override suspend fun push(token: String, changes: JsonArray) = api.journalPush(token, changes)
}

/** What the sync line on the Logbook says. [waiting] counts changes not sent yet; [copies] conflict copies kept. */
data class SyncStatus(
    val on: Boolean = true,
    val busy: Boolean = false,
    val lastAt: Long = 0,
    val error: String? = null,
    val waiting: Int = 0,
    val copies: Int = 0,
) {
    /** The website's sync line (ui/journalsync.js render), for entries only; [time] formats [lastAt] the phone's way. */
    fun text(time: (Long) -> String): String = when {
        !on -> "Off: entries stay only on this phone."
        busy -> "Syncing…"
        error != null -> "Not synced: $error Changes stay here and go out on the next sync."
        lastAt > 0 -> buildString {
            append("Synced at ${time(lastAt)}.")
            if (waiting > 0) append(" ${plural(waiting, "change")} waiting.")
            if (copies > 0) append(" ${plural(copies, "entry", "entries")} edited on two devices at once ${if (copies == 1) "was" else "were"} kept as a “(conflict copy)”.")
        }
        else -> "On. Waiting for the first sync…"
    }

    private fun plural(n: Int, one: String, many: String = "${one}s") = "$n ${if (n == 1) one else many}"
}

/**
 * Logbook sync with the wing backend, with the website's rules (ui/journalsync.js): this phone's journal stays the
 * working copy; each connected pilot pulls what other devices sent since its last rev, then sends what changed here in
 * batches of 40. An entry goes to the pilot named on it when that pilot is connected here, else to the pilot flying here.
 * Edited on both sides, the server's version keeps the id and this phone's is kept as a "(conflict copy)"; an edit here
 * wins over a delete elsewhere; an entry the server says is the other pilot's is left for their session.
 *
 * Off, nothing leaves the phone. One run at a time: a sync asked for while one runs makes it run once more at the end.
 * [tokens] gives a connected pilot's session token (SessionStore.token) and [flying] the pilot flying here.
 */
class LogbookSync(
    private val store: LogbookStore,
    private val calls: JournalCalls,
    private val api: JournalApi,
    private val tokens: (Long) -> String?,
    private val flying: () -> Pilot?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val gate = Mutex()
    private var running: CompletableDeferred<Unit>? = null
    private var again = false
    private var soon: Job? = null
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /** Connected pilots, the pilot flying here first (journalsync.js pilots()). */
    private fun pilots(): List<Pilot> = Pilot.entries.filter { tokens(it.id) != null }.sortedBy { if (it == flying()) 0 else 1 }

    /** Pulls and sends now, or, if a sync is running, once more when it ends. Returns when the journal is synced. */
    suspend fun sync() {
        val meta = store.syncMeta()
        if (!meta.on || store.state.value.locked) { refresh(); return }
        val wait = gate.withLock { running?.also { again = true } ?: run { running = CompletableDeferred(); null } }
        if (wait != null) { wait.await(); return }
        val done = gate.withLock { running!! }
        try {
            do {
                _status.value = _status.value.copy(on = true, busy = true)
                val error = try { run(); null } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "The backend didn’t answer." }
                _status.value = _status.value.copy(busy = false, error = error, lastAt = if (error == null) clock() else _status.value.lastAt)
                refresh()
                val more = gate.withLock { again.also { again = false } }
            } while (more)
        } finally {
            gate.withLock { running = null; again = false }
            done.complete(Unit)
        }
    }

    /** A change was saved here: sync [delayMillis] later, once the typing stops (journalsync.js schedule()). */
    fun soon(scope: CoroutineScope, delayMillis: Long = DEBOUNCE) {
        soon?.cancel()
        soon = scope.launch {
            delay(delayMillis)
            // Runs in the app's scope, which has no handler: a failure here is left for the next sync, never a crash.
            try {
                val meta = store.syncMeta()
                if (meta.on && pending(meta) > 0) sync() else refresh()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }

    /** Turns sync on (and syncs) or off (nothing more leaves the phone). */
    suspend fun setOn(on: Boolean) {
        store.setSyncOn(on)
        _status.value = _status.value.copy(on = on, error = if (on) _status.value.error else null)
        if (on) sync() else refresh()
    }

    /** Brings [status] up to date without syncing: the switch and how many changes wait. */
    suspend fun refresh() {
        val meta = store.syncMeta()
        _status.value = _status.value.copy(on = meta.on, waiting = if (meta.on) pending(meta) else 0)
    }

    private suspend fun pending(meta: SyncMeta): Int {
        val (entries, _) = store.snapshot() ?: return 0
        val list = pilots()
        if (list.isEmpty()) return 0
        return calls.pending(entries, meta.meta, list.map { it.id }, owners(list), list.first().id)
    }

    private fun owners(list: List<Pilot>) = list.associate { it.displayName to it.id }

    private suspend fun run() {
        val list = pilots()
        if (list.isEmpty()) throw IllegalStateException("Connect a pilot to sync.")
        val owners = owners(list)
        val flyingId = list.first().id
        // Pull what other devices sent since last time.
        for (p in list) {
            val token = tokens(p.id) ?: continue
            var since = cursorOf(store.syncMeta().meta, p.id)
            val records = mutableListOf<JsonElement>()
            var pages = 0
            while (true) {
                val page = api.pull(token, since)
                (page["records"] as? JsonArray)?.let { records.addAll(it) }
                since = (page["rev"] as? JsonPrimitive)?.longOrNull ?: since
                if ((page["more"] as? JsonPrimitive)?.booleanOrNull != true || ++pages >= MAX_PAGES) break
            }
            val cursor = since
            store.fold { entries, sync ->
                val r = calls.remote(entries, sync.meta, JsonArray(records), p.id, List(records.size) { newId() }, clock())
                _status.value = _status.value.copy(copies = _status.value.copies + r.copies)
                r.entries to sync.copy(meta = withCursor(r.meta, p.id, cursor))
            }
        }
        // Send what changed here.
        for (p in list) {
            val token = tokens(p.id) ?: continue
            val (entries, sync) = store.snapshot() ?: return
            val changes = calls.changes(entries, sync.meta, p.id, owners, flyingId)
            for (chunk in changes.chunked(CHUNK)) {
                val sent = JsonArray(chunk)
                val reply = api.push(token, sent)
                val applied = reply["applied"] as? JsonArray ?: JsonArray(emptyList())
                val conflicts = reply["conflicts"] as? JsonArray ?: JsonArray(emptyList())
                val denied = reply["denied"] as? JsonArray ?: JsonArray(emptyList())
                store.fold { now, s ->
                    var meta = calls.applied(s.meta, applied, sent, p.id)
                    val r = calls.remote(now, meta, conflicts, p.id, List(conflicts.size) { newId() }, clock())
                    _status.value = _status.value.copy(copies = _status.value.copies + r.copies)
                    meta = r.meta
                    if (denied.isNotEmpty()) meta = calls.handOver(meta, denied, p.wingmate.id)
                    r.entries to s.copy(meta = meta)
                }
            }
        }
    }

    private fun cursorOf(meta: JsonObject, pilot: Long): Long =
        ((meta["cursor"] as? JsonObject)?.get(pilot.toString()) as? JsonPrimitive)?.longOrNull ?: 0

    private fun withCursor(meta: JsonObject, pilot: Long, rev: Long): JsonObject {
        val cursor = (meta["cursor"] as? JsonObject).orEmpty().toMutableMap()
        cursor[pilot.toString()] = JsonPrimitive(maxOf(rev, cursorOf(meta, pilot)))
        return buildJsonObject { meta.forEach { (k, v) -> if (k != "cursor") put(k, v) }; put("cursor", JsonObject(cursor)) }
    }

    companion object {
        /** journalsync.js: changes per request (the Worker's JOURNAL_CHANGES), and the wait after a change. */
        const val CHUNK = 40
        const val DEBOUNCE = 1_500L
        /** Return from the background after this long and the Logbook syncs again; and every 5 minutes while it's open. */
        const val STALE_AFTER = 30_000L
        const val EVERY = 5 * 60_000L
        // 500 records a page; a runaway server can't keep the phone pulling for ever.
        private const val MAX_PAGES = 200
    }
}
