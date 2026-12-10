package com.echelon.eve.nav

import com.echelon.eve.ui.EchelonIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

/** The alias rules: an old route opens the screen that took it over, and a bad alias fails when the registry is built. */
class RouteAliasTest {
    private fun screen(key: String, vararg aliases: String) = SubScreen(key, key, "", EchelonIcons.Plan, aliases = aliases.toList()) {}

    private fun registry(vararg screens: Pair<Destination, SubScreen>) = FeatureRegistry(listOf(object : Feature {
        override val destination = Destination.Plan
        override fun install(registry: FeatureRegistry) { screens.forEach { (d, s) -> registry.register(d, s) } }
    }))

    private fun failsToBuild(vararg screens: Pair<Destination, SubScreen>) {
        assertThrows(IllegalArgumentException::class.java) { registry(*screens) }
    }

    @Test fun anOldRouteOpensTheScreenThatTookItOverWithItsArgument() {
        val wallet = screen("wallet", "Fly/wallet", "Fly/isk")
        val r = registry(Destination.Corp to wallet, Destination.Fly to screen("cockpit"))
        val moved = r.resolve("Fly/wallet/42")!!
        assertEquals(Destination.Corp, moved.destination)
        assertSame(wallet, moved.screen)
        assertEquals(SubRoute("Corp", "wallet", "42"), moved.route)
        assertEquals(SubRoute("Corp", "wallet"), r.resolve("Fly/isk")?.route)
        assertEquals("the screen's own route still works", SubRoute("Corp", "wallet", "1"), r.resolve(SubRoute("Corp", "wallet", "1"))?.route)
        assertEquals("a screen that did not move", SubRoute("Fly", "cockpit"), r.resolve(Destination.Fly, "cockpit")?.route)
        assertNull(r.resolve("Fly/nothing"))
    }

    @Test fun anAliasMayNameADestinationThatNoLongerExists() {
        val r = registry(Destination.Fly to screen("skills", "Gone/skills"))
        assertEquals(SubRoute("Fly", "skills", "all"), r.resolve("Gone/skills/all")?.route)
    }

    @Test fun anAliasNeverHidesARegisteredScreen() {
        failsToBuild(Destination.Fly to screen("wallet"), Destination.Corp to screen("wallet", "Fly/wallet"))
        failsToBuild(Destination.Corp to screen("wallet", "Fly/wallet"), Destination.Fly to screen("wallet"))
        failsToBuild(Destination.Fly to screen("wallet", "Fly/wallet"))
    }

    @Test fun anAliasBelongsToOneScreen() {
        failsToBuild(Destination.Corp to screen("wallet", "Fly/wallet"), Destination.Plan to screen("isk", "Fly/wallet"))
        failsToBuild(Destination.Corp to screen("wallet", "Fly/wallet", "Fly/wallet"))
    }

    @Test fun anAliasIsDestinationSlashKey() {
        for (bad in listOf("wallet", "Fly/", "/wallet", "Fly/wallet/1", "Fly/wallet/", "")) failsToBuild(Destination.Corp to screen("wallet", bad))
    }

    @Test fun keysStayUniqueWithinADestination() {
        failsToBuild(Destination.Fly to screen("wallet"), Destination.Fly to screen("wallet"))
        registry(Destination.Fly to screen("wallet"), Destination.Corp to screen("wallet")) // the same key in two destinations is fine
    }
}
