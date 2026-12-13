package com.echelon.eve.fly.logbook

/**
 * The web links in an entry's notes, for the reading screen to make clickable (the zKillboard link that Add to journal
 * writes, or any http or https address a pilot pasted). Pure, for tests.
 */
object LogbookReadingText {
    /** One link: [url] and where it sits in the text ([start] inclusive, [end] exclusive). */
    data class Link(val url: String, val start: Int, val end: Int)

    private val URL = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
    // Punctuation that ends a sentence rather than the address ("see https://zkillboard.com/kill/1/.").
    private const val TRAILING = ".,;:!?)]}'\"…"

    fun links(text: String): List<Link> = URL.findAll(text).mapNotNull { m ->
        var url = m.value
        while (url.isNotEmpty() && url.last() in TRAILING) {
            // Keep a closing bracket that closes one opened inside the address (Wikipedia-style links).
            if (url.last() == ')' && url.count { it == '(' } >= url.count { it == ')' }) break
            url = url.dropLast(1)
        }
        // A bare scheme ("https://") is not a link.
        if (url.substringAfter("://").isEmpty()) null else Link(url, m.range.first, m.range.first + url.length)
    }.toList()

    /** The line under the title: "2026-12-09 · Fiofka". */
    fun meta(date: String, pilot: String): String = listOf(date, pilot).filter { it.isNotEmpty() }.joinToString(" · ")
}
