package com.echelon.eve.nav

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.format.clock
import com.echelon.eve.ui.format.duration
import kotlinx.serialization.Serializable

// The shell's extension points. A feature package (plan, fly, corp) owns a Feature object that registers its
// sub-screens with the registry, in its own destination or another (Fly registers the Pilot tab's screens); the shell
// lists them on the destination's hub (or under its home, SubScreen.home) and routes to them. Adding a screen never touches the shell: write the
// composable, register it in your Feature, done. See ARCHITECTURE.md.

/**
 * The four bottom-bar destinations, in the bar's order; [selectedIcon] is the filled twin the tab bar shows when
 * selected. Fly is what you use while playing (and where the app starts), Pilot the pilot's own reference (skills,
 * wallet, mail, killmails).
 */
enum class Destination(val label: String, val icon: ImageVector, val selectedIcon: ImageVector = icon) {
    Fly("Fly", EchelonIcons.Fly, EchelonIcons.FlySelected),
    Plan("Plan", EchelonIcons.Plan, EchelonIcons.PlanSelected),
    Pilot("Pilot", EchelonIcons.Pilot, EchelonIcons.PilotSelected),
    Corp("Corp", EchelonIcons.Corp, EchelonIcons.CorpSelected),
}

// Type-safe routes (Navigation Compose with kotlinx.serialization).
@Serializable data object PlanRoute
@Serializable data object FlyRoute
@Serializable data object PilotRoute
@Serializable data object CorpRoute
@Serializable data object SettingsRoute
/** Any registered sub-screen: [destination] and [key] pick it, [arg] is its own optional argument (an id, a filter). */
@Serializable data class SubRoute(val destination: String, val key: String, val arg: String? = null)

fun Destination.route(): Any = when (this) {
    Destination.Plan -> PlanRoute; Destination.Fly -> FlyRoute; Destination.Pilot -> PilotRoute; Destination.Corp -> CorpRoute
}

/** What a sub-screen gets: who is flying, the argument it was opened with, and how to move on. */
@Immutable
data class ScreenContext(
    val pilot: Pilot?,
    val arg: String?,
    /** Opens another registered sub-screen (in any destination). */
    val open: (destination: Destination, key: String, arg: String?) -> Unit,
    val back: () -> Unit,
)

/**
 * One entry on a destination's hub: a row ([title], [summary], [icon]) in its [section].
 * - [key] is unique within its destination and is the route's key (keep it stable: it is in saved back stacks).
 * - [section] groups the hub's rows under a header; sections follow the lowest [order] among their rows. Rows with no
 *   section sit in an untitled group.
 * - [live] optionally feeds the row live: a supporting line in place of [summary] and a value on its right (the next
 *   timer's countdown, ISK, a count). It runs while the row is composed, so keep it to reading state.
 * - [card] replaces the row with a card of the feature's own, on its own above or between sections; it should call
 *   onOpen when tapped. Meant for a home in miniature on a hub; a destination with a [home] shows it whole instead.
 * - [content] is the full screen, drawn under its one top bar (the shell's back arrow and [title], and the pilot chip).
 * - [actions] optionally puts the screen's own actions (icon buttons, 48 dp each) on the right of that bar, before the
 *   pilot chip. Keep it to one or two; most screens need none.
 * - [order] sorts the hub (lower first); [visible] hides an entry, e.g. when a pilot lacks a scope (it still opens by
 *   route: a notification or a link reaches it).
 * - [aliases] are old routes ("Fly/wallet") that now open this screen, so a screen can move to another tab or key
 *   without breaking a notification already posted, a widget or a saved back stack. Each is "Destination/key" (the
 *   destination may be one that no longer exists); a route's own arg carries over. See nav/Routes.kt.
 * - [home] makes this screen its destination's home: the tab's root shows it in place of the hub's list (Fly's Cockpit,
 *   Corp's console), under the shell's banner and with its pull-to-refresh. At most one per destination. Its route and
 *   its aliases ("Fly/cockpit", "Fly/live") go to the tab's root instead of pushing the screen on top of itself, and
 *   Back from any other screen of the tab comes back to it. [homeBody] draws it there and gets the destination's other
 *   visible entries ([FeatureRegistry.entries]) to offer them its own way (Fly: a strip of shortcuts; Corp: a "More"
 *   section of rows, [HomeRows]); without one the root shows [content] alone. [content] is still what a SubRoute to
 *   the key shows (a back stack saved by an older version).
 */
@Immutable
class SubScreen(
    val key: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val order: Int = 100,
    val visible: (Pilot?) -> Boolean = { true },
    val section: String? = null,
    val live: (@Composable (ScreenContext) -> RowLive)? = null,
    val card: (@Composable (ctx: ScreenContext, onOpen: () -> Unit) -> Unit)? = null,
    val aliases: List<String> = emptyList(),
    val home: Boolean = false,
    val homeBody: (@Composable (ctx: ScreenContext, rest: List<SubScreen>) -> Unit)? = null,
    val actions: (@Composable RowScope.(ScreenContext) -> Unit)? = null,
    val content: @Composable (ScreenContext) -> Unit,
)

/**
 * What a hub row shows live ([SubScreen.live]): [supporting] in place of the summary, a [value] on the right in its
 * [tone], and [spoken], how a screen reader says that value ("4 min left" for "4:05"). Nulls keep the row's defaults.
 */
