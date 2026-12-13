package com.echelon.eve.fly.fitting

import com.echelon.eve.ui.format.format
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/*
 * The fitting screen's words and figures, kept apart from Compose so FittingScreenTest runs them on the JVM. Figures
 * read like EVE's fitting window (1,234 EHP, 24.4 DPS, 743 m/s, 8.9 s, 22.5 km), grouped the US way like the rest of the app.
 */

/** One line of a stats card: a label, its figure on the right, an optional second line; [over] marks it in the warning colour. */
data class Figure(val label: String, val value: String, val supporting: String? = null, val over: Boolean = false)

/** A used/total resource with its bar: [fraction] 0–1 for the bar, [over] when the fit asks for more than the ship has. */
data class Meter(val label: String, val value: String, val fraction: Float, val over: Boolean)

/** A tank layer as the screen shows it: HP, effective HP and the four resists (0–1) in EVE's order. */
data class LayerLine(val name: String, val hp: String, val ehp: String, val resists: List<Pair<String, Double>>)

const val SKILLS_NOTE = "All skills at level V"

private fun fixed(v: Double, digits: Int): String = if (v.isFinite()) "%,.${digits}f".format(Locale.US, v) else "—"
/** At most [digits] decimals, without trailing zeros: "5", "4.5", "1.37". */
private fun trimmed(v: Double, digits: Int): String = fixed(v, digits).let { if ('.' in it) it.trimEnd('0').trimEnd('.') else it }

fun whole(v: Double): String = format(v)
fun dpsText(v: Double): String = fixed(v, 1)
fun perSecond(v: Double): String = "${fixed(v, 1)} HP/s"
fun speedText(v: Double): String = "${whole(v)} m/s"
fun distanceText(m: Double): String = when {
    !m.isFinite() -> "—"
    abs(m) < 1_000 -> "${whole(m)} m"
    abs(m) < 100_000 -> "${fixed(m / 1_000, 1)} km"
    else -> "${whole(m / 1_000)} km"
}

/** "8.9 s" under a minute, then "3m 20s" and "1h 5m": align times stay precise, capacitor times stay readable. */
fun secondsText(s: Double): String {
    if (!s.isFinite()) return "—"
    if (s < 60) return "${fixed(s, 1)} s"
    val t = s.roundToLong(); val h = t / 3600; val m = t % 3600 / 60; val sec = t % 60
    return if (h > 0) "${h}h ${m}m" else if (sec == 0L) "${m}m" else "${m}m ${sec}s"
}

fun percent(fraction: Double): String = "${(fraction.coerceIn(0.0, 1.0) * 100).roundToInt()}%"
/** A layer's or the fit's EHP; null means no damage gets through at all. */
fun ehpText(v: Double?): String = v?.let { "${whole(it)} EHP" } ?: "Immune"

fun capacitorText(cap: Capacitor): String {
    val lasts = cap.lasts
    return when {
        cap.capacity <= 0 && cap.use <= 0 -> "No capacitor"
        cap.stable -> "Stable at ${percent(cap.stableAt)}"
        lasts == null -> "Not stable"
        lasts <= 0 -> "Empty at once"
        else -> "Lasts ${secondsText(lasts)}"
    }
}

fun sensorText(s: Sensor): String = trimmed(s.strength, 1).let { n -> s.kind?.let { "${it.replaceFirstChar { c -> c.uppercaseChar() }} $n" } ?: n }
fun slotText(u: Use): String = "${u.used.roundToInt()} / ${u.total.roundToInt()}"
fun useText(u: Use, unit: String): String = "${trimmed(u.used, 1)} / ${trimmed(u.total, 1)}${if (unit.isEmpty()) "" else " $unit"}"
fun fraction(u: Use): Float = when { u.total > 0 -> (u.used / u.total).toFloat().coerceIn(0f, 1f); u.used > 0 -> 1f; else -> 0f }

fun stateLabel(state: String): String = when (state.lowercase()) {
    "offline" -> "Offline"
    "active" -> "Active"
    "overload", "overheated" -> "Overheated"
    else -> "Online"
}

/** A state as the module sheet offers it: a choice to make ("Overheat"), where the row's tag says what it is ("Overheated"). */
fun stateChoice(state: String): String = if (stateLabel(state) == "Overheated") "Overheat" else stateLabel(state)

private val RACKS = listOf("high" to "High slots", "mid" to "Mid slots", "low" to "Low slots", "rig" to "Rigs", "sub" to "Subsystems")
fun rackTitle(slot: String?): String = RACKS.firstOrNull { it.first == slot }?.second ?: "Other"

