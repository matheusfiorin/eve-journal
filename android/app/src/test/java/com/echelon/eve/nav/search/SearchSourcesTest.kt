package com.echelon.eve.nav.search

import com.echelon.eve.core.model.MarketData
import com.echelon.eve.core.model.MarketSnapshot
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.SolarSystem
import com.echelon.eve.core.model.UniverseDoc
import com.echelon.eve.plan.market.MarketFixtures
import com.echelon.eve.plan.market.searchEntries
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the global search indexes: screens and Settings, the shell's actions, every solar system and every market item. */
class SearchSourcesTest {
    private fun system(id: Long, name: String, sec: Double = 0.5, region: Long = 10000002) = SolarSystem(id, name, sec, region, emptyList(), 0, null)
    private val regions = mapOf(10000002L to "The Forge", 10000043L to "Domain")

    // ---- screens ----

    @Test fun aScreenNamedLikeItsTabHasNoHint() {
        assertEquals("", SearchSources.screens(listOf(ScreenEntry("Corp", "Corp", "home", "Corp"))).first().hint)
    }

    @Test fun twoScreensWithTheSameTitleInDifferentTabsStayApart() {
        val items = SearchSources.screens(listOf(ScreenEntry("Pilot", "Pilot", "wallet", "Wallet"), ScreenEntry("Corp", "Corp", "wallet", "Wallet")))
        assertEquals(listOf("screen:Pilot/wallet", "screen:Corp/wallet"), items.take(2).map { it.id })
        assertEquals(listOf("Pilot", "Corp"), items.take(2).map { it.hint })
    }

    @Test fun screensKeepTheirOrderAndTabAndEndWithSettings() {
        val entries = listOf(
            ScreenEntry("Plan", "Plan", "mining", "Mine"),
            ScreenEntry("Fly", "Fly", "timers", "Timers"),
            ScreenEntry("Pilot", "Pilot", "mail", "EVE Mail"),
        )
        val items = SearchSources.screens(entries)
        assertEquals(listOf("Mine", "Timers", "EVE Mail", "Settings"), items.map { it.label })
        assertEquals(listOf("Plan", "Fly", "Pilot", ""), items.map { it.hint })
        assertTrue(items.all { it.kind == SearchKind.Screen })
        assertEquals(SearchTarget.Screen("Plan", "mining"), items[0].target)
        assertEquals("screen:Pilot/mail", items[2].id)
        assertEquals(SearchTarget.Settings, items.last().target)
    }

    @Test fun withNoScreensSettingsIsStillThere() {
        assertEquals(listOf(SearchTarget.Settings), SearchSources.screens(emptyList()).map { it.target })
    }

    // ---- shell actions ----

    private fun actions(flying: Pilot?, connected: List<Pilot>) = SearchSources.shellActions(flying, connected).map { it.label to it.id }

    @Test fun withNobodyFlyingEveryConnectedPilotCanBeFlownInPilotOrder() {
        assertEquals(listOf(
            "Refresh EVE data" to "action:refresh",
            "Fly as Fiofka" to "action:fly-as:${Pilot.Fiofka.id}",
            "Fly as Decxus" to "action:fly-as:${Pilot.Decxus.id}",
        ), actions(null, listOf(Pilot.Decxus, Pilot.Fiofka)))
    }

    @Test fun theFlyingPilotIsNotOffered() {
        assertEquals(listOf("Refresh EVE data", "Fly as Fiofka"), actions(Pilot.Decxus, Pilot.entries).map { it.first })
    }

    @Test fun withOnlyTheFlyingPilotConnectedOnlyRefreshIsLeft() {
        assertEquals(listOf("Refresh EVE data"), actions(Pilot.Fiofka, listOf(Pilot.Fiofka)).map { it.first })
    }

    @Test fun aPilotNotConnectedCantBeFlown() {
        assertEquals(listOf("Refresh EVE data", "Fly as Decxus"), actions(null, listOf(Pilot.Decxus)).map { it.first })
    }

    @Test fun withNobodyConnectedOnlyRefreshIsLeft() {
        assertEquals(listOf("Refresh EVE data"), actions(null, emptyList()).map { it.first })
    }

    @Test fun actionsAreActionsAndARepeatedPilotIsListedOnce() {
        val items = SearchSources.shellActions(null, listOf(Pilot.Fiofka, Pilot.Fiofka))
        assertTrue(items.all { it.kind == SearchKind.Action && it.target is SearchTarget.Action })
        assertEquals(2, items.size)
    }

    // ---- systems ----

    @Test fun aSystemsHintIsItsRegionAndSecurity() {
        val items = SearchSources.systems(listOf(system(30000142, "Jita", 0.9459), system(30003504, "Niarja", 0.5, 10000043)), regions::get)
        assertEquals(listOf("The Forge · 0.9", "Domain · 0.5"), items.map { it.hint })
        assertEquals(listOf(0.9459, 0.5), items.map { it.sec })
        assertEquals(SearchTarget.System(30000142), items[0].target)
        assertTrue(items.all { it.kind == SearchKind.System })
    }

    @Test fun withNoRegionNameTheHintIsTheSecurityAlone() {
        val items = SearchSources.systems(listOf(system(1, "1DQ1-A", -0.38, 10000060), system(2, "Blank", 0.04, 10000099)), mapOf(10000099L to "")::get)
        assertEquals(listOf("-0.4", "0.1"), items.map { it.hint })
    }

