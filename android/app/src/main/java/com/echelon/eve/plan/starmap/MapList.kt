package com.echelon.eve.plan.starmap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.KeyValueRow
import com.echelon.eve.ui.components.SecurityBadge
import com.echelon.eve.ui.format.Kind
import com.echelon.eve.ui.format.format
import com.echelon.eve.ui.format.plural
import com.echelon.eve.ui.format.secBand
import com.echelon.eve.ui.format.secLabel
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Spacing
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

/**
 * One row of the List view, as the bridge's `map.list` gives it (mapoverlay.js listRows). Fields the web leaves
 * undefined (no market meta for [kills24]/[kills7], no cost index for [industry]) are null here.
 */
@Serializable
data class MapListRow(
    val id: Long,
    val name: String = "",
    val sec: Double = 0.0,
    /** Ship kills in the last hour (ESI). */
    val shipKills: Int = 0,
    /** Ship kills over about a day and a week (the market meta's risk feed). */
    val kills24: Double? = null,
    val kills7: Double? = null,
    /** Jumps in the last hour (ESI). */
    val jumps: Int = 0,
    val belts: Int = 0,
    /** NPC stations, and the services any of them offers ("Factory, Lab, Market"). */
    val stations: Int = 0,
    val services: String = "",
    /** The manufacturing cost index (0.05 is 5%). */
    val industry: Double? = null,
    /** "Incursion (established)", "FW 40%", joined with " · "; empty when neither. */
    val special: String = "",
) {
    /** The value the web's sortRows reads for [key]: a number, text, or null where the web has undefined. */
    fun value(key: String): Any? = when (key) {
        "id" -> id
        MapListSort.NAME -> name
        MapListSort.SEC -> sec
        MapListSort.SHIP_KILLS -> shipKills
        MapListSort.KILLS24 -> kills24
        MapListSort.KILLS7 -> kills7
        MapListSort.JUMPS -> jumps
        MapListSort.BELTS -> belts
        MapListSort.STATIONS -> stations
        "services" -> services
        MapListSort.INDUSTRY -> industry
        MapListSort.SPECIAL -> special
        else -> null
    }

    companion object {
        /** The bridge's `map.list` answer (an array of rows). Anything else reads as no rows. */
        fun parseAll(json: JsonElement): List<MapListRow> =
            if (json is JsonArray) EchelonJson.decodeFromJsonElement(ListSerializer(MapListRow.serializer()), json) else emptyList()
    }
}

/**
 * The List view's sort keys, as the web's table (ui/screens/starmap.js COLUMNS) and ui/mapstate.js sortRows: dir 0 is
 * the column's own order (numbers descending, most kills on top; text ascending), 1 ascending, -1 descending.
 */
object MapListSort {
    const val NAME = "name"
    const val SEC = "sec"
    const val SHIP_KILLS = "shipKills"
    const val KILLS24 = "kills24"
    const val KILLS7 = "kills7"
    const val JUMPS = "jumps"
    const val BELTS = "belts"
    const val STATIONS = "stations"
    const val INDUSTRY = "industry"
    const val SPECIAL = "special"
    /** What the List opens sorted by, as on the web. */
    const val DEFAULT = SHIP_KILLS

    /** Every column the web's table sorts by, with its label, in the web's order. */
    val COLUMNS: List<Pair<String, String>> = listOf(
        NAME to "System", SEC to "Security", SHIP_KILLS to "Kills 1 h", KILLS24 to "Kills ~24 h", KILLS7 to "Kills ~7 d",
        JUMPS to "Jumps 1 h", BELTS to "Belts", STATIONS to "NPC stations", INDUSTRY to "Build index", SPECIAL to "Incursion / FW",
    )

    /** The columns the phone shows (the system column also sorts by security); the rest show when a row is opened. */
    val PHONE: List<String> = listOf(NAME, SEC, SHIP_KILLS, KILLS24, JUMPS, STATIONS)

    fun label(key: String): String = COLUMNS.firstOrNull { it.first == key }?.second ?: key

    /**
     * The order [rows] are in when sorted by [key] with [dir]: [dir] itself, or for 0 what sortRows picks, descending
     * when the first row with a value for [key] holds a number, else ascending (also when no row has a value).
     */
    fun effectiveDir(rows: List<MapListRow>, key: String, dir: Int): Int = when {
        dir < 0 -> -1
        dir > 0 -> 1
        rows.firstNotNullOfOrNull { it.value(key) } is Number -> -1
        else -> 1
    }

