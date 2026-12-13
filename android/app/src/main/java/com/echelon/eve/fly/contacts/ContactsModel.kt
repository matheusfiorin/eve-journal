package com.echelon.eve.fly.contacts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Locale

// EVE contacts without Android: the Worker's value (operations.contacts.value, worker/pilotdata.js stepContacts), the
// standing's colour band, and the list grouped by label and filtered by a search.

enum class ContactKind(val key: String, val label: String) {
    Character("character", "Character"),
    Corporation("corporation", "Corporation"),
    Alliance("alliance", "Alliance"),
    Faction("faction", "Faction");

    companion object {
        fun of(key: String?): ContactKind? = entries.firstOrNull { it.key == key }
    }
}

/** One contact: [standing] runs from -10 to +10; [labels] are the ids of the pilot's contact labels it carries. */
data class Contact(
    val id: Long,
    val kind: ContactKind,
    val standing: Double,
    val labels: List<Long> = emptyList(),
    val watched: Boolean = false,
    val blocked: Boolean = false,
)

data class ContactLabel(val id: Long, val name: String)

/** What the Worker kept: the contacts and the pilot's contact labels. */
data class ContactBook(val contacts: List<Contact>, val labels: List<ContactLabel>)

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true
private fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

/** The Worker's contacts value; a contact without an id, a known kind or a standing is skipped. */
fun parseContacts(value: JsonObject): ContactBook {
    val contacts = value["contacts"].objects().mapNotNull { o ->
        val standing = (o["standing"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() } ?: return@mapNotNull null
        Contact(
            id = o.long("id") ?: return@mapNotNull null,
            kind = ContactKind.of(o.text("type")) ?: return@mapNotNull null,
            standing = standing.coerceIn(-10.0, 10.0),
            labels = (o["labels"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.longOrNull }.orEmpty(),
            watched = o.flag("watched"),
            blocked = o.flag("blocked"),
        )
    }
    val labels = value["labels"].objects().mapNotNull { o -> ContactLabel(o.long("id") ?: return@mapNotNull null, o.text("name").orEmpty().ifBlank { "Label" }) }
    return ContactBook(contacts, labels)
}

/** The spec's colour bands: red below zero, blue from zero, dark blue from +5. */
enum class StandingBand { Bad, Good, Excellent }

fun bandOf(standing: Double): StandingBand = when {
    standing < 0 -> StandingBand.Bad
    standing >= 5 -> StandingBand.Excellent
    else -> StandingBand.Good
}

/** A standing as EVE writes it: a sign and one decimal ("+10.0", "-7.6", "0.0"). */
fun formatStanding(standing: Double): String {
    val text = String.format(Locale.US, "%.1f", standing)
    return if (standing > 0 && text != "0.0") "+$text" else if (text == "-0.0") "0.0" else text
}

/** A contact's name, or its kind and id until ESI has answered. */
fun contactName(c: Contact, names: Map<Long, String>): String = names[c.id] ?: "${c.kind.label} ${c.id}"

/** One block of the list: a label, or the contacts that carry none. [key] is stable across syncs. */
data class ContactGroup(val key: String, val name: String, val contacts: List<Contact>)

/** The chips over the list: every contact, the blues (standing from zero), the reds (below zero), the watched ones. */
enum class ContactFilter(val label: String) {
    All("All"),
    Positive("Positive"),
    Negative("Negative"),
    Watched("Watched");

    fun keeps(c: Contact): Boolean = when (this) {
        All -> true
        Positive -> bandOf(c.standing) != StandingBand.Bad
        Negative -> bandOf(c.standing) == StandingBand.Bad
        Watched -> c.watched
    }
}

/** How many contacts each chip keeps (with no search), for the counts on the chips. */
fun filterCounts(book: ContactBook): Map<ContactFilter, Int> = ContactFilter.entries.associateWith { f -> book.contacts.count(f::keeps) }

/**
 * The list grouped by label in ESI's order, then the contacts with no label; a contact with two labels sits in both, as in
 * EVE. Each group runs from the best standing to the worst, then by name. [query] keeps the contacts whose name, kind or
 * label contains it (any case), and [filter] those its chip keeps; groups left empty are dropped.
 */
fun groupContacts(book: ContactBook, names: Map<Long, String>, query: String = "", filter: ContactFilter = ContactFilter.All): List<ContactGroup> {
    val q = query.trim().lowercase(Locale.ROOT)
    // One group per label id: a repeated id would give two groups one key, which the lazy list refuses (it crashes).
    val labels = book.labels.distinctBy { it.id }
    val labelNames = labels.associate { it.id to it.name }
    val matches: (Contact) -> Boolean = { c ->
        filter.keeps(c) && (q.isEmpty() || contactName(c, names).lowercase(Locale.ROOT).contains(q) || c.kind.label.lowercase(Locale.ROOT).contains(q) ||
            c.labels.any { labelNames[it]?.lowercase(Locale.ROOT)?.contains(q) == true })
    }
    val order = compareByDescending<Contact> { it.standing }.thenBy { contactName(it, names).lowercase(Locale.ROOT) }
    val shown = book.contacts.filter(matches).sortedWith(order)
    val known = labelNames.keys
    val groups = labels.map { l -> ContactGroup("label:${l.id}", l.name, shown.filter { l.id in it.labels }) } +
        ContactGroup("none", if (book.labels.isEmpty()) "Contacts" else "No label", shown.filter { c -> c.labels.none { it in known } })
    return groups.filter { it.contacts.isNotEmpty() }
}

/** How many contacts sit in each band. */
fun bandCounts(book: ContactBook): Map<StandingBand, Int> = StandingBand.entries.associateWith { b -> book.contacts.count { bandOf(it.standing) == b } }
