package com.echelon.eve.fly.mail

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

// EVE mail without Android: the Worker's headers (operations.mail.value, worker/pilotdata.js stepMail), the inbox's
// groups by label and mailing list, and a mail body (GET /api/mail) turned into plain text with styled spans. The body
// is the sender's HTML-ish markup, so it is read from a short whitelist and never handed to a WebView or an HTML parser.

/** One mail header. [to] holds (id, kind) recipients: character, corporation, alliance or mailing_list. */
data class MailHeader(
    val id: Long,
    val from: Long?,
    val subject: String,
    val time: String,
    val labels: List<Int>,
    val read: Boolean,
    val to: List<Pair<Long, String>> = emptyList(),
)

data class MailLabel(val id: Int, val name: String, val unread: Int, val color: String? = null)
data class MailingList(val id: Long, val name: String)

/** What the Worker kept: the newest headers, the pilot's labels and the mailing lists they are on. */
data class MailBox(val mails: List<MailHeader>, val labels: List<MailLabel>, val lists: List<MailingList>)

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
private fun JsonElement?.recipients(): List<Pair<Long, String>> = (this as? JsonArray)?.mapNotNull { r ->
    val pair = r as? JsonArray ?: return@mapNotNull null
    val id = (pair.getOrNull(0) as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
    val kind = (pair.getOrNull(1) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
    id to kind
}.orEmpty()

/** The Worker's mail value; headers without an id are skipped, newest first. Missing labels or lists read as none. */
fun parseMailBox(value: JsonObject): MailBox {
    val mails = value["mails"].objects().mapNotNull { o ->
        MailHeader(
            id = o.long("id") ?: return@mapNotNull null,
            from = o.long("from"),
            subject = o.text("subject").orEmpty(),
            time = o.text("time").orEmpty(),
            labels = (o["labels"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty(),
            read = (o["read"] as? JsonPrimitive)?.booleanOrNull == true,
            to = o["to"].recipients(),
        )
    }.sortedByDescending { it.time }
    val labels = value["labels"].objects().mapNotNull { o ->
        val id = o.int("id") ?: return@mapNotNull null
        MailLabel(id, o.text("name")?.takeIf { it.isNotBlank() } ?: defaultLabelName(id), o.int("unread") ?: 0, o.text("color"))
    }
    val lists = value["lists"].objects().mapNotNull { o -> MailingList(o.long("id") ?: return@mapNotNull null, o.text("name").orEmpty().ifBlank { "Mailing list" }) }
    return MailBox(mails, labels, lists)
}

/** EVE's built-in labels, for a label ESI sent without a name. */
fun defaultLabelName(id: Int): String = when (id) {
    1 -> "Inbox"
    2 -> "Sent"
    4 -> "[Corp]"
    8 -> "[Alliance]"
    else -> "Label $id"
}

/** One tab of the inbox: a label, or a mailing list (its mails are the ones sent to it). [key] is stable across syncs. */
data class MailGroup(val key: String, val name: String, val unread: Int, val mails: List<MailHeader>, val isList: Boolean = false)

/**
 * The inbox grouped as EVE groups it: every label in ESI's order (with ESI's unread count, which covers mails older than
 * the 50 kept), then each mailing list. A mail can sit in more than one group (a corp mail is in Inbox and [Corp]). When
 * ESI sent no labels at all, the built-in ones the mails carry stand in.
 */
fun groupsFor(box: MailBox): List<MailGroup> {
    val labels = box.labels.ifEmpty {
        box.mails.flatMap { it.labels }.distinct().sorted().map { id -> MailLabel(id, defaultLabelName(id), box.mails.count { id in it.labels && !it.read }) }
    }
    val byLabel = labels.map { l -> MailGroup("label:${l.id}", l.name, l.unread, box.mails.filter { l.id in it.labels }) }
    val byList = box.lists.map { list ->
        val mails = box.mails.filter { m -> m.to.any { it.second == "mailing_list" && it.first == list.id } }
        MailGroup("list:${list.id}", list.name, mails.count { !it.read }, mails, isList = true)
    }
    return byLabel + byList
}

/** The group the inbox opens on: the one asked for if it still exists, else Inbox, else the first that has mail. */
fun pickGroup(groups: List<MailGroup>, wanted: String?): MailGroup? =
    groups.firstOrNull { it.key == wanted } ?: groups.firstOrNull { it.key == "label:1" } ?: groups.firstOrNull { it.mails.isNotEmpty() } ?: groups.firstOrNull()

/** The ids whose names the inbox and reader show: senders and recipients other than mailing lists. */
fun MailBox.nameIds(): List<Long> = (mails.mapNotNull { it.from } + mails.flatMap { m -> m.to.filter { it.second != "mailing_list" }.map { it.first } }).filter { it > 0 }.distinct()

/** A recipient's name: a mailing list by its list name, anyone else by [names], else a plain fallback. */
fun recipientName(r: Pair<Long, String>, names: Map<Long, String>, lists: List<MailingList>): String =
    if (r.second == "mailing_list") lists.firstOrNull { it.id == r.first }?.name ?: "Mailing list"
    else names[r.first] ?: when (r.second) { "corporation" -> "Corporation ${r.first}"; "alliance" -> "Alliance ${r.first}"; else -> "Pilot ${r.first}" }

// ── The body ──

/** A styled run of [MailText.text]: [start] inclusive, [end] exclusive. [url] is set only for http and https links. */
data class MailSpan(val start: Int, val end: Int, val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false, val url: String? = null, val gameLink: Boolean = false)

/** A mail body as text the app can show, with its styling as spans. */
data class MailText(val text: String, val spans: List<MailSpan>)

private val TAG = Regex("<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>")
private val HREF = Regex("""href\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
private val ENTITY = Regex("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,8});")
private const val MAX_URL = 2048

private fun decodeEntities(s: String): String = ENTITY.replace(s) { m ->
    val e = m.groupValues[1]
    when {
        e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.takeIf { it in 1..0x10FFFF && it !in 0xD800..0xDFFF }?.let { String(Character.toChars(it)) } ?: ""
        e.startsWith("#") -> e.substring(1).toIntOrNull()?.takeIf { it in 1..0x10FFFF && it !in 0xD800..0xDFFF }?.let { String(Character.toChars(it)) } ?: ""
        else -> when (e.lowercase()) { "lt" -> "<"; "gt" -> ">"; "amp" -> "&"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "; else -> m.value }
    }
}

/** A link target the reader may open: http or https only, nothing else (EVE's showinfo:, fitting:, javascript: …). */
fun webUrl(href: String): String? {
    val h = decodeEntities(href).trim()
    if (h.length > MAX_URL) return null
    // Scheme compared without a URL literal: the e2e scan (FR-012) rejects hard-coded hosts in the app's sources.
    val scheme = h.substringBefore(':', "").lowercase()
    val web = (scheme == "http" || scheme == "https") && h.startsWith("//", scheme.length + 1) && h.length > scheme.length + 3
    return h.takeIf { web && h.none { it.isWhitespace() || it.code < 0x20 } }
}

/**
 * EVE's mail markup as plain text and spans. Kept: line breaks (`<br>`, paragraphs), bold, italic, underline and links
 * (a web link carries its URL; an in-game link, such as showinfo:, is marked but opens nothing). Everything else (font,
 * colour, size, loc and any other tag) is dropped and its text kept; entities are decoded. Blank runs of more than one
 * empty line collapse, and the ends are trimmed.
 */
fun parseMailBody(html: String): MailText {
    val out = StringBuilder()
    val spans = mutableListOf<MailSpan>()
    var bold = 0; var italic = 0; var underline = 0
    val links = ArrayDeque<String?>() // each open <a>: its web URL, or null for an in-game or missing target
    fun append(text: String) {
        if (text.isEmpty()) return
        val start = out.length
        out.append(text)
        val url = links.lastOrNull { it != null }
        val game = links.isNotEmpty() && url == null
        if (bold > 0 || italic > 0 || underline > 0 || url != null || game) spans += MailSpan(start, out.length, bold > 0, italic > 0, underline > 0, url, game)
    }
    var at = 0
    for (m in TAG.findAll(html)) {
        append(decodeEntities(html.substring(at, m.range.first)))
        at = m.range.last + 1
        val closing = m.groupValues[1] == "/"
        when (m.groupValues[2].lowercase()) {
            "br" -> append("\n")
            "p", "div" -> if (out.isNotEmpty() && !out.endsWith("\n")) append("\n")
            "b", "strong" -> bold = (bold + if (closing) -1 else 1).coerceAtLeast(0)
            "i", "em" -> italic = (italic + if (closing) -1 else 1).coerceAtLeast(0)
            "u" -> underline = (underline + if (closing) -1 else 1).coerceAtLeast(0)
            "a" -> if (closing) { if (links.isNotEmpty()) links.removeLast() } else {
                val href = HREF.find(m.groupValues[3])?.let { h -> h.groupValues.drop(1).firstOrNull { it.isNotEmpty() } }
                val url = href?.let(::webUrl)
                links.addLast(url)
            }
        }
    }
    append(decodeEntities(html.substring(at)))
    // Collapse blank runs and trim, moving the spans with the text.
    val text = out.toString()
    val keep = BooleanArray(text.length) { true }
    var newlines = 0
    for (i in text.indices) {
        if (text[i] == '\n') { newlines++; if (newlines > 2) keep[i] = false } else if (text[i] != ' ' && text[i] != '\t' && text[i] != '\r') newlines = 0
        if (text[i] == '\r') keep[i] = false
    }
    var first = 0; while (first < text.length && (text[first].isWhitespace() || !keep[first])) first++
    var last = text.length - 1; while (last >= first && (text[last].isWhitespace() || !keep[last])) last--
    val map = IntArray(text.length + 1)
    val result = StringBuilder()
    for (i in text.indices) { map[i] = result.length; if (i in first..last && keep[i]) result.append(text[i]) }
    map[text.length] = result.length
    val moved = spans.mapNotNull { s -> MailSpan(map[s.start], map[s.end], s.bold, s.italic, s.underline, s.url, s.gameLink).takeIf { it.end > it.start } }
    return MailText(result.toString(), moved)
}
