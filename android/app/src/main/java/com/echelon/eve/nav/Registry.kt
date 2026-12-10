package com.echelon.eve.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.ui.EchelonIcons
import kotlinx.serialization.Serializable

// The shell's extension points. A feature package (plan, fly, corp) owns a Feature object that registers its
// sub-screens with the registry; the shell lists them on the destination's hub and routes to them. Adding a screen
// never touches the shell: write the composable, register it in your Feature, done. See ARCHITECTURE.md.

/** The three bottom-bar destinations; [selectedIcon] is the filled twin the tab bar shows when selected. */
enum class Destination(val label: String, val icon: ImageVector, val blurb: String, val selectedIcon: ImageVector = icon) {
    Plan("Plan", EchelonIcons.Plan, "Decide what to do next", EchelonIcons.PlanSelected),
    Fly("Fly", EchelonIcons.Fly, "Timers and help while you play", EchelonIcons.FlySelected),
    Corp("Corp", EchelonIcons.Corp, "Structures, wallet and assets", EchelonIcons.CorpSelected),
}

// Type-safe routes (Navigation Compose with kotlinx.serialization).
@Serializable data object PlanRoute
@Serializable data object FlyRoute
@Serializable data object CorpRoute
@Serializable data object SettingsRoute
/** Any registered sub-screen: [destination] and [key] pick it, [arg] is its own optional argument (an id, a filter). */
@Serializable data class SubRoute(val destination: String, val key: String, val arg: String? = null)

fun Destination.route(): Any = when (this) { Destination.Plan -> PlanRoute; Destination.Fly -> FlyRoute; Destination.Corp -> CorpRoute }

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
 * One entry on a destination's hub.
 * - [key] is unique within its destination and is the route's key (keep it stable: it is in saved back stacks).
 * - [card] optionally replaces the default hub card with a live summary (a timer, fuel left); it should call onOpen
 *   when tapped. Without it the hub shows [title], [summary] and [icon].
 * - [content] is the full screen, drawn under the shell's top bar with its own back arrow and title.
 * - [order] sorts the hub (lower first); [visible] hides an entry, e.g. when a pilot lacks a scope (it still opens by
 *   route: a notification or a link reaches it).
 * - [aliases] are old routes ("Fly/wallet") that now open this screen, so a screen can move to another tab or key
 *   without breaking a notification already posted, a widget or a saved back stack. Each is "Destination/key" (the
 *   destination may be one that no longer exists); a route's own arg carries over. See nav/Routes.kt.
 */
@Immutable
class SubScreen(
    val key: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val order: Int = 100,
    val visible: (Pilot?) -> Boolean = { true },
    val card: (@Composable (ctx: ScreenContext, onOpen: () -> Unit) -> Unit)? = null,
    val aliases: List<String> = emptyList(),
    val content: @Composable (ScreenContext) -> Unit,
)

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
     * destination already has, or an alias that is malformed, repeated, or the route of a registered screen: an alias
     * must never hide a screen that exists.
     */
    fun register(destination: Destination, screen: SubScreen) {
        val list = screens.getOrPut(destination) { mutableListOf() }
        val route = Routes.format(destination.name, screen.key)
        require(list.none { it.key == screen.key }) { "${destination.name} already has a sub-screen '${screen.key}'" }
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

    fun entries(destination: Destination, pilot: Pilot? = null): List<SubScreen> =
        screens[destination].orEmpty().filter { it.visible(pilot) }.sortedWith(compareBy({ it.order }, { it.title }))

    /** Every screen registered in [destination], hidden ones too, in registration order. */
    fun all(destination: Destination): List<SubScreen> = screens[destination].orEmpty().toList()

    /** The screen registered under this exact destination and key (hidden ones too); aliases are [resolve]'s job. */
    fun find(destination: Destination, key: String): SubScreen? = screens[destination]?.firstOrNull { it.key == key }

    /** The screen an old route ("Fly/wallet", no arg) now opens, if one declared it as an alias. */
    internal fun aliased(route: String): Pair<Destination, SubScreen>? = aliases[route]
}