    /** A tap on [key]'s header: the same column flips its order, another column starts in its own order (the web's click). */
    fun tap(rows: List<MapListRow>, sort: String, dir: Int, key: String): Pair<String, Int> =
        if (key == sort) key to -effectiveDir(rows, sort, dir) else key to 0

    /** The arguments of `map.list` for the bridge's callRaw. */
    fun args(region: Long, sort: String, dir: Int): String = """{"region":$region,"sort":${JsonPrimitive(sort)},"dir":$dir}"""
}

/**
 * The figure columns' widths, in sp so they grow with the font size: room for "12,345" in the figure face, and never
 * under the 48 dp touch target. The station column's label is the widest ("stations").
 */
private val FIGURE_COLUMN = 44.sp
private val STATION_COLUMN = 52.sp

/** A figure column of the phone table: its sort key, its two-line header and its width. */
private data class FigureColumn(val key: String, val top: String, val bottom: String, val width: TextUnit)

private val FIGURES = listOf(
    FigureColumn(MapListSort.SHIP_KILLS, "Kills", "1 h", FIGURE_COLUMN),
    FigureColumn(MapListSort.KILLS24, "Kills", "~24 h", FIGURE_COLUMN),
    FigureColumn(MapListSort.JUMPS, "Jumps", "1 h", FIGURE_COLUMN),
    FigureColumn(MapListSort.STATIONS, "NPC", "stations", STATION_COLUMN),
)

/** A column width given in sp, as dp, at least the touch target. */
@Composable
private fun columnWidth(width: TextUnit): Dp = with(LocalDensity.current) { width.toDp() }.coerceAtLeast(Dimens.touch)

private fun countText(value: Double?): String = format(value, Kind.Count)

/**
 * The Star map's List view: the open region as a sortable table, the website's List view on a phone. Five columns
 * (system with its security, kills in the last hour, kills over about a day, jumps, NPC stations); every header is a sort
 * button (a second tap flips the order). A tap on a row calls [onOpen] with its system. The row of [selected] is marked
 * and shows the rest of the web's columns (kills over a week, belts, services, build index, incursion or faction
 * warfare). Stateless: [rows] come sorted from the bridge's `map.list` with [sort] and [dir]; feed [onSort]'s key to
 * [MapListSort.tap] for the next sort and dir. With no rows it says the region has no systems, so show a skeleton while
 * the first answer loads.
 */
@Composable
fun StarMapList(
    rows: List<MapListRow>,
    sort: String,
    dir: Int,
    onSort: (key: String) -> Unit,
    onOpen: (systemId: Long) -> Unit,
    modifier: Modifier = Modifier,
    selected: Long? = null,
    contentPadding: PaddingValues = PaddingValues(bottom = Layout.pageBottom),
    state: LazyListState = rememberLazyListState(),
) {
    val c = Echelon.colors
    val order = MapListSort.effectiveDir(rows, sort, dir)
    // A new sort starts at the top once its rows arrive; a refresh of the same sort keeps the place.
    var sortedFor by remember { mutableStateOf(sort to dir) }
    LaunchedEffect(rows) { if (sortedFor != (sort to dir)) { sortedFor = sort to dir; state.scrollToItem(0) } }
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface1).padding(horizontal = Layout.gutterNarrow),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                SortHeader(MapListSort.NAME, "System", null, sort, order, onSort, Modifier.weight(1f, fill = false), TextAlign.Start)
                SortHeader(MapListSort.SEC, "Sec", null, sort, order, onSort, Modifier, TextAlign.Start)
            }
            for (col in FIGURES) SortHeader(col.key, col.top, col.bottom, sort, order, onSort, Modifier.width(columnWidth(col.width)), TextAlign.End)
        }
        Hairline(color = c.lineStrong)
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(Layout.gutter)) {
                EmptyState("This region has no systems to list. Search for another region.", title = "Nothing to list", icon = EchelonIcons.Route)
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, contentPadding = contentPadding) {
                items(rows, key = { it.id }) { row ->
                    ListLine(row, row.id == selected, onOpen)
                    Hairline()
                }
            }
        }
    }
}

