package com.echelon.eve.fly.logbook

import com.echelon.eve.core.logbook.LogbookStore
import com.echelon.eve.core.logbook.SyncStatus
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// The "Logbook sync & backup" sheet's words and file handling, without Android or Compose, so they are tested on the JVM.
// The wording is the website's (ui/screens/logbook.js backup card and restore drawer, ui/journalsync.js), said of
// entries and of this phone.

/** What the sheet's sync part shows: the switch, the status line and the website's promise under it. */
data class LogbookSyncLine(val on: Boolean, val status: String, val error: Boolean, val promise: String, val canSyncNow: Boolean, val canSwitch: Boolean)

object LogbookSyncWords {
    const val SWITCH = "Sync with the website"
    const val ON = "Entries sync to the wing backend, stored encrypted and readable only by the pilot they belong to: the pilot an entry is written for, or the pilot flying here."
    const val OFF = "Turn on sync to keep entries on the wing backend and open them on the website and your other devices, or export a backup file."
    const val LOCKED = "Sync is paused because the Logbook on this phone could not be read."

    /** The time of the last sync, `14:32`, in the phone's zone. */
    fun clock(zone: ZoneId): (Long) -> String = { DateTimeFormatter.ofPattern("HH:mm").withZone(zone).format(Instant.ofEpochMilli(it)) }

    /** The sync part of the sheet and of Settings for [status]; while [locked] the switch and Sync now are disabled. */
    fun line(status: SyncStatus, locked: Boolean, zone: ZoneId): LogbookSyncLine = LogbookSyncLine(
        on = status.on,
        status = if (locked) LOCKED else status.text(clock(zone)),
        error = locked || (status.on && !status.busy && status.error != null),
        promise = if (status.on) ON else OFF,
        canSyncNow = status.on && !status.busy && !locked,
        canSwitch = !locked,
    )
}

/** A backup file's text, and how many wing goals it carries. */
data class BackupFile(val text: String, val goals: Int)

/** The backup and recovery files: their names, and the goals added to an export. */
object LogbookBackupFiles {
    const val MIME = "application/json"
    /** A file the website accepts is under 5 MB (ui/screens/logbook.js import). */
    const val MAX_BYTES = 5_000_000

    /** `eve-journal-2026-12-10.json`, the website's export name, for the phone's local [date]. */
    fun backupName(date: LocalDate) = "eve-journal-$date.json"

    /** `eve-journal-recovery-2026-12-10.json`, the website's raw recovery file name. */
    fun recoveryName(date: LocalDate) = "eve-journal-recovery-$date.json"

    @OptIn(ExperimentalSerializationApi::class)
    private val PRETTY = Json { prettyPrint = true; prettyPrintIndent = "  " }

