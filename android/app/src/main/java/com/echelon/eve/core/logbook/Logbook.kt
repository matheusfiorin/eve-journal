package com.echelon.eve.core.logbook

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.killmails.KillRole
import com.echelon.eve.fly.killmails.KillmailRef
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.time.LocalDate

// The Logbook's entries as the website keeps them (model.js validateBackup, ui/screens/logbook.js): a private note
// with a title, the pilot it's about, a date and a focus. A record is kept as the JSON it came as, so fields a newer
// website build added survive an edit made on the phone; these helpers read and change only the fields the app knows.

/** One entry as a screen reads it; [record] is the full JSON. */
data class Entry(val record: JsonObject) {
    private fun s(k: String) = (record[k] as? JsonPrimitive)?.contentOrNull
    val id: String get() = s("id") ?: ""
    val title: String get() = s("title") ?: ""
    val pilot: String get() = s("pilot") ?: ""
    val date: String get() = s("date") ?: ""
    val body: String get() = s("body") ?: ""
    /** The website shows an entry with no focus as an Adventure. */
    val category: String get() = s("category")?.takeIf { it.isNotEmpty() } ?: LogbookRules.DEFAULT_CATEGORY
    val updatedAt: Long get() = (record["updatedAt"] as? JsonPrimitive)?.longOrNull ?: 0
}

/** The writing form's fields, as text (the website's journal form). */
data class EntryFields(
    val title: String = "", val body: String = "", val date: String = "", val pilot: String = "",
    val category: String = LogbookRules.DEFAULT_CATEGORY,
) {
    companion object {
        fun of(e: Entry) = EntryFields(e.title, e.body, e.date, e.pilot, e.category)
    }
}

object LogbookRules {
    /** The website's Focus choices, in its order. */
    val CATEGORIES = listOf("Adventure", "Milestone", "Lesson learned", "Fleet", "Industry")
    const val DEFAULT_CATEGORY = "Adventure"
    /** What the pilot field offers besides the two pilots. */
    const val BOTH = "Both pilots"
    private val DATE = Regex("""^\d{4}-\d{2}-\d{2}$""")

    /** Why the form can't be saved, in plain words (validateBackup's limits), or null. */
    fun problem(f: EntryFields): String? = when {
        f.title.isBlank() -> "Give the entry a title."
        f.title.trim().length > 160 -> "Keep the title under 160 characters."
        f.body.isBlank() -> "Write a few words in the entry."
        f.body.trim().length > 20_000 -> "Keep the entry under 20,000 characters."
        !DATE.matches(f.date) || runCatching { LocalDate.parse(f.date) }.isFailure -> "Pick the entry's date."
        f.pilot.isBlank() || f.pilot.length > 100 -> "Pick the pilot the entry is about."
        f.category.length > 40 -> "Pick a focus from the list."
        else -> null
    }

    /**
     * The record to save: [prior] (null for a new entry) with the form's fields, as the website builds it (`{...prior,
     * ...fields}` with the title and body trimmed). Fields this app doesn't know stay. [updatedAt] comes from
     * [JournalCalls.editedAt]; [LogbookStore.save] checks the result with the website's rules before it is kept.
     */
    fun apply(prior: Entry?, f: EntryFields, id: String, updatedAt: Long): JsonObject {
        val base = prior?.record?.toMutableMap() ?: mutableMapOf()
        base["title"] = JsonPrimitive(f.title.trim())
        base["pilot"] = JsonPrimitive(f.pilot)
        base["date"] = JsonPrimitive(f.date)
        base["body"] = JsonPrimitive(f.body.trim())
        base["category"] = JsonPrimitive(f.category)
        base["id"] = JsonPrimitive(prior?.id ?: id)
        base["updatedAt"] = JsonPrimitive(updatedAt)
        return JsonObject(base)
    }
}

/**
 * "Add to journal" on a loss (ui/screens/logbook.js lossToJournal): the form opens filled in, and nothing is saved until
 * the pilot saves it. Names come from the caller (EveNames), as the website's name() gives them.
 */
object LossEntry {
    fun fields(loss: KillmailRef, pilot: Pilot, ship: String, system: String, finalBlowCorp: String? = null): EntryFields {
        require(loss.role == KillRole.Loss) { "Only a loss goes to the journal." }
        val title = "Lost a $ship in $system"
        val attackers = "${loss.attackers} ${if (loss.attackers == 1) "attacker" else "attackers"}"
        val corp = finalBlowCorp?.let { " (final blow: $it)" }.orEmpty()
        val body = "$title to $attackers$corp.\nhttps://zkillboard.com/kill/${loss.id}/\n\nWhat happened, and what would I do differently?"
        return EntryFields(title = title, body = body, date = loss.time.take(10), pilot = pilot.displayName, category = "Lesson learned")
    }
}