/** A sort button in the header: at least 48 × 48 dp; the sorted column reads in full text with its arrow. */
@Composable
private fun SortHeader(key: String, top: String, bottom: String?, sort: String, order: Int, onSort: (String) -> Unit, modifier: Modifier, align: TextAlign) {
    val c = Echelon.colors
    val active = key == sort
    val arrow = if (!active) null else if (order < 0) "↓" else "↑"
    val name = MapListSort.label(key)
    Column(
        modifier.widthIn(min = Dimens.touch).heightIn(min = Dimens.touch)
            .clickable(onClickLabel = "Sort by $name", role = Role.Button) { onSort(key) }
            .semantics {
                contentDescription = name
                stateDescription = if (!active) "Not sorted" else if (order < 0) "Sorted descending" else "Sorted ascending"
            }
            .padding(vertical = Spacing.xs),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = if (align == TextAlign.End) Alignment.End else Alignment.Start,
    ) {
        val style = Echelon.type.label
        val color = if (active) c.text else c.textFaint
        // The arrow is its own text, so a tight column cuts the label, never the sign of the sort.
        Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(Spacing.xxs), verticalAlignment = Alignment.CenterVertically) {
            Text(top, Modifier.weight(1f, fill = false), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align)
            if (arrow != null) Text(arrow, style = style, color = color, maxLines = 1)
        }
        if (bottom != null) Text(bottom, Modifier.clearAndSetSemantics {}, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align)
    }
}

/** One system: its name over its security, then the four figures; opened (the selected system), the rest below. */
@Composable
private fun ListLine(row: MapListRow, open: Boolean, onOpen: (Long) -> Unit) {
    val c = Echelon.colors
    val describe = buildString {
        append("${row.name}, security ${secLabel(row.sec)} ${secBand(row.sec).label}, ")
        append("${plural(row.shipKills, "ship kill")} in the last hour, ")
        append(if (row.kills24 == null) "kills over 24 hours unknown, " else "${countText(row.kills24)} kills over about 24 hours, ")
        append("${plural(row.jumps, "jump")} in the last hour, ${plural(row.stations, "NPC station")}")
    }
    Column(
        Modifier.fillMaxWidth().background(if (open) c.accentSoft else c.bg)
            .clickable(onClickLabel = "Show ${row.name} on the map", role = Role.Button) { onOpen(row.id) }
            .semantics { contentDescription = describe; selected = open },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).clearAndSetSemantics {}
                .padding(horizontal = Layout.gutterNarrow, vertical = Layout.rowPaddingV),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(row.name, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SecurityBadge(row.sec)
            }
            val figure = columnWidth(FIGURE_COLUMN)
            Figure(row.shipKills.toDouble(), figure)
            Figure(row.kills24, figure)
            Figure(row.jumps.toDouble(), figure)
            Figure(row.stations.toDouble(), columnWidth(STATION_COLUMN))
        }
        if (open) Details(row)
    }
}

/** A figure, right-aligned in the figure face; zero and unknown ("—") step back to the faint text. */
@Composable
private fun Figure(value: Double?, width: Dp) {
    val c = Echelon.colors
    Text(
        countText(value), Modifier.width(width), style = Echelon.type.num,
        color = if (value == null || value == 0.0) c.textFaint else c.text, maxLines = 1, textAlign = TextAlign.End,
    )
}

/** The web's other columns for the opened row. */
@Composable
private fun Details(row: MapListRow) {
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = buildString {
            append(if (row.kills7 == null) "Kills over 7 days unknown" else "${countText(row.kills7)} kills over about 7 days")
            append(", ${plural(row.belts, "belt")}")
            append(if (row.services.isEmpty()) ", no station services" else ", services: ${row.services}")
            row.industry?.let { append(", build index ${industryText(it)}") }
            if (row.special.isNotEmpty()) append(", ${row.special}")
        }
    }.padding(start = Layout.gutterNarrow, end = Layout.gutterNarrow, bottom = Layout.rowPaddingV)) {
        KeyValueRow(MapListSort.label(MapListSort.KILLS7), countText(row.kills7), numeric = true)
        KeyValueRow(MapListSort.label(MapListSort.BELTS), countText(row.belts.toDouble()), numeric = true)
        KeyValueRow("Services", row.services.ifEmpty { "None" })
        KeyValueRow(MapListSort.label(MapListSort.INDUSTRY), row.industry?.let { industryText(it) } ?: "—", numeric = true)
        if (row.special.isNotEmpty()) KeyValueRow(MapListSort.label(MapListSort.SPECIAL), row.special)
    }
}

/** The manufacturing index as the web shows it: 0.0512 → "5.12%". */
internal fun industryText(index: Double): String = "%.2f%%".format(Locale.US, index * 100)
