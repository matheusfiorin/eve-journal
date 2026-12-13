package com.echelon.eve.fly.alerts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant

// Planetary extractor alerts, without Android: the same hourly job as mail and calendar (PilotAlertWork.kt) reads each
// signed-in pilot's colonies from their own session and tells an extractor that ran out (the Worker's Discord rule in
// worker/alerts.js: one per planet and expiry, within three days) and, when switched on, one that ends within 24 hours
// (colonies.js SOON). Only this phone's pilots: the wingmate's colonies never raise an alert here. Expiry times are as
// of the pilot's last look at the colony in game, which is also when a restarted extractor gets its new expiry.

enum class ExtractorAlertKind(val id: String, val label: String, val summary: String, val onByDefault: Boolean) {
    Expired("extractor", "Extractor expired", "An extractor on one of your colonies stopped", true),
    Soon("extractor-soon", "Extractor ending soon", "An extractor stops within 24 hours", false),
}

/** One colony as the alert needs it; [extractors] pairs a product type with its expiry (epoch ms), null when ESI gave none. */
data class AlertPlanet(val id: Long, val type: String, val system: Long?, val extractors: List<Pair<Long, Long?>>)

/** An extractor that stopped more than this long ago is never told (the Worker's window). */
const val EXTRACTOR_WINDOW_MS = 3L * 24 * 3600 * 1000
/** How far ahead "ending soon" looks (colonies.js SOON). */
const val EXTRACTOR_SOON_WINDOW_MS = 24L * 3600 * 1000

/**
 * [told] holds the keys already told ("extractor:<pilot>:<planet>:<expiry>", "extractor-soon:…"); a restarted extractor
 * has a new expiry, so a new key. [looked] holds "<kind>:<pilot>" once that kind has looked at that pilot: the first look
 * takes the colonies as they are and tells nothing, so switching on (or a new phone) is never a burst of old news.
 */
data class ExtractorMemory(val told: Set<String> = emptySet(), val looked: Set<String> = emptySet())

/** One notification; [key] is also its tag, [route] the screen a tap opens (Plan › Planets on that colony). */
data class ExtractorAlert(val kind: ExtractorAlertKind, val key: String, val pilotId: Long, val title: String, val body: String, val route: String)

data class ExtractorRun(val alerts: List<ExtractorAlert>, val memory: ExtractorMemory)

/** The Worker's {planets:[{id, type, system, pins:{ext:[[product, expiry, …]]}}]} as the alert reads it. */
fun alertPlanets(value: JsonObject): List<AlertPlanet> = (value["planets"] as? JsonArray).orEmpty().mapNotNull { p ->
    val o = p as? JsonObject ?: return@mapNotNull null
    val id = o["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
    val ext = ((o["pins"] as? JsonObject)?.get("ext") as? JsonArray).orEmpty().mapNotNull { row ->
        val r = row as? JsonArray ?: return@mapNotNull null
        val product = r.getOrNull(0)?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
        product to r.getOrNull(1)?.jsonPrimitive?.contentOrNull?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    }
    AlertPlanet(id, o["type"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["system"]?.jsonPrimitive?.longOrNull, ext)
}

/** "gas_giant" → "Gas giant" (colonies.js planetName). */
fun planetName(type: String): String = type.ifBlank { "unknown" }.replace('_', ' ').replaceFirstChar { it.uppercase() }

/**
 * What to tell for these pilots ([PilotInbox.planets]; null when it could not be read this time, which keeps that
 * pilot's memory). A kind that is off tells nothing and forgets its look, so switching it on starts over.
 */
fun evaluateExtractorAlerts(
    inboxes: List<PilotInbox>,
    enabled: Set<ExtractorAlertKind>,
    memory: ExtractorMemory,
    now: Long,
    names: InboxNames = InboxNames { null },
): ExtractorRun {
    val alerts = mutableListOf<ExtractorAlert>()
    var told = memory.told
    var looked = memory.looked.filter { l -> enabled.any { l.startsWith("${it.id}:") } }.toSet()
    val several = inboxes.size > 1
    for (kind in enabled) for (inbox in inboxes) {
        val planets = inbox.planets ?: continue
        val due = planets.mapNotNull { pl -> due(kind, pl, now)?.let { (ends, at) -> Triple(pl, ends, "${kind.id}:${inbox.pilotId}:${pl.id}:$at") } }
        val first = "${kind.id}:${inbox.pilotId}" !in looked
        if (!first) due.filter { it.third !in memory.told }.forEach { (pl, ends, key) -> alerts += alert(kind, inbox, pl, ends, key, several, now, names) }
        // This pilot's keys of this kind are now exactly the ones still due; the rest of the memory stays as it was.
        told = told.filterNot { it.startsWith("${kind.id}:${inbox.pilotId}:") }.toSet() + due.map { it.third }
        looked = looked + "${kind.id}:${inbox.pilotId}"
    }
    return ExtractorRun(alerts, ExtractorMemory(told, looked))
}

/** The extractors of [pl] that [kind] tells about at [now], and the expiry that names them (null: nothing due). */
private fun due(kind: ExtractorAlertKind, pl: AlertPlanet, now: Long): Pair<List<Pair<Long, Long>>, Long>? {
    val ends = pl.extractors.mapNotNull { (product, end) -> end?.let { product to it } }.filter { (_, end) ->
        when (kind) {
            ExtractorAlertKind.Expired -> end <= now && now - end < EXTRACTOR_WINDOW_MS
            ExtractorAlertKind.Soon -> end > now && end - now < EXTRACTOR_SOON_WINDOW_MS
        }
    }
    if (ends.isEmpty()) return null
    // The Worker's key uses the latest stop; ending soon is about the first one to stop.
    return ends to if (kind == ExtractorAlertKind.Expired) ends.maxOf { it.second } else ends.minOf { it.second }
}

private fun hours(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(1)
    return if (m < 60) "${m}m" else if (m % 60 == 0L) "${m / 60}h" else "${m / 60}h ${m % 60}m"
}

/** "Lava planet in Jita: Aqueous Liquids." Names that are not known yet are left out rather than shown as numbers. */
private fun alert(kind: ExtractorAlertKind, inbox: PilotInbox, pl: AlertPlanet, ends: List<Pair<Long, Long>>, key: String, several: Boolean, now: Long, names: InboxNames): ExtractorAlert {
    val who = if (several) "${inbox.pilotName}: " else ""
    val where = "${planetName(pl.type)} planet" + (pl.system?.let(names::name)?.let { " in $it" } ?: "")
    val products = ends.mapNotNull { names.name(it.first) }.distinct()
    val what = if (products.isEmpty()) "" else ": ${products.joinToString(", ")}"
    val title = when (kind) {
        ExtractorAlertKind.Expired -> if (ends.size == 1) "${who}Extractor expired" else "$who${ends.size} extractors expired"
        ExtractorAlertKind.Soon -> "${who}Extractor ends in ${hours(ends.minOf { it.second } - now)}"
    }
    val action = if (kind == ExtractorAlertKind.Expired) "Restart it in game." else "Restart it in game before it stops."
    return ExtractorAlert(kind, key, inbox.pilotId, title, "$where$what. $action", "Plan/planets/${pl.id}")
}
