package com.echelon.eve.plan

import com.echelon.eve.fly.fitting.FittingRoute
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.Feature
import com.echelon.eve.nav.FeatureRegistry
import com.echelon.eve.nav.SubScreen
import com.echelon.eve.plan.build.BuildRoute
import com.echelon.eve.plan.crew.CrewRoute
import com.echelon.eve.plan.explore.ExploreRoute
import com.echelon.eve.plan.goals.GoalsRoute
import com.echelon.eve.plan.haul.HaulRoute
import com.echelon.eve.plan.market.MarketRoute
import com.echelon.eve.plan.mine.MineRoute
import com.echelon.eve.plan.planets.PlanetsRoute
import com.echelon.eve.plan.sell.SellRoute
import com.echelon.eve.plan.starmap.StarMapRoute
import com.echelon.eve.plan.trade.TradeRoute
import com.echelon.eve.ui.EchelonIcons

/**
 * PLAN: decide what to do next. Each screen runs the web's own planner through the bridge (android/js/plan, one adapter
 * per screen) on the market, gate map and order book that PlanEngine keeps loaded; Wing goals is the journal's goals.
 */
object PlanFeature : Feature {
    override val destination = Destination.Plan
    /** Next up (core.nextup) is built here, from the planners, and drawn by the Plan tab and the Cockpit. */
    override fun start(container: com.echelon.eve.AppContainer) = com.echelon.eve.plan.nextup.startNextUp(container)
    override fun install(registry: FeatureRegistry) {
        // Next up first: the website's Bridge list as a card at the top of the hub (and a page the Cockpit's line opens).
        registry.register(destination, SubScreen("nextup", "Next up", "What to do next, for both pilots", EchelonIcons.Sparkle, 0, card = { ctx, _ -> com.echelon.eve.plan.nextup.NextUpCard(ctx) }) { com.echelon.eve.plan.nextup.NextUpRoute(it) })
        // What to go and do, then what to do with what you bring back, then where it all is, then the wing: who is best
        // at what, then its goals.
        registry.register(destination, SubScreen("explore", "Explore", "Where to scan for relic and data sites", EchelonIcons.Search, 10, section = ACTIVITIES) { ExploreRoute(it) })
        registry.register(destination, SubScreen("mining", "Mine", "What to mine and where", EchelonIcons.Plan, 20, section = ACTIVITIES) { MineRoute(it) })
        registry.register(destination, SubScreen("planets", "Planets", "Colonies, extractors and storage", EchelonIcons.Gauge, 25, section = ACTIVITIES) { PlanetsRoute(it) })
        registry.register(destination, SubScreen("industry", "Build", "Which blueprint to buy and build", EchelonIcons.Plan, 30, section = ACTIVITIES) { BuildRoute(it) })
        registry.register(destination, SubScreen("fitting", "Fitting", "EHP, DPS, capacitor and speed of a fit", EchelonIcons.Fly, 35, section = ACTIVITIES) { FittingRoute(it) })
        registry.register(destination, SubScreen("market", "Market", "Item prices at Jita and Thera", EchelonIcons.Search, 38, section = MARKET) { MarketRoute(it) })
        registry.register(destination, SubScreen("trade", "Trade", "Trade and haul opportunities", EchelonIcons.Swap, 40, section = MARKET) { TradeRoute(it) })
        registry.register(destination, SubScreen("sell", "Sell", "The best markets for a cargo", EchelonIcons.Plan, 50, section = MARKET) { SellRoute(it) })
        registry.register(destination, SubScreen("haul", "Haul routes", "Safest, balanced and shortest routes", EchelonIcons.Route, 60, section = MARKET) { HaulRoute(it) })
        // The Star map, right under Haul routes, in a section of its own: it is no market tool. Its arg is where it
        // opens (the site's "r=…&s=…", or a system id: MapPlace.parse), else the pilot's system, else Jita.
        registry.register(destination, SubScreen("map", "Star map", "Regions, live kills, sovereignty and jump range", EchelonIcons.Waypoint, 65, section = NAVIGATION) { StarMapRoute(it) })
        registry.register(destination, SubScreen("crew", "Crew", "Who is best at what, and what the wing owns", EchelonIcons.Wing, 67, section = WING) { CrewRoute(it) })
        registry.register(destination, SubScreen("goals", "Wing goals", "Shared goals and their progress", EchelonIcons.Wing, 70, section = WING) { GoalsRoute(it) })
    }
}

// The Plan hub's sections (nav.SubScreen.section), in the order of their first rows.
private const val ACTIVITIES = "Activities"
private const val MARKET = "Market"
private const val NAVIGATION = "Navigation"
private const val WING = "Wing"
