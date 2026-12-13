package com.echelon.eve.plan.market

/** A small catalog and quotes for the Market screen's tests and screenshots. */
object MarketFixtures {
    /** 2026-12-12 03:00 UTC: when the fixture prices were "read". */
    const val READ = 1_797_044_400_000L
    val TODAY: java.time.LocalDate = java.time.LocalDate.parse("2026-12-12")

    val catalog: MarketCatalog = MarketCatalog.parse("""{"version":"fx","groups":{
 "27":["Implants & Boosters",0],"532":["Implants",27],"1505":["Hardwiring",532],"1506":["Industry Implants",1505],
 "531":["Skill Hardwiring",532],"1857":["Minerals",0],"475":["Manufacture & Research",0],"533":["Materials",475]},
 "types":[[27100,"Inherent Implants 'Highwall' Mining MX-1001",1506],[27102,"Inherent Implants 'Highwall' Mining MX-1003",1506],
  [9899,"Ocular Filter - Basic",531],[34,"Tritanium",1857],[35,"Pyerite",1857]]}""")!!

    val highwall: CatalogItem = catalog.item(27102)!!
    val jita = HubQuote.of(MarketHub.JITA, listOf(
        MarketOrder(1, false, 2_480_000.0, 14, 60003760, 30000142), MarketOrder(2, false, 2_550_000.0, 30, 60003760, 30000142),
        MarketOrder(3, true, 2_210_000.0, 8, 60003760, 30000142),
    ), at = READ)
    val thera = HubQuote.of(MarketHub.THERA, listOf(MarketOrder(4, false, 3_900_000.0, 2, 60015146, 31000005)), at = READ)
    val theraEmpty = HubQuote.of(MarketHub.THERA, emptyList(), at = READ)

    /** Sell books for the shopping list: Jita has everything; Thera has two Highwalls and no Tritanium. */
    val jitaHighwallBook = HubBook.of(MarketHub.JITA, listOf(
        MarketOrder(1, false, 2_480_000.0, 14, 60003760, 30000142), MarketOrder(2, false, 2_550_000.0, 30, 60003760, 30000142),
        MarketOrder(3, true, 2_210_000.0, 8, 60003760, 30000142),
    ), at = READ)
    val theraHighwallBook = HubBook.of(MarketHub.THERA, listOf(MarketOrder(4, false, 3_900_000.0, 2, 60015146, 31000005)), at = READ)
    val jitaTritaniumBook = HubBook.of(MarketHub.JITA, listOf(MarketOrder(5, false, 3.95, 2_000_000, 60003760, 30000142)), at = READ)
    val theraTritaniumBook = HubBook.of(MarketHub.THERA, emptyList(), at = READ)
    val jitaMx1001Book = HubBook.of(MarketHub.JITA, listOf(MarketOrder(6, false, 1_100_000.0, 3, 60003760, 30000142)), at = READ)

    /** Highwall MX-1003 ×5, Tritanium ×1,000 and Highwall MX-1001 ×1, read at both hubs (Thera's MX-1001 failed). */
    val list = listOf(ShoppingLine(27102, 5), ShoppingLine(34, 1000), ShoppingLine(27100, 1))
    val books: Map<Long, Map<String, BookState>> = mapOf(
        27102L to mapOf("jita" to BookState.Ready(jitaHighwallBook), "thera" to BookState.Ready(theraHighwallBook)),
        34L to mapOf("jita" to BookState.Ready(jitaTritaniumBook), "thera" to BookState.Ready(theraTritaniumBook)),
        27100L to mapOf("jita" to BookState.Ready(jitaMx1001Book), "thera" to BookState.Failed),
    )

    /** A month at Jita (busy) and Thera (two sales), ending on [TODAY]. */
    val jitaHistory = HistorySummary.of((0 until 30).map { i ->
        HistoryDay(TODAY.minusDays(30L - i).toString(), 2_400_000.0 + (i % 7) * 25_000.0 - i * 3_000.0, 2_300_000.0, 2_600_000.0, 40L + (i * 13) % 50, 20)
    }, TODAY)
    val theraHistory = HistorySummary.of(listOf(HistoryDay(TODAY.minusDays(20).toString(), 4_100_000.0, 4_100_000.0, 4_100_000.0, 1, 1), HistoryDay(TODAY.minusDays(3).toString(), 3_950_000.0, 3_950_000.0, 3_950_000.0, 2, 1)), TODAY)
}