/** Modules by rack, high to subsystems (anything else last), each rack in fitting order. */
fun racks(modules: List<ModuleStats>): List<Pair<String, List<ModuleStats>>> {
    val order = RACKS.map { it.first }
    return modules.groupBy { it.slot }.entries
        .sortedBy { (slot, _) -> order.indexOf(slot).let { if (it < 0) order.size else it } }
        .map { (slot, list) -> rackTitle(slot) to list.sortedBy { it.index } }
}

/** One rack as the screen lists it: its fitted modules, then [empty] rows for the slots the hull still has free. */
data class RackSection(val slot: String, val title: String, val use: Use, val modules: List<ModuleStats>, val empty: Int)

private fun Slots.of(rack: String): Use = when (rack) { "high" -> high; "mid" -> mid; "low" -> low; "rig" -> rig; "sub" -> sub; else -> Use() }

/** Every rack the hull has or the fit uses, high to subsystems; modules in no known rack come last, with no empty rows. */
fun rackSections(s: FitStats): List<RackSection> {
    val grouped = racks(s.modules).toMap()
    val known = RACKS.map { (slot, title) ->
        val use = s.slots.of(slot)
        RackSection(slot, title, use, grouped[title].orEmpty(), (use.total.roundToInt() - use.used.roundToInt()).coerceAtLeast(0))
    }.filter { it.modules.isNotEmpty() || it.empty > 0 }
    return known + listOfNotNull(grouped["Other"]?.let { RackSection("other", "Other", Use(it.size.toDouble(), 0.0), it, 0) })
}

fun pickerTitle(kind: PickKind, rack: String?): String = when (kind) {
    PickKind.Hull -> "New fit: pick a hull"
    PickKind.Module -> "Fit the empty ${slotWord(rack.orEmpty())}"
    PickKind.Drone -> "Add drones"
}

fun searchLabel(kind: PickKind): String = when (kind) { PickKind.Hull -> "Search ships"; PickKind.Module -> "Search modules"; PickKind.Drone -> "Search drones" }

fun typeCount(n: Int): String = if (n == 1) "1 type" else "$n types"

fun emptySlotText(rack: String): String = "Empty ${slotWord(rack)}"

/** The drones section's second line: how many fly (the engine counts bandwidth and the five-drone limit) or that they stay in the bay. */
fun droneText(d: DroneStats): String = when {
    !d.active -> "Kept in the bay"
    d.flying >= d.qty -> "In space"
    d.flying > 0 -> "${d.flying} of ${d.qty} in space"
    else -> "None can launch"
}

/** The drone sheet's count, where the drones are set to be: launched ones are in space, not in the bay. */
fun droneQtyText(d: DroneStats): String = "×${d.qty} ${if (d.active) "in space" else "in the bay"}"

/**
 * What "Copy as EFT" says once the fit is on the clipboard. EFT here carries modules, charges and drones only: cargo a
 * pasted fit had, and items EVE couldn't read ([partial]), are not in the text.
 */
fun copiedText(partial: Boolean): String =
    "Fit copied, without cargo${if (partial) " or the items EVE couldn’t read" else ""}. Paste it into EVE’s fitting window (Import from clipboard)."

fun offense(d: Damage): List<Figure> = buildList {
    add(Figure("Damage per second", "${dpsText(d.dps)} DPS"))
    add(Figure("Volley", whole(d.volley)))
    fun group(label: String, g: WeaponGroup, count: String) { if (g.count > 0) add(Figure(label, "${dpsText(g.dps)} DPS", "$count · volley ${whole(g.volley)}")) }
    group("Turrets", d.turrets, "${d.turrets.count} fitted")
    group("Launchers", d.missiles, "${d.missiles.count} fitted")
    group("Drones", d.drones, "${d.drones.count} in space")
}

fun layers(t: Tank): List<LayerLine> = listOf("Shield" to t.shield, "Armor" to t.armor, "Hull" to t.hull).map { (name, l) ->
    LayerLine(name, "${whole(l.hp)} HP", ehpText(l.ehp), listOf("EM" to l.resist.em, "Therm" to l.resist.therm, "Kin" to l.resist.kin, "Exp" to l.resist.exp))
}

