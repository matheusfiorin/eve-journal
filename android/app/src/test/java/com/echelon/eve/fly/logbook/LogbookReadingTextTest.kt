package com.echelon.eve.fly.logbook

import com.echelon.eve.fly.logbook.LogbookReadingText.Link
import org.junit.Assert.assertEquals
import org.junit.Test

class LogbookReadingTextTest {
    private fun urls(text: String) = LogbookReadingText.links(text).map { it.url }

    @Test fun theZkillboardLinkFromAddToJournalIsALink() {
        val body = "Lost a Heron in Tama to 3 attackers (final blow: Snuff Box).\nhttps://zkillboard.com/kill/9001/\n\nWhat happened, and what would I do differently?"
        val start = body.indexOf("https://")
        assertEquals(listOf(Link("https://zkillboard.com/kill/9001/", start, start + "https://zkillboard.com/kill/9001/".length)), LogbookReadingText.links(body))
    }

    @Test fun sentencePunctuationIsNotPartOfTheLink() {
        assertEquals(listOf("https://zkillboard.com/kill/1/"), urls("See https://zkillboard.com/kill/1/."))
        assertEquals(listOf("http://example.com/a"), urls("(http://example.com/a), then"))
        assertEquals(listOf("https://en.wikipedia.org/wiki/Heron_(ship)"), urls("https://en.wikipedia.org/wiki/Heron_(ship)"))
        assertEquals(listOf("https://a.example/x", "HTTPS://B.EXAMPLE/y?q=1&r=2"), urls("one https://a.example/x, two HTTPS://B.EXAMPLE/y?q=1&r=2!"))
    }

    @Test fun onlyWebAddressesAreLinks() {
        assertEquals(emptyList<String>(), urls("ftp://files.example, mailto:a@b.c, https:// and plain text"))
    }

    @Test fun theLineUnderTheTitle() {
        assertEquals("2026-12-08 · Decxus", LogbookReadingText.meta("2026-12-08", "Decxus"))
        assertEquals("2026-12-08", LogbookReadingText.meta("2026-12-08", ""))
    }
}
