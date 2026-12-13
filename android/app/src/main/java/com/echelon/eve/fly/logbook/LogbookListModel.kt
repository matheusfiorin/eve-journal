package com.echelon.eve.fly.logbook

import com.echelon.eve.core.logbook.Entry
import com.echelon.eve.core.logbook.SyncStatus
import kotlinx.serialization.json.JsonPrimitive

// The Logbook list's rules, as the website's Logbook applies them (ui/screens/logbook.js renderEntries, model.js
// filterEntries): which entries and losses show, newest first, the summary figures and the count line. Pure Kotlin, so
// JVM tests check it, and LogbookListFilterParityTest checks the entry filter against model.js itself.

/** The website's "Show" choice: entries and losses, entries only, losses only. */
enum class LogbookShow(val label: String) { All("All"), Entries("Entries"), Losses("Losses") }

/** The list's search and filters. Empty strings mean any pilot, any focus. */
data class LogbookFilter(
    val query: String = "",
    val pilot: String = "",
    val category: String = "",
    val show: LogbookShow = LogbookShow.All,
)

/** A loss as the list shows it: names already resolved (EveNames), [date] the day of the loss (`YYYY-MM-DD`). */
data class LossLine(
    val id: Long,
    val date: String,
    val pilot: String,
    val ship: String,
    val system: String,
    val attackers: Int,
    val corp: String? = null,
) {
    /** "Lost a Heron in Tama" (lossTitle). */
    val title: String get() = "Lost a $ship in $system"
    /** "3 attackers · final blow by Some Corp" (lossLine). */
    val line: String get() = LogbookList.plural(attackers, "attacker") + (corp?.takeIf { it.isNotEmpty() }?.let { " · final blow by $it" } ?: "")
    /** What a screen reader says for the row's "Add to journal" button (the website's aria-label). */
    val addLabel: String get() = "Add the loss of $ship to the journal"
}

/** One row of the list: an entry written here or on the website, or a loss. */
sealed interface LogbookRow {
    val date: String
    val key: String

    data class Written(val entry: Entry) : LogbookRow {
        override val date: String get() = entry.date
        override val key: String get() = "entry:${entry.id}"
    }

    data class Lost(val loss: LossLine) : LogbookRow {
        override val date: String get() = loss.date
        override val key: String get() = "loss:${loss.id}"
    }
}

/** The summary: Entries, Last entry, This month, and Losses (shown only when there are any). */
data class LogbookStats(val entries: Int, val lastEntry: String?, val thisMonth: Int, val losses: Int)

/** What an empty list says: [title] is the website's bold lead, [message] the rest. */
data class LogbookEmpty(val title: String, val message: String)

/**
 * The list as the screen draws it. [filter] is the filter in effect (a pilot no longer offered falls back to all
 * pilots, as the website's select does), [pilots] the pilot chips, [count] the line under the filters.
 */
data class LogbookView(
    val rows: List<LogbookRow>,
    val stats: LogbookStats,
    val count: String,
    val empty: LogbookEmpty?,
    val pilots: List<String>,
    val filter: LogbookFilter,
)

object LogbookList {
    const val EMPTY_TITLE = "Every capsuleer starts somewhere."
    const val EMPTY_TEXT = "Write your first entry: what you flew, where you went, what you learned."
    const val NO_LOSSES_TITLE = "No losses recorded."
    const val NO_LOSSES_TEXT = "Ships you lose show up here after the next sync, once the pilot has allowed reading killmails."
    const val NO_MATCH_TEXT = "Try a different search or filter."

    /** The website's plural (ui/shared.js): "1 entry", "12 entries". */
    fun plural(n: Int, one: String, many: String = "${one}s") = "$n ${if (n == 1) one else many}"

