package com.echelon.eve.nav

import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.toRoute

// The one route resolver. A screen is reached by a route string, "Destination/key[/arg]" ("Fly/cockpit",
// "Pilot/mail/<id>", "Corp/structures/<id>"), from notifications, widgets, picture-in-picture and links between screens
// (MainActivity.EXTRA_OPEN), or by a SubRoute in the back stack. Both are turned into a screen here and nowhere else:
// first the screen registered under that destination and key, else the screen that declared the route as one of its
// SubScreen.aliases (a screen that moved to another tab or key). A tab's home (SubScreen.home: Fly's Cockpit) resolves
// like any screen but is opened as the tab's root, never pushed on top of itself. src/test/resources/routes-v1.txt lists
// every route the app has emitted; RouteCompatTest fails if one stops resolving, so remove a key only with an alias in
// its place.

/** Where a route lands now: the tab the screen belongs to, the screen, and the argument the route carried. */
data class ResolvedRoute(val destination: Destination, val screen: SubScreen, val arg: String?) {
    /** The canonical route to navigate to (what the back stack keeps). For a [home] it is not pushed: the tab's root shows it. */
    val route: SubRoute get() = SubRoute(destination.name, screen.key, arg)
    /** The screen is its tab's home: opening it means going to the tab's root ([openInTab], [openScreen]). */
    val home: Boolean get() = screen.home
}

object Routes {
    /**
     * "Fly/mail/42" → SubRoute("Fly", "mail", "42"): the shape only (the registry says whether it exists). Everything
     * after the second slash is the argument; an empty one is none. Null unless both destination and key are given.
     */
    fun parse(target: String?): SubRoute? {
        val parts = target?.split('/', limit = 3)?.takeIf { it.size >= 2 } ?: return null
        val (destination, key) = parts
        if (destination.isEmpty() || key.isEmpty()) return null
        return SubRoute(destination, key, parts.getOrNull(2)?.ifEmpty { null })
    }

    fun format(destination: String, key: String, arg: String? = null): String = if (arg == null) "$destination/$key" else "$destination/$key/$arg"
    fun format(destination: Destination, key: String, arg: String? = null): String = format(destination.name, key, arg)
    fun format(route: SubRoute): String = format(route.destination, route.key, route.arg)
}

/** The screen [route] opens now (its own, or the one that took it over as an alias), keeping its argument; null if none. */
fun FeatureRegistry.resolve(route: SubRoute): ResolvedRoute? {
    val destination = Destination.entries.firstOrNull { it.name == route.destination }
    val screen = destination?.let { find(it, route.key) }
    if (destination != null && screen != null) return ResolvedRoute(destination, screen, route.arg)
    return aliased(Routes.format(route.destination, route.key))?.let { (d, s) -> ResolvedRoute(d, s, route.arg) }
}

/** The screen a route string ("Fly/mail/42") opens now; null if it is malformed or nothing registered answers it. */
fun FeatureRegistry.resolve(target: String): ResolvedRoute? = Routes.parse(target)?.let { resolve(it) }

fun FeatureRegistry.resolve(destination: Destination, key: String, arg: String? = null): ResolvedRoute? = resolve(SubRoute(destination.name, key, arg))

/** Selects [destination]'s tab as the bottom bar does: each tab keeps its own back stack, saved on leaving, restored on coming back. */
fun NavController.selectTab(destination: Destination) {
    navigate(destination.route()) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true; restoreState = true
    }
}

/** Goes back to [destination]'s root (its hub or its home), dropping the screens on top of it in its stack. */
fun NavController.toTabRoot(destination: Destination) {
    popBackStack(destination.route(), inclusive = false)
}

/**
 * Opens [target] from outside its tab (a notification, a widget, picture-in-picture, a link to another tab): its tab
 * first, then the screen on that tab's hub, so the bottom bar lights the right tab and Back goes to that tab's hub
 * (not to the tab the app was on). If the tab already shows exactly that screen, it stays as it is. A tab's home
 * ("Fly/cockpit") opens the tab at its root.
 */
fun NavController.openInTab(target: ResolvedRoute) {
    // Settings sits on top of a tab's stack: leave it first, or selectTab would save it into that tab's stack and a
    // later tap on the tab would land in Settings.
    if (currentBackStackEntry?.destination?.hasRoute(SettingsRoute::class) == true) popBackStack()
    selectTab(target.destination)
    if (target.home) return toTabRoot(target.destination)
    val top = currentBackStackEntry
    if (top != null && top.destination.hasRoute(SubRoute::class) && top.toRoute<SubRoute>() == target.route) return
    popBackStack(target.destination.route(), inclusive = false)
    navigate(target.route)
}

/**
 * A link between screens (ScreenContext.open): resolved like any route, pushed on the current tab when the screen
 * belongs to it (the tab's home: back to the tab's root), else opened in its own tab ([openInTab]). A key nothing
 * answers still opens, and says it isn't available in this version.
 */
fun NavController.openScreen(registry: FeatureRegistry, destination: Destination, key: String, arg: String?) {
    val target = registry.resolve(destination, key, arg) ?: return navigate(SubRoute(destination.name, key, arg))
    when {
        target.destination != destinationOf(currentBackStackEntry, registry) -> openInTab(target)
        target.home -> toTabRoot(target.destination)
        else -> navigate(target.route)
    }
}

/**
 * Opens a route that came from outside the app (MainActivity.EXTRA_OPEN): in its tab ([openInTab]). A route this
 * version doesn't know opens its destination's tab if there is one, and otherwise leaves the app where it is.
 */
fun NavController.openFromOutside(registry: FeatureRegistry, route: SubRoute) {
    val target = registry.resolve(route)
    if (target != null) openInTab(target)
    else Destination.entries.firstOrNull { it.name == route.destination }?.let { selectTab(it) }
}