    /**
     * The store's backup ([backup], `{version:1, goals:[], entries:[…]}`) with the wing's [goals] in its goals array, so the
     * file is the website's full v1 backup. Goals the website's validateBackup would refuse (no id, a blank title, no
     * pilot, done not a boolean) and repeated ids are left out, so one odd record can't make the whole file unusable.
     * Returns the text unchanged, with no goals, when it isn't a backup document.
     */
    fun withGoals(backup: String, goals: List<JsonObject>): BackupFile {
        val doc = runCatching { Json.parseToJsonElement(backup) }.getOrNull() as? JsonObject ?: return BackupFile(backup, 0)
        if (doc["entries"] !is JsonArray) return BackupFile(backup, 0)
        val seen = HashSet<String>()
        val kept = goals.filter { g ->
            val id = g.text("id")
            id != null && id.isNotEmpty() && id.length <= 100 && g.text("title")?.isNotBlank() == true && g.text("pilot") != null &&
                (g["done"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull != null && seen.add(id)
        }
        // Same key order as the website's file: version, goals, entries, then anything a newer build added.
        val out = LinkedHashMap<String, JsonElement>()
        out["version"] = doc["version"] ?: JsonPrimitive(1)
        out["goals"] = JsonArray(kept)
        out["entries"] = doc.getValue("entries")
        doc.forEach { (k, v) -> if (k !in out) out[k] = v }
        return BackupFile(PRETTY.encodeToString(JsonElement.serializer(), JsonObject(out)), kept.size)
    }

    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}

/**
 * The wing's goals as the website keeps them (journal kind `goal`), read from the journal's pull pages the way the Goals
 * screen reads them: the latest record of each id, a delete (record null) removing it. Read here rather than through the
 * Goals screen's store, because feature packages don't use each other (android/ARCHITECTURE.md).
 */
object WingGoals {
    /** Pages pulled at most, so a runaway server can't keep the export waiting (the Goals screen's limit). */
    const val MAX_PAGES = 20

    /** The rev to pull from next, or null when [page] was the last one. */
    fun next(page: JsonObject): Long? =
        if ((page["more"] as? JsonPrimitive)?.booleanOrNull == true) (page["rev"] as? JsonPrimitive)?.longOrNull else null

    /** The goals in [pages], in the order they first appeared. */
    fun from(pages: List<JsonObject>): List<JsonObject> {
        val byId = LinkedHashMap<String, JsonObject?>()
        for (page in pages) for (r in (page["records"] as? JsonArray).orEmpty()) {
            val o = r as? JsonObject ?: continue
            if ((o["kind"] as? JsonPrimitive)?.contentOrNull != "goal") continue
            val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: continue
            byId[id] = o["record"] as? JsonObject
        }
        return byId.values.filterNotNull()
    }
}

/** The restore step's words for a file the store previewed (the website's "Restore a backup" drawer, ui/screens/logbook.js). */
data class RestoreWords(
    val title: String,
    val summary: String,
    val merge: String,
    val replace: String,
    /** Wing goals in the file are only counted: they are restored on the website. */
    val goals: String?,
    val confirmTitle: String,
    val confirmText: String,
)

object LogbookRestoreWords {
    const val TITLE = "Restore a backup"
    const val MERGE = "Merge"
    const val REPLACE = "Replace everything…"
    const val CONFIRM_REPLACE = "Replace everything"
    const val CANCEL = "Cancel"
    const val KEEP = "Keep my Logbook"
    const val LOCKED = "Restoring is blocked because the Logbook on this phone could not be read. Save the raw recovery file first."

    fun of(p: LogbookStore.ImportPreview, syncOn: Boolean): RestoreWords {
        val s = p.merge
        return RestoreWords(
            title = TITLE,
            summary = "This backup has ${plural(p.entries, "entry", "entries")}.",
            merge = "Merge keeps the newer copy of each entry: ${s.added} new here, ${s.newer} newer than the copy here, ${s.kept} older or the same, so the copy here stays. " +
                "An entry saved before edit times were recorded counts as oldest. Merge deletes nothing, so an entry you deleted since this backup comes back.",
            replace = "Replace everything makes this phone match the backup exactly. " +
                (if (p.lost > 0) "${plural(p.lost, "entry", "entries")} not in the backup will be deleted" else "Nothing here is missing from the backup") +
                ", and newer edits are reverted to the backup’s copies." + (if (syncOn) " With sync on, this also happens on your other devices." else "") +
                " Export a backup first if you might want them.",
            goals = when {
                p.goals <= 0 -> null
                p.goals == 1 -> "1 goal in this file isn’t imported here; restore the file on the website to bring it back."
                else -> "${p.goals} goals in this file aren’t imported here; restore the file on the website to bring them back."
            },
            confirmTitle = "Replace your whole Logbook with this backup?",
            confirmText = (if (p.lost > 0) "${plural(p.lost, "entry", "entries")} on this phone will be deleted and any" else "Any") +
                " newer edits will be lost" + (if (syncOn) ", here and on every synced device" else "") + ". This can’t be undone.",
        )
    }

    /** The note after a merge or a replace: the store's [message], and where the entries go next (the website's toasts). */
    fun done(message: String, merged: Boolean, syncOn: Boolean): String = when {
        !merged -> message
        syncOn -> "$message The merged entries sync next."
        else -> "$message These entries stay only on this phone."
    }

    /** The note when a file can't be restored (the website's notice). */
    fun failed(message: String) = "Import failed: $message"
}

object LogbookBackupWords {
    const val EXPORT = "Export backup"
    const val RESTORE = "Restore or merge a backup"
    const val RECOVER = "Save raw recovery file"
    const val SYNC_NOW = "Sync now"
    const val EXPORT_LOCKED = "Export is blocked because the Logbook on this phone could not be read. Use Save raw recovery file."
    const val NO_RAW = "There is no saved Logbook file on this phone to recover."
    const val RECOVERED = "Recovery file saved. It has the Logbook exactly as it was on this phone."
    const val TOO_BIG = "Import failed: Backup must be under 5 MB."
    const val NOT_SAVED = "The file could not be written. Nothing was saved."
    const val NOT_READ = "Import failed: the file could not be read."

    /**
     * The note after an export: [goals] is how many wing goals went in, or null when they couldn't be read (no pilot
     * connected, or no network), so the file has entries only.
     */
    fun exported(goals: Int?): String = when {
        goals == null -> "Backup saved with entries only: the wing’s goals couldn’t be read. It contains private notes."
        goals == 0 -> "Backup saved. It contains private notes."
        else -> "Backup saved, with ${plural(goals, "wing goal")}. It contains private notes."
    }
}

private fun plural(n: Int, one: String, many: String = "${one}s") = "$n ${if (n == 1) one else many}"
