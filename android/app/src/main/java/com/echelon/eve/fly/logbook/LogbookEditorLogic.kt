package com.echelon.eve.fly.logbook

import com.echelon.eve.core.logbook.Draft
import com.echelon.eve.core.logbook.EntryFields
import com.echelon.eve.core.logbook.LogbookRules
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

// The editor's decisions without Android or Compose, for JVM tests: the field limits and the counter, which field an
// error belongs to, the pilot choices, and what to do with a saved draft when the editor opens and when it is left
// (ui/screens/logbook.js: restoreDraft, lossToJournal, editEntry, saveDraft).

/** The editor's fields, so an error can be shown at the one it concerns. */
enum class EditorField { Title, Notes, Pilot, Date, Focus }

/** What the editor was opened for: a new entry, an edit of [Edit.id], or a new entry from the loss [FromLoss.lossId]. */
sealed interface EditorMode {
    data object New : EditorMode
    data class Edit(val id: String) : EditorMode
    data class FromLoss(val lossId: Long) : EditorMode

    /** The id the draft is kept under: the entry being edited, or null for a new one. */
    val editingId: String? get() = (this as? Edit)?.id

    /**
     * The mode the editor starts in when it comes back ([started]: its form was already filled once, and it is shown
     * again after a tab switch, process death or a configuration change). A loss's text was kept as the draft, so the
     * editor then starts like a new entry and recovers it, instead of offering to replace the user's edits with the loss.
     */
    fun resumed(started: Boolean): EditorMode = if (started && this is FromLoss) New else this

    companion object {
        fun of(editingId: String?, lossId: Long?): EditorMode = when {
            editingId != null -> Edit(editingId)
            lossId != null -> FromLoss(lossId)
            else -> New
        }
    }
}

/** How the editor starts, once the journal, the draft and (for a loss) the loss are read. */
sealed interface EditorStart {
    /** Show [fields]; [recovered] when they are the saved draft; [focusNotes] puts the cursor at the end of the notes. */
    data class Fill(val fields: EntryFields, val recovered: Boolean = false, val focusNotes: Boolean = false) : EditorStart

    /** A draft with text would be lost: ask [question] first, then show [fields] (or leave, keeping the draft). */
    data class AskReplace(val question: String, val fields: EntryFields, val focusNotes: Boolean = false) : EditorStart

    /** Nothing to edit: the entry or the loss isn't there. */
    data class Missing(val title: String, val message: String) : EditorStart
}

object LogbookEditorRules {
    const val TITLE_MAX = 160
    const val NOTES_MAX = 20_000

    const val RECOVERED = "Recovered your draft."
    const val REPLACE_WITH_LOSS = "Replace your current draft with this loss?"
    const val REPLACE_WITH_ENTRY = "Replace your current draft with this entry?"
    const val REPLACE_WITH_NEW = "Replace your current draft with a new entry?"
    const val LOSS_MISSING = "This loss isn't on this phone. Losses show up for pilots connected here after the next sync, once the pilot has allowed reading killmails."
    const val ENTRY_MISSING = "This entry no longer exists. It may have been deleted on another device."

    /** The text as the field keeps it: never more than the website's maxlength. */
    fun clipTitle(text: String) = text.take(TITLE_MAX)
    fun clipNotes(text: String) = text.take(NOTES_MAX)

    /** "18,240 / 20,000" once [text] is within a tenth of [max], else null. */
    fun counter(text: String, max: Int): String? = if (text.length >= max - max / 10) "${count(text.length)} / ${count(max)}" else null

    private fun count(n: Int) = String.format(Locale.US, "%,d", n)

    /** Whether the form holds words worth keeping (the website asks before replacing a draft with a title or notes). */
    fun hasText(f: EntryFields) = f.title.isNotBlank() || f.body.isNotBlank()

    /**
     * The pilot choices, as the website's pilot select builds them: "Both pilots", the app's pilots, everyone who has
     * already written an entry, and the form's own value; no blanks, no repeats.
     */
    fun pilotOptions(appPilots: List<String>, authors: List<String>, current: String): List<String> =
        (listOf(LogbookRules.BOTH) + appPilots + authors + current).filter { it.isNotBlank() }.distinct()

    /** The focus choices: the website's list, and an unknown focus a newer website saved, so an edit keeps it. */
    fun focusOptions(current: String): List<String> = (LogbookRules.CATEGORIES + current).filter { it.isNotBlank() }.distinct()

