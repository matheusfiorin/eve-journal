package com.echelon.eve.core.logbook

import com.echelon.eve.core.cache.atomicWrite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/** What the Logbook screens read. [locked] means the saved journal could not be read: nothing is written over it. */
data class LogbookState(
    val loaded: Boolean = false,
    val entries: List<Entry> = emptyList(),
    val locked: Boolean = false,
    val problem: String? = null,
)

/**
 * The sync bookkeeping: the switch and the syncplan meta (`{cursor, known}`). The switch is on by default. [noticed]
 * says the Logbook has already shown its one-time line about sync (spec §5), so it never shows again.
 */
data class SyncMeta(val on: Boolean = true, val meta: JsonObject = EMPTY_META, val noticed: Boolean = false) {
    companion object {
        val EMPTY_META = buildJsonObject { put("cursor", JsonObject(emptyMap())); put("known", JsonObject(emptyMap())) }
    }
}

/** A form that hasn't been saved yet ([editingId] is the entry being edited, or null for a new one). */
data class Draft(val fields: EntryFields, val editingId: String? = null)

/**
 * The Logbook on this phone (ui/store.js and the Logbook screen's draft, for the app). Three files in the app's own
 * storage, each written whole to a temporary file and renamed, so a crash never leaves half a journal:
 * - `logbook.json`: `{version:1, goals:[], entries:[…]}`, the website's backup format, so the file is a valid backup;
 * - `logbook-sync.json`: `{on, noticed, cursor, known}`, the sync bookkeeping ([LogbookSync]) and whether the
 *   first-open line about sync was shown;
 * - `logbook-draft.json`: the writing form, until it is saved or discarded.
 *
 * A journal that can't be read is never written over: the store locks, says why, and [rawBytes] gives the file as it is
 * for a recovery copy (the website's "Download raw recovery file"). One mutex covers every change, and [fold] lets the
 * sync merge the server's answer into the latest saved journal in one step, so an edit saved while a request was out is
 * never lost.
 */
