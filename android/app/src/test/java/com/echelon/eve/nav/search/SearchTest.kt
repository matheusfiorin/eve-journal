package com.echelon.eve.nav.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The search core against the website's palette (ui/shell.js score and paletteRender, e2e/shell.spec.js). */
class SearchTest {
    private fun screen(label: String, destination: String = "Plan") = SearchItem(SearchKind.Screen, SearchTarget.Screen(destination, label.lowercase()), label, destination)
    private fun action(label: String) = SearchItem(SearchKind.Action, SearchTarget.Action(label.lowercase()), label)
    private fun system(id: Long, label: String, sec: Double = 0.5) = SearchItem(SearchKind.System, SearchTarget.System(id), label, "The Forge", sec)

    private val mine = screen("Mine")
    private val mail = screen("EVE Mail", "Pilot")
    private val timers = screen("Timers", "Fly")
    private val orders = screen("Market Orders", "Pilot")
    private val refresh = action("Refresh EVE data")
    private val jita = system(30000142, "Jita", 0.9)
    private val niarja = system(30003504, "Niarja", 0.5)
    private val hek = system(30002053, "Hek", 0.5)
    private val items = listOf(mine, mail, timers, orders, refresh, jita, niarja, hek)

    private fun labels(r: SearchResults) = r.all.map { it.label }

    @Test fun scoreIsTheWebsitesThreeTiers() {
        assertEquals(3, Search.score("mi", "mine"))
        assertEquals(2, Search.score("mail", "eve mail"))
        assertEquals(1, Search.score("mn", "mine"))
        assertEquals(0, Search.score("jitxq", "jita"))
        assertEquals(1, Search.score("eda", "refresh eve data"))
        // The word test only looks after a space, as the website's includes(` ${q}`).
        assertEquals(1, Search.score("orders", "market-orders"))
    }

    @Test fun typingMinePutsTheMineScreenFirst() {
        // e2e/shell.spec.js: 'mine' selects Mine. No other label holds m-i-n-e in order.
        assertEquals(listOf("Mine"), labels(Search.rank("mine", items)))
    }

    @Test fun aSystemNameFindsTheSystem() {
        val r = Search.rank("niarja", items)
        assertEquals(SearchKind.System, r.items.first().kind)
        assertEquals("Niarja", r.items.first().label)
    }

    @Test fun noMatchIsEmpty() {
        assertTrue(Search.rank("jitxq", items).isEmpty)
    }

    @Test fun betterScoresComeFirstAndTiesKeepTheSourceOrder() {
        // "m": Mine (3), Market Orders (3), EVE Mail (2), Timers (1), and nothing else holds an m.
        assertEquals(listOf("Mine", "Market Orders", "EVE Mail", "Timers"), labels(Search.rank("m", items)))
        // Ties keep the items' own order, whatever their kind: the index is what lists screens, actions, systems.
        val tie = listOf(screen("Haul routes"), system(1, "Hek"), action("Hide"))
        assertEquals(listOf("Haul routes", "Hek", "Hide"), labels(Search.rank("h", tie)))
    }

    @Test fun theQueryIsTrimmedAndCaseAndAccentsDontMatter() {
        assertEquals("Jita", Search.rank("  JITA ", items).items.first().label)
        val cafe = screen("Café")
        assertEquals(listOf("Café"), labels(Search.rank("cafe", listOf(cafe))))
        assertEquals(listOf("Café"), labels(Search.rank("CAFÉ", listOf(cafe))))
    }

    @Test fun foldKeepsOneCharacterForOne() {
        val s = "Ōsaka İstanbul Straße"
        assertEquals(s.length, Search.fold(s).length)
        assertEquals("osaka", Search.fold("Ōsaka"))
    }

    @Test fun anEmptyQueryListsScreensAndActionsButNoSystems() {
        val r = Search.rank("", items)
        assertTrue(r.recent.isEmpty())
        assertEquals(listOf("Mine", "EVE Mail", "Timers", "Market Orders", "Refresh EVE data"), labels(r))
    }

    @Test fun anEmptyQueryPutsRecentsFirstWithoutRepeatingThem() {
        val r = Search.rank(" ", items, recents = listOf(jita.id, "system:404", timers.id, jita.id))
        assertEquals(listOf("Jita", "Timers"), r.recent.map { it.label })
        assertEquals(listOf("Mine", "EVE Mail", "Market Orders", "Refresh EVE data"), r.items.map { it.label })
    }

    @Test fun recentsAreIgnoredOnceThereIsAQuery() {
        assertTrue(Search.rank("ji", items, recents = listOf(timers.id)).recent.isEmpty())
    }

