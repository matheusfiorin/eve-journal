package com.echelon.eve.plan.starmap

import androidx.compose.ui.graphics.Color
import com.echelon.eve.ui.format.plural
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** One overlay as the web lists it (map.overlays): its halo colour (none for security and sov's per-owner colours) and the feed it reads. */
data class OverlayInfo(val key: String, val label: String, val color: Color?, val feed: String?) {
    /** The label without its time window, for sentences: "ship kills". */
    val noun: String get() = label.replace(Regex(" \\(.*\\)"), "").lowercase()

    companion object {
        fun parseAll(e: JsonElement): List<OverlayInfo> = e.jsonArray.map {
            val o = it.jsonObject
            OverlayInfo(o.getValue("key").jsonPrimitive.content, o.getValue("label").jsonPrimitive.content, o["color"]?.jsonPrimitive?.contentOrNull?.let(::hexColor), o["feed"]?.jsonPrimitive?.contentOrNull)
        }
    }
}

/** A jump-capable hull and its range in light-years (map.jumpShips). */
@Serializable data class JumpShip(val key: String, val name: String, val ly: Int)

/** A low- or null-sec system in jump range of the selected one (map.range), nearest first. */
@Serializable data class RangeHit(val id: Long, val ly: Double)

/** What the legend says about the systems in view (mapoverlay.js legendFacts). [owners] is sov's top four, with how many systems each holds. */
data class OverlayLegend(
    val max: Double = 0.0, val maxText: String = "", val empty: Boolean = false, val campCount: Int = 0,
    val owners: List<Pair<Long, Int>> = emptyList(), val ownerCount: Int = 0, val ownerColors: Map<Long, Color> = emptyMap(),
)

/**
 * One overlay over one region (map.overlay): each system's value, halo strength 0–1 (√ scale, as the web), the value
 * in words, its owner (sov, fw) and sov's per-owner colour; the legend; and [down], the feed that failed ('' when none).
 */
data class OverlayFrame(
    val overlay: String = "security", val value: Map<Long, Double> = emptyMap(), val strength: Map<Long, Float> = emptyMap(),
    val text: Map<Long, String> = emptyMap(), val owner: Map<Long, Long> = emptyMap(), val color: Map<Long, Color> = emptyMap(),
    val legend: OverlayLegend = OverlayLegend(), val down: String = "",
) {
    companion object {
        fun parse(e: JsonElement): OverlayFrame {
            val o = e.jsonObject
            fun <T> ids(key: String, f: (JsonElement) -> T): Map<Long, T> =
                (o[key] as? JsonObject)?.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to f(v) } }?.toMap().orEmpty()
            val l = o["legend"] as? JsonObject
            val legend = OverlayLegend(
                max = l?.get("max")?.jsonPrimitive?.double ?: 0.0,
                maxText = l?.get("maxText")?.jsonPrimitive?.contentOrNull.orEmpty(),
                empty = l?.get("empty")?.jsonPrimitive?.boolean ?: false,
                campCount = l?.get("campCount")?.jsonPrimitive?.int ?: 0,
                owners = l?.get("owners")?.jsonArray?.map { val a = it.jsonArray; a[0].jsonPrimitive.long to a[1].jsonPrimitive.int }.orEmpty(),
                ownerCount = l?.get("ownerCount")?.jsonPrimitive?.int ?: 0,
                ownerColors = (l?.get("ownerColors") as? JsonObject)?.mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> hexColor(v.jsonPrimitive.content)?.let { id to it } } }?.toMap().orEmpty(),
            )
            return OverlayFrame(
                o["overlay"]?.jsonPrimitive?.contentOrNull ?: "security",
                ids("value") { it.jsonPrimitive.double }, ids("strength") { it.jsonPrimitive.double.toFloat() }, ids("text") { it.jsonPrimitive.content },
                ids("owner") { it.jsonPrimitive.long }, ids("color") { hexColor(it.jsonPrimitive.content) }.mapNotNull { (k, v) -> v?.let { k to it } }.toMap(),
                legend, (o["down"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            )
        }
    }
}

object MapOverlays {
    const val SECURITY = "security"

    /** The overlays grouped for the options sheet, in the web's order inside each group. */
    val GROUPS: List<Pair<String, List<String>>> = listOf(
        "Safety" to listOf("security", "danger"),
        "Kills" to listOf("shipKills", "podKills", "npcKills", "kills24", "kills7"),
        "Traffic" to listOf("jumps", "jumps24"),
        "Who holds it" to listOf("sov", "fw", "incursion"),
        "Resources" to listOf("industry", "belts", "stations"),
    )

    /** What a down feed is called (ui/screens/starmap.js FEED_NAMES). */
    val FEED_NAMES = mapOf(
        "kills" to "Kills feed", "jumps" to "Jumps feed", "sov" to "Sovereignty feed", "fw" to "Faction warfare feed", "incursions" to "Incursions feed",
        "risk" to "Kill history", "traffic" to "Traffic history", "industry" to "Industry indices",
    )

    /**
     * The legend chip's one line: the overlay, then what matters most about it here (a feed down, nothing to show,
     * the highest value or the biggest owner), then the jump range count when one is on.
     */
    fun summary(info: OverlayInfo?, frame: OverlayFrame?, regionName: String, range: Pair<JumpShip, Int>? = null, ownerName: (Long) -> String? = { null }): String {
        val label = info?.label ?: "Security"
        val fact = when {
            info == null || frame == null || frame.overlay != info.key || info.key == SECURITY -> null
            frame.down.isNotEmpty() -> "${FEED_NAMES[frame.down] ?: "Feed"} unavailable"
            frame.legend.empty -> "none in ${regionName.ifEmpty { "this region" }} right now"
            info.key == "sov" -> frame.legend.owners.firstOrNull()?.let { (o, n) -> "${ownerName(o) ?: "top owner"} holds ${plural(n, "system")}" }
            info.key == "incursion" -> "infested systems"
            info.key == "fw" -> null
            frame.legend.maxText.isNotEmpty() -> "max ${frame.legend.maxText}"
            else -> null
        }
        val jump = range?.let { (ship, n) -> "${if (n == 0) "none" else n.toString()} in ${ship.ly} ly" }
        return listOfNotNull(label, fact, jump).joinToString(" · ")
    }

    /** The halo around a system: radius in map units and opacity, from strength 0–1 (mapview.js regionSvg). */
    fun haloRadius(k: Float) = 14f + 26f * k
    fun haloAlpha(k: Float) = 0.15f + 0.5f * k
    /** The jump-range ring around a system in range, in map units (mapview.js `.range`). */
    const val RANGE_RING = 24f
}

/** "#rrggbb" to a colour; null for anything else. */
fun hexColor(hex: String): Color? = hex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
