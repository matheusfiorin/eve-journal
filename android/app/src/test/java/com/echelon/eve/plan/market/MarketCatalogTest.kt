package com.echelon.eve.plan.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The shape the pipeline's marketCatalog builds (tests/market-pipeline.test.js), trimmed to implants and a mineral.
private const val CATALOG = """{"version":"abc123","groups":{
 "27":["Implants & Boosters",0],"532":["Implants",27],"1505":["Hardwiring",532],"1506":["Industry Implants",1505],
 "531":["Skill Hardwiring",532],"1857":["Minerals",0],"777":["Lost",99999]},
 "types":[[27100,"Inherent Implants 'Highwall' Mining MX-1001",1506],[27102,"Inherent Implants 'Highwall' Mining MX-1003",1506],
  [9899,"Ocular Filter - Basic",531],[34,"Tritanium",1857],[35,"Pyerite",1857],[999,"Mining Upgrade",777],
  ["bad","row",1],[36]]}"""

class MarketCatalogTest {
    private val catalog = MarketCatalog.parse(CATALOG)!!

    @Test fun parsesItemsAndGroupsAndSkipsRowsThatDontFit() {
        assertEquals("abc123", catalog.version)
        assertEquals(6, catalog.items.size)
        assertEquals("Tritanium", catalog.item(34)?.name)
        assertEquals(1857, catalog.item(34)?.group)
        assertNull(catalog.item(36))
        // A group whose parent the document doesn't hold becomes a top-level group rather than unreachable.
        assertNull(catalog.groups[777]?.parent)
    }

    @Test fun rejectsADocumentThatIsNotACatalog() {
        assertNull(MarketCatalog.parse("not json"))
        assertNull(MarketCatalog.parse("""{"version":"x"}"""))
        assertNull(MarketCatalog.parse("[]"))
    }

    @Test fun walksTheGroupTreeFromTheTop() {
        assertEquals(listOf("Implants & Boosters", "Lost", "Minerals"), catalog.roots().map { it.name })
        assertEquals(listOf("Hardwiring", "Skill Hardwiring"), catalog.subgroups(532).map { it.name })
        assertEquals(listOf(27100L, 27102L), catalog.itemsIn(1506).map { it.id })
        assertEquals(listOf("Implants & Boosters", "Implants", "Hardwiring", "Industry Implants"), catalog.path(1506).map { it.name })
        assertTrue(catalog.path(424242).isEmpty())
    }

    @Test fun ranksExactThenPrefixThenWordStartsThenAnyMatch() {
        assertEquals(listOf("Tritanium"), catalog.search("tritanium").map { it.name })
        // "mining": "Mining Upgrade" starts with it, then the names where it starts a word ("… Mining MX-…").
        assertEquals(listOf("Mining Upgrade", "Inherent Implants 'Highwall' Mining MX-1001", "Inherent Implants 'Highwall' Mining MX-1003"), catalog.search("Mining").map { it.name })
        // Every word must match, in any order.
        assertEquals(listOf(27102L), catalog.search("mx-1003 highwall").map { it.id })
        // "rit" only matches inside a word; of two such matches the shorter name comes first.
        assertEquals(listOf(35L, 34L), catalog.search(" rit ").map { it.id })
        // Extra spaces inside the query don't matter.
        assertEquals(999L, catalog.search("mining   upgrade").first().id)
    }

    @Test fun findsItemsByTheirGroupAfterEveryNameMatch() {
        // Neither name holds "minerals": they match through their group, after any name match.
        assertEquals(setOf(34L, 35L), catalog.search("minerals").map { it.id }.toSet())
        // "hardwiring" is in the Ocular Filter's and the Highwall's group path; nothing has it in its name.
        assertEquals(setOf(9899L, 27100L, 27102L), catalog.search("hardwiring").map { it.id }.toSet())
        // A name match beats a group match: "implants" is in the Highwall names, and only in the Ocular Filter's path.
        assertEquals(9899L, catalog.search("implants").last().id)
    }

    @Test fun anEmptyQueryFindsNothingAndTheLimitHolds() {
        assertTrue(catalog.search("   ").isEmpty())
        assertEquals(1, catalog.search("i", limit = 1).size)
        assertTrue(catalog.search("zzz").isEmpty())
    }
}