    /** A string field as saved (the website compares the raw value: an entry with no focus is not an Adventure here). */
    private fun raw(e: Entry, key: String): String? = (e.record[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private val newestFirst = compareByDescending<String> { it }

    /**
     * model.js filterEntries: [pilot] and [category] match exactly, [query] (trimmed, case ignored) is looked for in
     * "title body"; newest date first, entries of the same day in their saved order. Saved entries always have a title
     * and a body (validateBackup requires both).
     */
    fun filterEntries(entries: List<Entry>, query: String = "", pilot: String = "", category: String = ""): List<Entry> {
        val needle = query.trim().lowercase()
        return entries.filter { e ->
            (pilot.isEmpty() || raw(e, "pilot") == pilot) && (category.isEmpty() || raw(e, "category") == category) &&
                (needle.isEmpty() || "${raw(e, "title").orEmpty()} ${raw(e, "body").orEmpty()}".lowercase().contains(needle))
        }.sortedWith(compareBy(newestFirst) { it.date })
    }

    /** The losses that match: same pilot, and the query in "Lost a <ship> in <system> <corp>". Newest first. */
    fun filterLosses(losses: List<LossLine>, query: String = "", pilot: String = ""): List<LossLine> {
        val needle = query.trim().lowercase()
        return losses.filter { l -> (pilot.isEmpty() || l.pilot == pilot) && (needle.isEmpty() || "${l.title} ${l.corp.orEmpty()}".lowercase().contains(needle)) }
            .sortedWith(compareBy(newestFirst) { it.date })
    }

    /** The pilot chips (authorFilter): the app's pilots, then every other author already used, each once. */
    fun pilots(appPilots: List<String>, entries: List<Entry>): List<String> =
        (appPilots + entries.mapNotNull { raw(it, "pilot") }).filter { it.isNotEmpty() }.distinct()

    /**
     * The list for [filter]: [today] is the phone's local date (`YYYY-MM-DD`, model.js localDate) for This month, and
     * [synced] says whether sync is on (the count line's "private, synced" or "private to this phone").
     */
    fun view(entries: List<Entry>, losses: List<LossLine>, filter: LogbookFilter, today: String, synced: Boolean, appPilots: List<String>): LogbookView {
        val pilots = pilots(appPilots, entries)
        val f = if (filter.pilot.isNotEmpty() && filter.pilot !in pilots) filter.copy(pilot = "") else filter
        val shown = if (f.show == LogbookShow.Losses) emptyList() else filterEntries(entries, f.query, f.pilot, f.category)
        // A loss has no focus, so choosing one hides them.
        val shownLosses = if (f.show == LogbookShow.Entries || f.category.isNotEmpty()) emptyList() else filterLosses(losses, f.query, f.pilot)
        val month = today.take(7)
        val stats = LogbookStats(
            entries = entries.size,
            lastEntry = entries.map { it.date }.sortedWith(newestFirst).firstOrNull(),
            thisMonth = if (month.isEmpty()) 0 else entries.count { it.date.startsWith(month) },
            losses = losses.size,
        )
        val filtered = shown.size != entries.size || f.show != LogbookShow.All || shownLosses.size != losses.size
        val count = if (!filtered) {
            plural(entries.size, "entry", "entries") + (if (losses.isNotEmpty()) " and ${plural(losses.size, "loss", "losses")}" else "") +
                " · " + if (synced) "private, synced" else "private to this phone"
        } else {
            listOfNotNull(
                "${shown.size} of ${plural(entries.size, "entry", "entries")}".takeIf { f.show != LogbookShow.Losses },
                "${shownLosses.size} of ${plural(losses.size, "loss", "losses")}".takeIf { losses.isNotEmpty() && f.show != LogbookShow.Entries },
            ).joinToString(" and ") + " match"
        }
        val rows = (shown.map { LogbookRow.Written(it) } + shownLosses.map { LogbookRow.Lost(it) }).sortedWith(compareBy(newestFirst) { it.date })
        val empty = if (rows.isNotEmpty()) null else when {
            f.show == LogbookShow.Losses -> if (losses.isNotEmpty()) LogbookEmpty("No losses match.", NO_MATCH_TEXT) else LogbookEmpty(NO_LOSSES_TITLE, NO_LOSSES_TEXT)
            entries.isNotEmpty() -> LogbookEmpty("No entries match.", NO_MATCH_TEXT)
            else -> LogbookEmpty(EMPTY_TITLE, EMPTY_TEXT)
        }
        return LogbookView(rows, stats, count, empty, pilots, f)
    }

    /** An entry row's second line: "Fiofka · Lesson learned · the start of the notes", on one line. */
    fun entryLine(e: Entry): String = listOf(e.pilot, e.category, excerpt(e.body)).filter { it.isNotEmpty() }.joinToString(" · ")

    /** The start of the notes on one line: runs of white space as one space, cut at 220 characters (the website's excerpt). */
    fun excerpt(body: String): String {
        val text = body.trim().replace(Regex("\\s+"), " ")
        return if (text.length > 220) "${text.take(220).trimEnd()}…" else text
    }

    /**
     * The Logbook row's live value on the Pilot hub: "Not synced" when the last sync failed, else the number of
     * entries once the journal is read; null keeps the row's summary. [warn] colours it.
     */
    data class HubValue(val text: String, val warn: Boolean = false)

    fun hubValue(loaded: Boolean, locked: Boolean, entries: Int, status: SyncStatus): HubValue? = when {
        locked -> HubValue("Can’t be read", warn = true)
        status.on && status.error != null -> HubValue("Not synced", warn = true)
        loaded -> HubValue(plural(entries, "entry", "entries"))
        else -> null
    }
}

/**
 * The one discreet line at the top of the Logbook about sync (spec §5): sync is on by default, so instead of a choice
 * the first open says once where entries go and where to turn it off. It shows on the first open with sync on and a
 * journal that can be read, stays for that visit, and never comes back once shown (the store remembers it in
 * `logbook-sync.json`) or dismissed.
 */
object LogbookNotice {
    const val TEXT = "Entries sync to the wing backend, stored encrypted and readable only by the pilot they belong to. Turn off in Settings → Logbook sync."
    const val DISMISS = "Dismiss the note about Logbook sync"

    /** Whether this open of the list is the one that shows the line: sync on, the journal readable, never shown before. */
    fun firstOpen(syncOn: Boolean, locked: Boolean, noticed: Boolean): Boolean = syncOn && !locked && !noticed

    /** Whether the line is drawn now: shown on this visit, not dismissed, and sync still on (turning it off hides it). */
    fun visible(shownThisVisit: Boolean, dismissed: Boolean, syncOn: Boolean, locked: Boolean): Boolean =
        shownThisVisit && !dismissed && syncOn && !locked
}
