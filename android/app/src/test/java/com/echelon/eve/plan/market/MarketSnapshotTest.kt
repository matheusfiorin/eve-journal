package com.echelon.eve.plan.market

import com.echelon.eve.testing.echelon
import com.echelon.eve.testing.echelonPaparazzi
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test

class MarketSnapshotTest {
    @get:Rule val paparazzi = echelonPaparazzi(tall = true)
    private val catalog = MarketFixtures.catalog
    private val highwall = MarketFixtures.highwall

    @Test fun groups() = paparazzi.echelon { MarketScreen(MarketUi(catalog = catalog), MarketActions(), scroll = false) }

    @Test fun aGroup() = paparazzi.echelon {
        MarketScreen(MarketUi(catalog = catalog, stack = listOf(MarketPage.Groups, MarketPage.Group(27, "Implants & Boosters"), MarketPage.Group(532, "Implants"))), MarketActions(), scroll = false)
    }

    @Test fun search() = paparazzi.echelon {
        MarketScreen(MarketUi(catalog = catalog, query = "highwall", hits = catalog.search("highwall")), MarketActions(), scroll = false)
    }

    @Test fun noMatch() = paparazzi.echelon { MarketScreen(MarketUi(catalog = catalog, query = "zzz"), MarketActions(), scroll = false) }

    @Test fun itemAtBothHubs() = paparazzi.echelon {
        MarketScreen(MarketUi(
            catalog = catalog,
            stack = listOf(MarketPage.Groups, MarketPage.Item(highwall.id, highwall.name)),
            quotes = mapOf(highwall.id to mapOf("jita" to QuoteState.Ready(MarketFixtures.jita), "thera" to QuoteState.Ready(MarketFixtures.thera))),
            history = mapOf(highwall.id to mapOf("jita" to HistoryState.Ready(MarketFixtures.jitaHistory), "thera" to HistoryState.Ready(MarketFixtures.theraHistory))),
        ), MarketActions(), scroll = false, zone = ZoneOffset.UTC)
    }

    @Test fun itemWithAnEmptyAndAFailedHub() = paparazzi.echelon {
        MarketScreen(MarketUi(
            catalog = catalog,
            stack = listOf(MarketPage.Groups, MarketPage.Item(34, "Tritanium")),
            quotes = mapOf(34L to mapOf("jita" to QuoteState.Failed("EVE did not answer for Jita 4-4."), "thera" to QuoteState.Ready(MarketFixtures.theraEmpty))),
            history = mapOf(34L to mapOf("jita" to HistoryState.Loading, "thera" to HistoryState.Failed)),
        ), MarketActions(), scroll = false, zone = ZoneOffset.UTC)
    }

    @Test fun shoppingList() = paparazzi.echelon {
        MarketScreen(MarketUi(catalog = catalog, stack = listOf(MarketPage.Groups, MarketPage.ShoppingList), list = MarketFixtures.list, books = MarketFixtures.books), MarketActions(), scroll = false)
    }

    @Test fun emptyShoppingList() = paparazzi.echelon {
        MarketScreen(MarketUi(catalog = catalog, stack = listOf(MarketPage.Groups, MarketPage.ShoppingList)), MarketActions(), scroll = false)
    }

    @Test fun itemOnTheShoppingList() = paparazzi.echelon {
        MarketScreen(MarketUi(
            catalog = catalog,
            stack = listOf(MarketPage.Groups, MarketPage.Item(highwall.id, highwall.name)),
            quotes = mapOf(highwall.id to mapOf("jita" to QuoteState.Ready(MarketFixtures.jita), "thera" to QuoteState.Ready(MarketFixtures.thera))),
            list = MarketFixtures.list,
        ), MarketActions(), scroll = false, zone = ZoneOffset.UTC)
    }

    @Test fun listNotLoaded() = paparazzi.echelon { MarketScreen(MarketUi(note = "The market list didn’t load. Check the connection and try again."), MarketActions(), scroll = false) }
}