@Immutable
data class RowLive(val supporting: String? = null, val value: String? = null, val tone: Tone = Tone.Neutral, val spoken: String? = null) {
    companion object {
        /** A countdown to [endsAt] as the value, as Countdown draws it: "4:05", amber under a minute, "Done" at zero. */
        fun countdown(endsAt: Long, now: Long, supporting: String? = null): RowLive {
            val left = endsAt - now
            return when {
                left <= 0 -> RowLive(supporting, "Done", Tone.Ok, "Done")
                else -> RowLive(supporting, clock(left), if (left <= 60_000) Tone.Warn else Tone.Neutral, "${duration(left / 1000.0)} left")
            }
        }
    }
}

/** A hub's layout, top to bottom: a feature's own card, or a section of rows ([title] null: rows with no section). */
sealed interface HubBlock {
    val key: String
    data class Card(val screen: SubScreen) : HubBlock { override val key: String get() = "card:${screen.key}" }
    data class Section(val title: String?, val screens: List<SubScreen>) : HubBlock { override val key: String get() = "section:${title.orEmpty()}" }
}

/**
 * Lays out [entries] (already sorted by order): each card where it falls, and each section where its first row falls,
 * holding all of its rows in order, so a feature can interleave orders without splitting a section.
 */
fun hubBlocks(entries: List<SubScreen>): List<HubBlock> {
    val rows = entries.filter { it.card == null }.groupBy { it.section }
    val placed = mutableSetOf<String?>()
    return entries.mapNotNull { s ->
        when {
            s.card != null -> HubBlock.Card(s)
            placed.add(s.section) -> HubBlock.Section(s.section, rows.getValue(s.section))
            else -> null
        }
    }
}

/** A feature package's entry point: registers sub-screens and, if it needs them, routes of its own. */
interface Feature {
    val destination: Destination
    fun install(registry: FeatureRegistry)
    /** Extra typed routes (a detail screen with its own arguments). Most features need none. */
    fun graph(builder: NavGraphBuilder, nav: NavController) {}
    /** Work that must start with the app, not with the feature's first screen (Fly's timers resume their service). */
    fun start(container: com.echelon.eve.AppContainer) {}
}

/** Holds every feature's sub-screens. Built once at start-up from [Features.all]; read-only afterwards. */
class FeatureRegistry(features: List<Feature> = Features.all) {
    private val screens = mutableMapOf<Destination, MutableList<SubScreen>>()
    /** Old routes ("Fly/wallet") and the screen each opens now. */
    private val aliases = mutableMapOf<String, Pair<Destination, SubScreen>>()
    val features: List<Feature> = features

    init { features.forEach { it.install(this) } }

    /**
     * Adds [screen] to [destination]'s hub. Fails at start-up (so in every test that builds the registry) on a key the
     * destination already has, a second home in the destination, or an alias that is malformed, repeated, or the route
     * of a registered screen: an alias must never hide a screen that exists.
     */
    fun register(destination: Destination, screen: SubScreen) {
        val list = screens.getOrPut(destination) { mutableListOf() }
        val route = Routes.format(destination.name, screen.key)
        require(list.none { it.key == screen.key }) { "${destination.name} already has a sub-screen '${screen.key}'" }
        require(!screen.home || list.none { it.home }) { "${destination.name} already has a home (${list.first { it.home }.key}); $route can't be one too" }
        require(screen.homeBody == null || screen.home) { "$route has a homeBody but is not its destination's home" }
        require(route !in aliases) { "$route is already an alias of ${aliases.getValue(route).let { (d, s) -> Routes.format(d.name, s.key) }}" }
        require(screen.aliases.distinct().size == screen.aliases.size) { "$route lists an alias twice: ${screen.aliases}" }
        screen.aliases.forEach { alias ->
            val old = requireNotNull(Routes.parse(alias)?.takeIf { it.arg == null && Routes.format(it.destination, it.key) == alias }) { "Alias '$alias' of $route must be \"Destination/key\"" }
            require(alias != route && Destination.entries.none { it.name == old.destination && find(it, old.key) != null }) { "Alias '$alias' of $route is a registered screen's route" }
            require(alias !in aliases) { "Alias '$alias' of $route is already an alias of ${aliases.getValue(alias).let { (d, s) -> Routes.format(d.name, s.key) }}" }
        }
        list += screen
        screen.aliases.forEach { aliases[it] = destination to screen }
    }

    /** The rows [destination] lists, visible to [pilot], in order: its hub, or what its home offers below itself. The home is never one of them. */
    fun entries(destination: Destination, pilot: Pilot? = null): List<SubScreen> =
        screens[destination].orEmpty().filter { !it.home && it.visible(pilot) }.sortedWith(compareBy({ it.order }, { it.title }))

    /** The screen [destination]'s tab shows at its root instead of a hub ([SubScreen.home]), if it has one. */
    fun home(destination: Destination): SubScreen? = screens[destination]?.firstOrNull { it.home }

    /** Every screen registered in [destination], hidden ones too, in registration order. */
    fun all(destination: Destination): List<SubScreen> = screens[destination].orEmpty().toList()

    /** The screen registered under this exact destination and key (hidden ones too); aliases are [resolve]'s job. */
    fun find(destination: Destination, key: String): SubScreen? = screens[destination]?.firstOrNull { it.key == key }

    /** The screen an old route ("Fly/wallet", no arg) now opens, if one declared it as an alias. */
    internal fun aliased(route: String): Pair<Destination, SubScreen>? = aliases[route]
}
