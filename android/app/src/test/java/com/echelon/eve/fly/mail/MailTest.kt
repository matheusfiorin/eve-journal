package com.echelon.eve.fly.mail

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** EVE Mail as the app reads it: the Worker's snapshot (worker/pilotdata.js stepMail) and a body from /api/mail. */
class MailTest {
    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    private val stored = obj(
        """{"mails":[
             {"id":11,"from":9000000201,"subject":"Fleet tonight","time":"2026-12-01T18:00:00Z","labels":[1,4],"read":false,"to":[[98999901,"corporation"]]},
             {"id":12,"from":9000000202,"subject":"Re: ore","time":"2026-12-03T09:00:00Z","labels":[1],"read":true,"to":[[2124810474,"character"]]},
             {"id":13,"from":9000000203,"subject":"Mining op","time":"2026-12-02T09:00:00Z","labels":[],"read":false,"to":[[145000001,"mailing_list"]]},
             {"subject":"no id"}],
           "labels":[{"id":1,"name":"Inbox","unread":7},{"id":2,"name":"Sent","unread":0},{"id":4,"name":"[Corp]","unread":1,"color":"#ffffff"},{"id":5,"unread":0}],
           "lists":[{"id":145000001,"name":"Miners United"}]}""",
    )

    @Test fun `headers parse newest first and skip mails without an id`() {
        val box = parseMailBox(stored)
        assertEquals(listOf(12L, 13L, 11L), box.mails.map { it.id })
        val fleet = box.mails.last()
        assertEquals(9000000201L, fleet.from)
        assertFalse(fleet.read)
        assertEquals(listOf(1, 4), fleet.labels)
        assertEquals(listOf(98999901L to "corporation"), fleet.to)
        assertEquals("Inbox", box.labels.first().name)
        assertEquals("Miners United", box.lists.single().name)
    }

    @Test fun `groups follow ESI's labels then the mailing lists`() {
        val groups = groupsFor(parseMailBox(stored))
        assertEquals(listOf("label:1", "label:2", "label:4", "label:5", "list:145000001"), groups.map { it.key })
        val inbox = groups.first()
        assertEquals(7, inbox.unread) // ESI's count covers mails older than the 50 kept
        assertEquals(listOf(12L, 11L), inbox.mails.map { it.id })
        assertEquals(listOf(11L), groups[2].mails.map { it.id })
        val list = groups.last()
        assertTrue(list.isList)
        assertEquals(1, list.unread)
        assertEquals(listOf(13L), list.mails.map { it.id })
    }

    @Test fun `without labels from ESI the mails' built-in labels stand in`() {
        val box = parseMailBox(obj("""{"mails":[{"id":1,"time":"2026-12-01T00:00:00Z","labels":[4,1],"read":false},{"id":2,"time":"2026-12-02T00:00:00Z","labels":[1],"read":true}]}"""))
        val groups = groupsFor(box)
        assertEquals(listOf("Inbox", "[Corp]"), groups.map { it.name })
        assertEquals(listOf(1, 1), groups.map { it.unread })
    }

    @Test fun `the inbox opens on the group asked for, else Inbox, else the first with mail`() {
        val groups = groupsFor(parseMailBox(stored))
        assertEquals("label:4", pickGroup(groups, "label:4")?.key)
        assertEquals("label:1", pickGroup(groups, "label:99")?.key)
        assertEquals("list:145000001", pickGroup(groups.filter { it.key != "label:1" && !it.key.startsWith("label") }, null)?.key)
        assertNull(pickGroup(emptyList(), null))
    }

    @Test fun `names are asked for senders and people, never for mailing lists`() {
        val box = parseMailBox(stored)
        assertEquals(setOf(9000000201L, 9000000202L, 9000000203L, 98999901L, 2124810474L), box.nameIds().toSet())
        val names = mapOf(98999901L to "Echelon Corp")
        assertEquals("Miners United", recipientName(145000001L to "mailing_list", names, box.lists))
        assertEquals("Echelon Corp", recipientName(98999901L to "corporation", names, box.lists))
        assertEquals("Pilot 5", recipientName(5L to "character", names, box.lists))
    }

    @Test fun `the body keeps breaks, bold, italic and web links and drops every other tag`() {
        val t = parseMailBody("""<font size="12" color="#bfffffff">Hi <b>pilots</b>,<br><br><br><br>Form up at <i>Jita</i>.<br>See <a href="https://example.com/fleet?a=1&amp;b=2">the doc</a></font>""")
        assertEquals("Hi pilots,\n\nForm up at Jita.\nSee the doc", t.text)
        val bold = t.spans.single { it.bold }
        assertEquals("pilots", t.text.substring(bold.start, bold.end))
        val italic = t.spans.single { it.italic }
        assertEquals("Jita", t.text.substring(italic.start, italic.end))
        val link = t.spans.single { it.url != null }
        assertEquals("https://example.com/fleet?a=1&b=2", link.url)
        assertEquals("the doc", t.text.substring(link.start, link.end))
    }

    @Test fun `in-game and unsafe links open nothing`() {
        val t = parseMailBody("""<a href="showinfo:1377//2124810474">Matheus</a> <a href="javascript:alert(1)">x</a> <a href='http://ok.example'>ok</a>""")
        assertEquals("Matheus x ok", t.text)
        val game = t.spans.filter { it.gameLink }
        assertEquals(listOf("Matheus", "x"), game.map { t.text.substring(it.start, it.end) })
        assertTrue(game.all { it.url == null })
        assertEquals("http://ok.example", t.spans.single { it.url != null }.url)
        assertNull(webUrl("file:///etc/passwd"))
        assertNull(webUrl("https://exa mple.com"))
        assertNull(webUrl("https://" + "a".repeat(3000)))
    }

    @Test fun `entities decode and script text stays plain`() {
        val t = parseMailBody("""1 &lt; 2 &amp;&amp; &quot;ok&quot; &#233;t&#xE9; <script>alert(1)</script>&bogus;""")
        assertEquals("1 < 2 && \"ok\" été alert(1)&bogus;", t.text)
        assertTrue(t.spans.isEmpty())
    }

    @Test fun `leading and trailing blank lines go and spans move with the text`() {
        val t = parseMailBody("<br><br>  <b>Top</b><br><br>")
        assertEquals("Top", t.text)
        assertEquals(listOf(MailSpan(0, 3, bold = true)), t.spans)
        assertEquals(MailText("", emptyList()), parseMailBody(""))
    }
}
