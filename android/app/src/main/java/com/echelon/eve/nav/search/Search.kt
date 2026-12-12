package com.echelon.eve.nav.search

import java.text.Normalizer
import java.util.Locale

// The global search's core, with no UI and no Android: what a result is, how a query scores against it, and the order
// the results come in. It is the website's command palette (ui/shell.js: sources, score, paletteRender) on the phone:
// screens, actions, solar systems and (the app's own) market items in one box. The index (what is searchable) and the screen come in later steps.

/**
 * What a result is. Equal scores keep the items' own order, so the index lists screens, then actions, then systems,
 * then market items.
 */
enum class SearchKind { Screen, Action, System, Item }

/**
 * Where a result leads, as plain data: the screen decides how to open it, the recents store keeps [id], and tests
 * compare values. [Screen.destination] is a `Destination` name ("Plan"), like the routes in nav/Routes.kt.
 */
sealed interface SearchTarget {
    val id: String

    data class Screen(val destination: String, val key: String) : SearchTarget { override val id get() = "screen:$destination/$key" }
    data object Settings : SearchTarget { override val id get() = "settings" }
    /** A one-step action ("refresh", "fly-as:2117…"); the shell or a feature runs it. */
    data class Action(val action: String) : SearchTarget { override val id get() = "action:$action" }
    data class System(val systemId: Long) : SearchTarget { override val id get() = "system:$systemId" }
    /** A market item; opening it shows its prices (Plan › Market, with the type id as the screen's argument). */
    data class Item(val typeId: Long) : SearchTarget { override val id get() = "item:$typeId" }
}

/**
 * One searchable entry. [label] is what is matched and shown; [hint] is the second line (the tab of a screen, the
 * region and security of a system); [sec] is a system's true-sec, for its security light.
 */
data class SearchItem(
    val kind: SearchKind,
    val target: SearchTarget,
    val label: String,
    val hint: String = "",
    val sec: Double? = null,
) {
    val id: String get() = target.id
    /** [label] folded once, when the index is built, not on every keystroke. */
    internal val folded: String = Search.fold(label)
}

/** What the box shows: with an empty query, [recent] then screens and actions in [items]; with a query, only [items]. */
data class SearchResults(val query: String, val recent: List<SearchItem>, val items: List<SearchItem>) {
    val all: List<SearchItem> get() = recent + items
    val isEmpty: Boolean get() = recent.isEmpty() && items.isEmpty()
}

object Search {
    /** The website's cap on results (paletteRender's slice(0, 40)). */
    const val LIMIT = 40
    /** How many picks the recents list keeps. */
    const val RECENTS = 5

    /**
     * Lower case without accents, one character for one character, so an index in the folded text is the same index
     * in the original (for the highlight). "Café" → "cafe", "Łódź" → "lodz". EVE's names are English, so the website's
     * results don't change. Labels are expected composed (NFC), as every string from ESI and the app is.
     */
    fun fold(s: String): String {
        val out = StringBuilder(s.length)
        for (c in s) out.append(foldChar(c))
        return out.toString()
    }

    // Letters with a stroke have no decomposed form, so NFD leaves them alone.
    private val STROKES = mapOf('ø' to 'o', 'Ø' to 'o', 'ł' to 'l', 'Ł' to 'l', 'đ' to 'd', 'Đ' to 'd', 'ħ' to 'h', 'Ħ' to 'h')

    private fun foldChar(c: Char): Char {
        if (c.code < 128) return c.lowercaseChar()
        STROKES[c]?.let { return it }
        val bare = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
        return bare.lowercase(Locale.ROOT).singleOrNull() ?: c.lowercaseChar()
    }

    /**
     * The website's score, on folded text: 3 when [s] starts with [q], 2 when a word of it does (after a space),
     * 1 when [q]'s letters appear in [s] in order, else 0.
     */
    fun score(q: String, s: String): Int = score(q, " $q", s)

    /** [score] with " q" built once per query rather than once per item. */
    private fun score(q: String, spaced: String, s: String): Int {
        if (s.startsWith(q)) return 3
        if (s.contains(spaced)) return 2
        var i = 0
        for (c in s) if (i < q.length && c == q[i]) i++
        return if (i == q.length) 1 else 0
    }

    /**
     * Ranks [items] for [query], as paletteRender does. An empty query lists the [recents] (ids, newest first; ids no
     * longer in [items] are skipped) and then every screen and action, never systems or market items. A query keeps the
     * items that score, best first; equal scores keep [items]' order. Both are cut at [limit].
     */
    fun rank(query: String, items: List<SearchItem>, recents: List<String> = emptyList(), limit: Int = LIMIT): SearchResults {
        val cap = limit.coerceAtLeast(0)
        val q = fold(query.trim())
        if (q.isEmpty()) {
            // The first item with an id wins, as it does in the list below.
            val byId = HashMap<String, SearchItem>().apply { items.forEach { putIfAbsent(it.id, it) } }
            val recent = recents.distinct().mapNotNull { byId[it] }.take(minOf(RECENTS, cap))
            val seen = recent.mapTo(HashSet()) { it.id }
            val rest = items.filter { (it.kind == SearchKind.Screen || it.kind == SearchKind.Action) && it.id !in seen }.take(cap - recent.size)
            return SearchResults(query, recent, rest)
        }
        // One pass into a list per score, each in [items]' order: the stable sort's result, without sorting ~28,000 rows
        // (a one-letter query matches nearly all of them) to keep 40.
        val spaced = " $q"
        val tiers = List(3) { ArrayList<SearchItem>() }
        for (item in items) { val s = score(q, spaced, item.folded); if (s > 0) tiers[3 - s].add(item) }
        val out = ArrayList<SearchItem>(cap)
        for (tier in tiers) for (item in tier) { if (out.size >= cap) break; out.add(item) }
        return SearchResults(query, emptyList(), out)
    }

    /**
     * The characters of [label] that [query] matched, for the bold in a result: the prefix, the word, or the letters
     * of the in-order match. Empty when it doesn't match.
     */
    fun highlight(query: String, label: String): List<Int> = matched(fold(query.trim()), fold(label))

    /** [highlight] for an indexed item, without folding its label again for every row drawn. */
    fun highlight(query: String, item: SearchItem): List<Int> = matched(fold(query.trim()), item.folded)

    private fun matched(q: String, s: String): List<Int> {
        if (q.isEmpty()) return emptyList()
        return when (score(q, s)) {
            3 -> q.indices.toList()
            2 -> (s.indexOf(" $q") + 1).let { start -> (start until start + q.length).toList() }
            1 -> buildList { var i = 0; s.forEachIndexed { at, c -> if (i < q.length && c == q[i]) { add(at); i++ } } }
            else -> emptyList()
        }
    }

    /** The recents list after picking [id]: it goes first, without repeats, at most [max] entries. */
    fun remember(recents: List<String>, id: String, max: Int = RECENTS): List<String> = (listOf(id) + recents.filter { it != id }).take(max.coerceAtLeast(0))
}