    /** A new form: dated [today], about the flying [pilot] (or both pilots when none is flying). */
    fun blank(today: String, pilot: String?) = EntryFields(date = today, pilot = pilot?.takeIf { it.isNotBlank() } ?: LogbookRules.BOTH)

    /** Today in the device's time zone, as the entry stores it (model.js localDate). */
    fun today(zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now()): String = now.atZone(zone).toLocalDate().toString()

    /** The Material date picker counts days as UTC midnights. */
    fun pickerMillis(date: String): Long? = runCatching { LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
    fun pickedDate(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()

    // Each of LogbookRules.problem's messages, found by asking it about a form with one thing wrong, so a change of
    // wording there can't send an error to the wrong field.
    private val fieldByMessage: Map<String, EditorField> by lazy {
        val ok = EntryFields(title = "Title", body = "Notes", date = "2026-01-01", pilot = LogbookRules.BOTH, category = LogbookRules.DEFAULT_CATEGORY)
        listOf(
            ok.copy(title = "") to EditorField.Title,
            ok.copy(title = "x".repeat(TITLE_MAX + 1)) to EditorField.Title,
            ok.copy(body = "") to EditorField.Notes,
            ok.copy(body = "x".repeat(NOTES_MAX + 1)) to EditorField.Notes,
            ok.copy(date = "") to EditorField.Date,
            ok.copy(date = "2026-02-30") to EditorField.Date,
            ok.copy(pilot = "") to EditorField.Pilot,
            ok.copy(pilot = "x".repeat(101)) to EditorField.Pilot,
            ok.copy(category = "x".repeat(41)) to EditorField.Focus,
        ).mapNotNull { (f, field) -> LogbookRules.problem(f)?.let { it to field } }.toMap()
    }

    /** The field an error message is about, or null for one about the whole entry (shown above the buttons). */
    fun fieldOf(message: String?): EditorField? = message?.let { fieldByMessage[it] }

    /**
     * How the editor starts (the website's restoreDraft, editEntry and lossToJournal):
     * - from a loss: the loss's fields, after asking when a draft with text would be replaced; Missing without the loss;
     * - an edit: its own draft when there is one with text, else the saved entry, after asking when another draft with
     *   text would be replaced; Missing without the entry;
     * - new: the draft when it holds text (a draft of an edit whose entry is gone counts as new, as on the website),
     *   else a blank form, after asking when the draft with text is an edit of another entry.
     */
    fun start(mode: EditorMode, draft: Draft?, entryIds: Set<String>, entry: EntryFields?, loss: EntryFields?, blank: EntryFields): EditorStart {
        val kept = draft?.takeIf { hasText(it.fields) }?.let { d -> if (d.editingId != null && d.editingId !in entryIds) d.copy(editingId = null) else d }
        return when (mode) {
            is EditorMode.FromLoss -> when {
                loss == null -> EditorStart.Missing("Loss not found", LOSS_MISSING)
                kept != null -> EditorStart.AskReplace(REPLACE_WITH_LOSS, loss, focusNotes = true)
                else -> EditorStart.Fill(loss, focusNotes = true)
            }
            is EditorMode.Edit -> when {
                entry == null || mode.id !in entryIds -> EditorStart.Missing("Entry not found", ENTRY_MISSING)
                kept != null && kept.editingId == mode.id -> EditorStart.Fill(kept.fields, recovered = kept.fields != entry)
                kept != null -> EditorStart.AskReplace(REPLACE_WITH_ENTRY, entry)
                else -> EditorStart.Fill(entry)
            }
            EditorMode.New -> when {
                kept != null && kept.editingId == null -> EditorStart.Fill(kept.fields, recovered = true)
                kept != null -> EditorStart.AskReplace(REPLACE_WITH_NEW, blank)
                else -> EditorStart.Fill(blank)
            }
        }
    }

    /**
     * Whether [current] holds words that aren't saved: text that differs from the saved entry ([saved], null for a new
     * one). Leaving then asks "Keep draft" or "Discard", and the draft is written; otherwise there's nothing to keep.
     */
    fun unsaved(current: EntryFields, saved: EntryFields?): Boolean = hasText(current) && current != saved

    /**
     * Whether to offer "Save as new entry": an edit whose entry is no longer in the journal ([entryIds], once [loaded]),
     * deleted meanwhile on another device. The store refuses to save it over an entry that isn't there.
     */
    fun offerSaveAsNew(mode: EditorMode, loaded: Boolean, entryIds: Set<String>): Boolean = loaded && mode is EditorMode.Edit && mode.id !in entryIds
}
