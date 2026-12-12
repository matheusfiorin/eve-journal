package com.echelon.eve.plan.market

/** A small catalog and quotes for the Market screen's tests and screenshots. */
object MarketFixtures {
    val catalog: MarketCatalog = MarketCatalog.parse("""{"version":"fx","groups":{
 "27":["Implants & Boosters",0],"532":["Implants",27],"1505":["Hardwiring",532],"1506":["Industry Implants",1505],
 "531":["Skill Hardwiring",532],"1857":["Minerals",0],"475":["Manufacture & Research",0],"533":["Materials",475]},
 "types":[[27100,"Inherent Implants 'Highwall' Mining MX-1001",1506],[27102,"Inherent Implants 'Highwall' Mining MX-1003",1506],
  [9899,"Ocular Filter - Basic",531],[34,"Tritanium",1857],[35,"Pyerite",1857]]}""")!!

    val highwall: CatalogItem = catalog.item(27102)!!
    val jita = HubQuote.of(MarketHub.JITA, listOf(
        MarketOrder(1, false, 2_480_000.0, 14, 60003760, 30000142), MarketOrder(2, false, 2_550_000.0, 30, 60003760, 30000142),
        MarketOrder(3, true, 2_210_000.0, 8, 60003760, 30000142),
    ), at = 0)
    val thera = HubQuote.of(MarketHub.THERA, listOf(MarketOrder(4, false, 3_900_000.0, 2, 60015146, 31000005)), at = 0)
    val theraEmpty = HubQuote.of(MarketHub.THERA, emptyList(), at = 0)
}