/** Repair rows only for layers something repairs; the shield's passive regeneration when it has any. */
fun repairs(t: Tank): List<Figure> = buildList {
    listOf("Shield repair" to t.repair.shield, "Armor repair" to t.repair.armor, "Hull repair" to t.repair.hull).forEach { (label, r) ->
        if (r.hp > 0) add(Figure(label, perSecond(r.hp), "${fixed(r.ehp, 1)} EHP/s"))
    }
    if (t.passiveShield.hp > 0) add(Figure("Passive shield regen", perSecond(t.passiveShield.hp), "${fixed(t.passiveShield.ehp, 1)} EHP/s at peak"))
}

fun capacitor(cap: Capacitor): List<Figure> = buildList {
    add(Figure("Capacitor", capacitorText(cap), over = !cap.stable))
    add(Figure("Capacity", "${whole(cap.capacity)} GJ"))
    add(Figure("Recharge time", secondsText(cap.recharge)))
    if (cap.use > 0) add(Figure("Modules use", "${fixed(cap.use, 1)} GJ/s", "Recharges up to ${fixed(cap.peak, 1)} GJ/s"))
}

fun navigation(n: Navigation): List<Figure> = listOf(
    Figure("Max speed", speedText(n.speed)),
    Figure("Align time", secondsText(n.align)),
    Figure("Signature radius", "${whole(n.sig)} m"),
    Figure("Warp speed", "${trimmed(n.warp, 2)} AU/s"),
    Figure("Mass", "${whole(n.mass)} kg"),
)

fun targeting(t: Targeting): List<Figure> = listOf(
    Figure("Lock range", distanceText(t.range)),
    Figure("Scan resolution", "${whole(t.scanRes)} mm"),
    Figure("Max targets", whole(t.maxTargets)),
    Figure("Sensor strength", sensorText(t.sensor)),
)

/** CPU and powergrid always; calibration, drone bandwidth and the drone bay only on hulls that have them. */
fun meters(r: Resources): List<Meter> = buildList {
    fun meter(label: String, u: Use, unit: String, always: Boolean = false) { if (always || u.total > 0 || u.used > 0) add(Meter(label, useText(u, unit), fraction(u), u.over)) }
    meter("CPU", r.cpu, "tf", always = true)
    meter("Powergrid", r.power, "MW", always = true)
    meter("Calibration", r.calibration, "")
    meter("Drone bandwidth", r.bandwidth, "Mbit/s")
    meter("Drone bay", r.droneBay, "m³")
}

fun slotFigures(s: Slots): List<Figure> = buildList {
    listOf("High slots" to s.high, "Mid slots" to s.mid, "Low slots" to s.low, "Rig slots" to s.rig, "Subsystems" to s.sub,
        "Turret hardpoints" to s.turret, "Launcher hardpoints" to s.launcher).forEach { (label, u) ->
        if (u.total > 0 || u.used > 0) add(Figure(label, slotText(u), over = u.over))
    }
}

// ---- reading a fit --------------------------------------------------------------------------------------------------

/** Why an EFT text gave no fit, in plain words; null when it was read. */
fun eftNote(result: EftResult): String? = when (result) {
    is EftResult.Read -> null
    EftResult.NotEft -> "That text isn’t an EFT fit. Copy the fit from EVE’s fitting window or pyfa and paste it again."
    is EftResult.UnknownShip -> "EVE doesn’t know a ship called ${result.name}."
    EftResult.Offline -> OFFLINE
}
internal const val OFFLINE = "EVE’s data couldn’t be read; check the connection."

fun leftOutText(names: List<String>): String? = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct().takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = "Left out: ")

/** Types the engine could not read are not in the numbers; say how many. */
fun missingText(count: Int): String? = when {
    count <= 0 -> null
    count == 1 -> "One item EVE couldn’t read is left out of the numbers."
    else -> "$count items EVE couldn’t read are left out of the numbers."
}

/** A clipboard that looks like an EFT fit: its first line is "[Ship, title]". Anything else leaves the paste box empty. */
fun looksLikeEft(text: String): Boolean = text.trim().lineSequence().firstOrNull()?.trim()?.let { it.startsWith("[") && it.endsWith("]") && ',' in it } == true

/** The screen's state from an EFT read and, when it was read, its numbers ([stats] null: EVE's data could not be read). */
fun fittingUi(read: EftResult, stats: FitStats?, source: FitSource): FittingUi {
    if (read !is EftResult.Read) return FittingUi(note = eftNote(read), source = source)
    if (stats == null) return FittingUi(title = read.fit.title, note = OFFLINE, source = source)
    // Lines the parser could not read are left out the same way as names EVE does not know.
    return FittingUi(title = read.fit.title, shipName = stats.ship?.name, stats = stats, source = source, leftOut = read.fit.unknown + read.fit.problems.map { it.text })
}