    @Test fun resultsAreCutAtForty() {
        val many = (1..100).map { system(it.toLong(), "System $it") }
        assertEquals(40, Search.rank("sys", many).items.size)
        assertEquals(40, Search.rank("", (1..100).map { screen("Screen $it") }).items.size)
        assertEquals(3, Search.rank("sys", many, limit = 3).items.size)
    }

    @Test fun highlightMarksWhatMatched() {
        assertEquals(listOf(0, 1), Search.highlight("ji", "Jita"))
        assertEquals(listOf(4, 5, 6, 7), Search.highlight("mail", "EVE Mail"))
        assertEquals(listOf(0, 2), Search.highlight("mn", "Mine"))
        assertEquals(emptyList<Int>(), Search.highlight("xyz", "Mine"))
        assertEquals(emptyList<Int>(), Search.highlight("", "Mine"))
        assertEquals(listOf(0, 1, 2, 3), Search.highlight("cafe", "Café"))
    }

    @Test fun rememberPutsThePickFirstWithoutRepeatsAndKeepsFive() {
        assertEquals(listOf("a"), Search.remember(emptyList(), "a"))
        assertEquals(listOf("b", "a"), Search.remember(listOf("a", "b"), "b"))
        assertEquals(listOf("f", "a", "b", "c", "d"), Search.remember(listOf("a", "b", "c", "d", "e"), "f"))
        assertEquals(listOf("c", "a", "b", "d", "e"), Search.remember(listOf("a", "b", "c", "d", "e"), "c"))
    }

    @Test fun scoreMatchesTheWebsiteOnEdgeCases() {
        // (query, label, the website's score(q, s)), from ui/shell.js run under Node.
        val cases = listOf(
            Triple("a b", "a big ship", 3), Triple("big s", "a big ship", 2), Triple("a s", "a big ship", 1),
            Triple("jitaa", "jita", 0), Triple("aa", "a", 0), Triple("aa", "banana", 1), Triple("", "jita", 3),
            Triple("ji ta", "jita", 0), Triple("4", "jita iv - moon 4", 2), Triple("iv-", "jita iv - moon 4", 1),
        )
        cases.forEach { (q, s, expected) -> assertEquals("score(\"$q\", \"$s\")", expected, Search.score(q, s)) }
    }

    @Test fun lettersWithAStrokeFoldToo() {
        assertEquals("lodz oslo", Search.fold("Łódź Øslo"))
        assertEquals(listOf("Łódź"), labels(Search.rank("lodz", listOf(screen("Łódź")))))
    }

    @Test fun recentsAreCappedAtFiveAndTheFirstItemWithAnIdWins() {
        val many = (1..8).map { screen("Screen $it") }
        assertEquals(Search.RECENTS, Search.rank("", many, recents = many.map { it.id }).recent.size)
        val asScreen = SearchItem(SearchKind.Screen, SearchTarget.Settings, "Settings")
        val asAction = SearchItem(SearchKind.Action, SearchTarget.Settings, "Settings", "Open settings")
        assertEquals(listOf(asScreen), Search.rank("", listOf(asScreen, asAction), recents = listOf("settings")).recent)
    }

    @Test fun aNegativeLimitIsNoResults() {
        assertTrue(Search.rank("ji", items, limit = -1).isEmpty)
        assertTrue(Search.rank("", items, recents = listOf(jita.id), limit = -1).isEmpty)
        assertEquals(emptyList<String>(), Search.remember(listOf("a"), "b", max = -1))
    }

    @Test fun highlightOfAnItemUsesItsFoldedLabel() {
        assertEquals(Search.highlight("mail", "EVE Mail"), Search.highlight("mail", mail))
    }

    @Test fun idsAreStable() {
        // Recents are stored by id: these strings must not change.
        assertEquals("screen:Plan/mining", SearchTarget.Screen("Plan", "mining").id)
        assertEquals("settings", SearchTarget.Settings.id)
        assertEquals("action:refresh", SearchTarget.Action("refresh").id)
        assertEquals("system:30000142", SearchTarget.System(30000142).id)
        assertEquals("item:27102", SearchTarget.Item(27102).id)
    }

    @Test fun anEmptyQueryListsNoMarketItemsButAQueryFindsThem() {
        val implant = SearchItem(SearchKind.Item, SearchTarget.Item(27102), "Inherent Implants 'Highwall' Mining MX-1003", "Market · Hardwiring › Industry Implants")
        val withItems = items + implant
        assertEquals(labels(Search.rank("", items)), labels(Search.rank("", withItems)))
        assertEquals(listOf(implant.label), labels(Search.rank("highwall", withItems)))
        // A picked item comes back in the recents like any other pick.
        assertEquals(listOf(implant), Search.rank("", withItems, recents = listOf("item:27102")).recent)
    }
}