    @Test fun theSecurityIsEvesRoundedFigure() {
        val hints = SearchSources.systems(listOf(system(1, "A", 0.04), system(2, "B", -0.04), system(3, "C", 0.45), system(4, "D", 1.0)), regions::get).map { it.hint }
        assertEquals(listOf("The Forge · 0.1", "The Forge · 0.0", "The Forge · 0.5", "The Forge · 1.0"), hints)
    }

    @Test fun systemsAreInIdOrderLikeTheWebsite() {
        val shuffled = listOf(system(5, "Beta"), system(9, "alpha"), system(3, "beta"), system(1, "Amarr"), system(2, "Jita"))
        val sorted = SearchSources.systems(shuffled, regions::get).map { it.label to (it.target as SearchTarget.System).systemId }
        assertEquals(listOf("Amarr" to 1L, "Jita" to 2L, "beta" to 3L, "Beta" to 5L, "alpha" to 9L), sorted)
        assertEquals("the input's order doesn't matter", sorted, SearchSources.systems(shuffled.reversed(), regions::get).map { it.label to (it.target as SearchTarget.System).systemId })
    }

    // ---- the index ----

    private fun index(): SearchIndex = SearchIndex(
        SearchSources.screens(listOf(ScreenEntry("Plan", "Plan", "mining", "Mine"), ScreenEntry("Plan", "Plan", "trade", "Trade"))),
        SearchSources.shellActions(Pilot.Fiofka, Pilot.entries),
        SearchSources.systems(listOf(system(30000142, "Jita", 0.9459), system(30002187, "Amarr", 1.0, 10000043)), regions::get),
    )

    @Test fun theIndexListsScreensThenActionsThenSystems() {
        assertEquals(listOf("Mine", "Trade", "Settings", "Refresh EVE data", "Fly as Decxus", "Jita", "Amarr"), index().all.map { it.label })
    }

    @Test fun everyItemInTheIndexHasItsOwnId() {
        val all = index().all
        assertEquals(all.size, all.distinctBy { it.id }.size)
    }

    @Test fun aShortQueryKeepsTheWebsitesOrderOnTies() {
        // Both score 1 for "a" (a subsequence, not at a word start), so the id order decides, as on the website.
        val systems = SearchSources.systems(listOf(system(2, "Niarja"), system(1, "Tama")), regions::get)
        assertEquals(listOf("Tama", "Niarja"), SearchIndex(emptyList(), emptyList(), systems).rank("a").items.map { it.label })
    }

    @Test fun typingJitaFindsTheSystem() {
        val r = index().rank("jita")
        assertEquals(listOf("system:30000142"), r.all.map { it.id })
        assertEquals("The Forge · 0.9", r.items.single().hint)
    }

    @Test fun anEmptyQueryListsRecentsThenScreensAndActionsButNoSystems() {
        val r = index().rank("", recents = listOf("system:30000142", "screen:Plan/trade"))
        assertEquals(listOf("Jita", "Trade"), r.recent.map { it.label })
        assertEquals(listOf("Mine", "Settings", "Refresh EVE data", "Fly as Decxus"), r.items.map { it.label })
    }

    @Test fun theEmptyIndexFindsNothing() {
        assertTrue(SearchIndex.Empty.all.isEmpty())
        assertTrue(SearchIndex.Empty.rank("jita").isEmpty)
        assertTrue(SearchIndex.Empty.rank("").isEmpty)
    }

    // ---- from the gate map ----

    @Test fun systemsComeFromTheGateMapAsTheMarketReadsIt() {
        // systems[id] = [name, sec, region, links, belts, pos, p2, constellation]; regions[id] = name (worker/index.js).
        val gateMap = Json.parseToJsonElement("""
            {"systems": {
                "30002187": ["Amarr", 1.0, 10000043, [30003504], 7, [0, 0, 0], [0, 0], 20000322],
                "30000142": ["Jita", 0.9459, 10000002, [30000144], 9, [0, 0, 0], [0, 0], 20000020],
                "30004759": ["1DQ1-A", -0.3818, 10000060, [], 3, [0, 0, 0], [0, 0], 20000696]
             },
             "regions": {"10000002": "The Forge", "10000043": "Domain"}}
        """) as JsonObject
        val market = MarketData(MarketSnapshot(universeVersion = "v1"), UniverseDoc("v1", gateMap))
        val items = SearchSources.systems(market.systems.values, market::regionName)
        assertEquals(listOf("Jita" to "The Forge · 0.9", "Amarr" to "Domain · 1.0", "1DQ1-A" to "-0.4"), items.map { it.label to it.hint })
        assertEquals(-0.3818, items[2].sec!!, 1e-9)
        assertEquals(listOf("system:30004759"), SearchIndex(emptyList(), emptyList(), items).rank("1dq").all.map { it.id })
    }

    // ---- market items ----

    @Test fun marketItemsSayWhereTheySitOnTheMarketAndComeLast() {
        val items = SearchSources.items(MarketFixtures.catalog.searchEntries())
        assertEquals(5, items.size)
        val highwall = items.first { it.id == "item:27102" }
        assertEquals("Inherent Implants 'Highwall' Mining MX-1003", highwall.label)
        assertEquals("Market · Hardwiring › Industry Implants", highwall.hint)
        assertEquals("Market · Minerals", items.first { it.id == "item:34" }.hint)
        assertTrue(items.all { it.kind == SearchKind.Item })
        assertEquals("Market", SearchSources.items(listOf(MarketEntry(1, "Loose", emptyList()))).single().hint)

        val index = SearchIndex(emptyList(), emptyList(), SearchSources.systems(listOf(system(30000142, "Tritanium Gate", 0.9))) { "The Forge" }, items)
        assertEquals(listOf("system:30000142", "item:34"), index.rank("tritanium").all.map { it.id })
    }
}