class LogbookStore(
    private val dir: File,
    private val calls: JournalCalls,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val mutex = Mutex()
    private val journalFile = File(dir, JOURNAL)
    private val syncFile = File(dir, SYNC)
    private val draftFile = File(dir, DRAFT)
    private var entries = JsonArray(emptyList())
    private var sync = SyncMeta()
    private var loaded = false
    private val _state = MutableStateFlow(LogbookState())
    val state: StateFlow<LogbookState> = _state.asStateFlow()
    private val _changes = MutableStateFlow(0L)
    /** Goes up each time this phone changes the journal (not when a sync folds the server's records in). */
    val changes: StateFlow<Long> = _changes.asStateFlow()

    /** The outcome of a save, a delete or an import, with the words for the person. */
    sealed interface Outcome {
        data class Done(val message: String, val entry: Entry? = null) : Outcome
        data class Refused(val message: String) : Outcome
    }

    /** Reads the saved journal and sync bookkeeping once; later calls do nothing. */
    suspend fun load() = mutex.withLock { ensure() }

    /** The entries and bookkeeping as saved, for the sync. Null while the journal is locked. */
    suspend fun snapshot(): Pair<JsonArray, SyncMeta>? = mutex.withLock { ensure(); if (_state.value.locked) null else entries to sync }

    suspend fun syncMeta(): SyncMeta = mutex.withLock { ensure(); sync }

    /** Turns sync on or off. Off keeps the bookkeeping, so turning it back on doesn't send everything again. */
    suspend fun setSyncOn(on: Boolean) = mutex.withLock { ensure(); writeSync(sync.copy(on = on)) }

    /** Remembers that the Logbook showed its first-open line about sync, so it doesn't show again. */
    suspend fun markNoticed() = mutex.withLock { ensure(); if (!sync.noticed) writeSync(sync.copy(noticed = true)) }

    /**
     * True once: when sync is on, the Logbook can be read and the first-open line was never shown. The check and the
     * write are one locked step, so two lists opening at once don't both show it. A sync file that can't be read starts
     * over, so the line shows once more then.
     */
    suspend fun claimNotice(): Boolean = mutex.withLock {
        ensure()
        if (!sync.on || _state.value.locked || sync.noticed) return@withLock false
        writeSync(sync.copy(noticed = true))
        true
    }

    /**
     * Saves [fields] over [prior] (null for a new entry). The record is checked with the website's rules, so it is one
     * the website and the Worker accept.
     */
    suspend fun save(prior: Entry?, fields: EntryFields): Outcome = mutex.withLock {
        ensure()
        if (_state.value.locked) return@withLock Outcome.Refused(LOCKED)
        LogbookRules.problem(fields)?.let { return@withLock Outcome.Refused(it) }
        val current = prior?.let { p -> list().firstOrNull { it.id == p.id } }
        if (prior != null && current == null) return@withLock Outcome.Refused("This entry no longer exists. Save it as a new entry instead.")
        val record = LogbookRules.apply(current, fields, newId(), calls.editedAt(current?.updatedAt, clock()))
        val checked = when (val c = calls.validateEntry(record)) {
            is JournalCalls.Checked.Ok -> c.value
            is JournalCalls.Checked.Refused -> return@withLock Outcome.Refused(c.message)
        }
        val id = Entry(checked).id
        val next = if (current != null) entries.map { if (idOf(it) == id) checked else it } else entries + checked
        writeJournal(JsonArray(next))
        _changes.value++
        Outcome.Done(if (current != null) "Entry updated." else "Entry saved.", Entry(checked))
    }

    /** Deletes the entry; the delete syncs like any other change. */
    suspend fun delete(id: String): Outcome = mutex.withLock {
        ensure()
        if (_state.value.locked) return@withLock Outcome.Refused(LOCKED)
        if (entries.none { idOf(it) == id }) return@withLock Outcome.Refused("This entry no longer exists.")
        writeJournal(JsonArray(entries.filter { idOf(it) != id }))
        _changes.value++
        Outcome.Done("Entry deleted.")
    }

    /**
     * What restoring a backup file would do, or why the file can't be used: [Merge][import] adds and updates entries,
     * [Replace everything][replace] also deletes the entries the file doesn't have ([lost]). Wing goals in the file are
     * only counted: they are restored on the website, where the goals are kept.
     */
    data class ImportPreview(val entries: Int, val goals: Int, val merge: JournalCalls.Summary, val lost: Int)

    suspend fun importPreview(text: String): JournalCalls.Checked<ImportPreview> = mutex.withLock {
        ensure()
        if (_state.value.locked) return@withLock JournalCalls.Checked.Refused(LOCKED)
        val incoming = parse(text) ?: return@withLock JournalCalls.Checked.Refused(NOT_A_BACKUP)
        val theirs = when (val c = calls.merge(JsonArray(emptyList()), incoming)) {
            is JournalCalls.Checked.Refused -> return@withLock c
            is JournalCalls.Checked.Ok -> c.value
        }
        val summary = when (val c = calls.mergeSummary(entries, incoming)) {
            is JournalCalls.Checked.Refused -> return@withLock c
            is JournalCalls.Checked.Ok -> c.value
        }
        val ids = theirs.mapNotNull(::idOf).toSet()
        val goals = ((incoming as? JsonObject)?.get("goals") as? JsonArray)?.size ?: 0
        JournalCalls.Checked.Ok(ImportPreview(theirs.size, goals, summary, entries.count { idOf(it) !in ids }))
    }

    /** Merges a backup file's entries in: the newer copy of each entry wins and nothing is deleted. */
    suspend fun import(text: String): Outcome = mutex.withLock {
        ensure()
        if (_state.value.locked) return@withLock Outcome.Refused(LOCKED)
        val incoming = parse(text) ?: return@withLock Outcome.Refused(NOT_A_BACKUP)
        when (val merged = calls.merge(entries, incoming)) {
            is JournalCalls.Checked.Refused -> Outcome.Refused(merged.message)
            is JournalCalls.Checked.Ok -> {
                if (merged.value != entries) { writeJournal(merged.value); _changes.value++ }
                Outcome.Done("Backup merged.")
            }
        }
    }

    /**
     * Makes the Logbook match the backup file exactly: entries it doesn't have are deleted and newer edits go back to
     * the file's copies. With sync on, the deletes and edits sync like any other change.
     */
    suspend fun replace(text: String): Outcome = mutex.withLock {
        ensure()
        if (_state.value.locked) return@withLock Outcome.Refused(LOCKED)
        val incoming = parse(text) ?: return@withLock Outcome.Refused(NOT_A_BACKUP)
        when (val theirs = calls.merge(JsonArray(emptyList()), incoming)) {
            is JournalCalls.Checked.Refused -> Outcome.Refused(theirs.message)
            is JournalCalls.Checked.Ok -> {
                if (theirs.value != entries) { writeJournal(theirs.value); _changes.value++ }
                Outcome.Done("Logbook replaced with the backup.")
            }
        }
    }

    /** The journal as a backup file the website can import. Null while the journal is locked. */
    suspend fun backupText(): String? = mutex.withLock { ensure(); if (_state.value.locked) null else PRETTY.encodeToString(JsonElement.serializer(), document(entries)) }

    /** The saved journal file exactly as it is on disk, for a recovery copy when it can't be read. */
    suspend fun rawText(): String? = mutex.withLock { withContext(Dispatchers.IO) { journalFile.takeIf { it.exists() }?.readText() } }

    /**
     * The saved journal file's bytes exactly as they are on disk, for a byte-for-byte recovery copy: bytes that aren't
     * valid UTF-8 (a likely reason the journal can't be read) are kept as they are, where [rawText] would replace them.
     * Null when there is no saved file.
     */
    suspend fun rawBytes(): ByteArray? = mutex.withLock { withContext(Dispatchers.IO) { journalFile.takeIf { it.exists() }?.readBytes() } }

    /**
     * Runs [step] on the latest saved entries and bookkeeping and saves what it returns, all under the store's lock. The
     * sync folds the server's answers in with this; [step] returns null to change nothing. Skipped while locked.
     */
    suspend fun fold(step: suspend (JsonArray, SyncMeta) -> Pair<JsonArray, SyncMeta>?) = mutex.withLock {
        ensure()
        if (_state.value.locked) return@withLock
        val (nextEntries, nextSync) = step(entries, sync) ?: return@withLock
        if (nextEntries != entries) {
            when (val checked = calls.validate(nextEntries)) {
                // The server's records were checked on the way in, so this is a bug; keep the journal as it was.
                is JournalCalls.Checked.Refused -> throw IllegalStateException(checked.message)
                is JournalCalls.Checked.Ok -> writeJournal(checked.value)
            }
        }
        if (nextSync != sync) writeSync(nextSync)
    }

    suspend fun draft(): Draft? = mutex.withLock { withContext(Dispatchers.IO) { runCatching { readDraft(draftFile.readText()) }.getOrNull() } }

    suspend fun saveDraft(d: Draft) = mutex.withLock {
        val f = d.fields
        val text = buildJsonObject {
            put("title", f.title); put("body", f.body); put("date", f.date); put("pilot", f.pilot); put("category", f.category)
            put("editingId", d.editingId)
        }.toString()
        withContext(Dispatchers.IO) { dir.mkdirs(); atomicWrite(draftFile, text) }
    }

    suspend fun clearDraft() = mutex.withLock { withContext(Dispatchers.IO) { draftFile.delete() }; Unit }

    private fun list() = entries.mapNotNull { (it as? JsonObject)?.let(::Entry) }
    private fun idOf(e: JsonElement) = ((e as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull

    private suspend fun ensure() {
        if (loaded) return
        loaded = true
        sync = withContext(Dispatchers.IO) { runCatching { readSync(syncFile.readText()) }.getOrNull() } ?: SyncMeta()
        val text = withContext(Dispatchers.IO) { journalFile.takeIf { it.exists() }?.readText() }
        if (text == null) { publish(); return }
        val stored = parse(text)?.let { ((it as? JsonObject)?.get("entries") as? JsonArray) }
        val checked = stored?.let { runCatching { calls.validate(it) }.getOrNull() }
        when (checked) {
            is JournalCalls.Checked.Ok -> { entries = checked.value; publish() }
            is JournalCalls.Checked.Refused -> lock(checked.message)
            null -> lock("The saved Logbook is not a journal file.")
        }
    }

    private fun lock(reason: String) {
        _state.value = LogbookState(loaded = true, locked = true,
            problem = "The Logbook on this phone could not be read ($reason). Nothing was changed. Save the raw recovery file to keep it.")
    }

    private fun publish() { _state.value = LogbookState(loaded = true, entries = list()) }

    private suspend fun writeJournal(next: JsonArray) {
        withContext(Dispatchers.IO) { dir.mkdirs(); atomicWrite(journalFile, document(next).toString()) }
        entries = next
        publish()
    }

    private suspend fun writeSync(next: SyncMeta) {
        val text = buildJsonObject {
            put("on", next.on); put("noticed", next.noticed)
            next.meta.forEach { (k, v) -> if (k != "on" && k != "noticed") put(k, v) }
        }.toString()
        withContext(Dispatchers.IO) { dir.mkdirs(); atomicWrite(syncFile, text) }
        sync = next
    }

    companion object {
        const val JOURNAL = "logbook.json"
        const val SYNC = "logbook-sync.json"
        const val DRAFT = "logbook-draft.json"
        private const val LOCKED = "The Logbook on this phone could not be read, so nothing can be saved until it is recovered."
        private const val NOT_A_BACKUP = "This file is not a Flight Journal v1 backup."

        @OptIn(ExperimentalSerializationApi::class)
        private val PRETTY = Json { prettyPrint = true; prettyPrintIndent = "  " }

        private fun parse(text: String): JsonElement? = runCatching { Json.parseToJsonElement(text) }.getOrNull()

        private fun document(entries: JsonArray) = buildJsonObject { put("version", 1); put("goals", JsonArray(emptyList())); put("entries", entries) }

        /** The bookkeeping file, or null when it isn't one (sync then starts over; the server copy is intact). */
        internal fun readSync(text: String): SyncMeta? {
            val o = parse(text) as? JsonObject ?: return null
            val cursor = o["cursor"] as? JsonObject ?: return null
            val known = o["known"] as? JsonObject ?: return null
            val on = (o["on"] as? JsonPrimitive)?.booleanOrNull ?: true
            val noticed = (o["noticed"] as? JsonPrimitive)?.booleanOrNull ?: false
            return SyncMeta(on, buildJsonObject { put("cursor", cursor); put("known", known) }, noticed)
        }

        internal fun readDraft(text: String): Draft? {
            val o = parse(text) as? JsonObject ?: return null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val fields = EntryFields(s("title").orEmpty(), s("body").orEmpty(), s("date").orEmpty(), s("pilot").orEmpty(),
                s("category")?.takeIf { it.isNotEmpty() } ?: LogbookRules.DEFAULT_CATEGORY)
            return Draft(fields, s("editingId"))
        }
    }
}
