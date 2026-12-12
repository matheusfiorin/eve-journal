package com.echelon.eve.nav

import com.echelon.eve.ui.EchelonIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The alias rules: an old route opens the screen that took it over, and a bad alias fails when the registry is built.
 * A tab's home answers its route and its aliases as the tab's root.
 */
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

    @Test fun everyScreenThatLeftFlyOpensInThePilotTabUnderItsOldRoute() {
        val app = FeatureRegistry() // the app's own features
        val moved = listOf("profile", "clones", "skills", "skillbrowser", "wallet", "orders", "contracts", "jobs", "mail", "calendar", "contacts", "killmails", "items", "server")
        for (key in moved) {
            assertNull("Fly no longer registers '$key'", app.find(Destination.Fly, key))
            assertEquals("Fly/$key", SubRoute("Pilot", key), app.resolve("Fly/$key")?.route)
            assertEquals("Fly/$key/12 keeps its argument", SubRoute("Pilot", key, "12"), app.resolve("Fly/$key/12")?.route)
            assertEquals("a link built as (Fly, $key)", Destination.Pilot, app.resolve(Destination.Fly, key)?.destination)
        }
        assertEquals("the Pilot tab holds exactly the moved screens and the Logbook", moved.toSet() + "logbook", app.all(Destination.Pilot).map { it.key }.toSet())
        assertEquals("Fly keeps what you use while playing: the Cockpit at its root, these as its shortcuts", listOf("timers", "wing", "fit"), app.entries(Destination.Fly).map { it.key })
        assertEquals("cockpit", app.home(Destination.Fly)?.key)
        // Corp keeps its own wallet: the same key in another tab, and the old Fly/wallet goes to the pilot's.
        assertEquals(SubRoute("Corp", "wallet"), app.resolve("Corp/wallet")?.route)
    }

    @Test fun aHomeAndItsAliasesResolveToTheTabsRoot() {
        val cockpit = SubScreen("cockpit", "Cockpit", "", EchelonIcons.Plan, aliases = listOf("Fly/live"), home = true) {}
        val r = registry(Destination.Fly to cockpit, Destination.Fly to screen("timers"))
        for (route in listOf("Fly/cockpit", "Fly/live")) {
            val target = r.resolve(route)!!
            assertTrue("$route opens the home", target.home)
            assertEquals(Destination.Fly, target.destination)
            assertSame(cockpit, target.screen)
        }
        assertEquals("the home keeps its own route (and an argument)", SubRoute("Fly", "cockpit", "1"), r.resolve("Fly/live/1")?.route)
        assertFalse("another screen of the tab is pushed on the home", r.resolve("Fly/timers")!!.home)
    }

    @Test fun theAppsHomesAnswerTheirOldRoutes() {
        val app = FeatureRegistry()
        // Timer notifications, pushes, picture-in-picture and the Cockpit's own window open "Fly/cockpit": Fly's root now.
        for (route in listOf("Fly/cockpit", "Fly/live")) {
            val target = app.resolve(route)
            assertTrue("$route lands on Fly's home", target?.home == true)
            assertEquals(route, SubRoute("Fly", "cockpit"), target?.route)
        }
        assertTrue("Corp/overview lands on Corp's home", app.resolve("Corp/overview")?.home == true)
        // A Corp alert still pushes its screen on top of the console, with the item to light.
        val alert = app.resolve("Corp/starbases/1")!!
        assertFalse(alert.home)
        assertEquals(SubRoute("Corp", "starbases", "1"), alert.route)
    }

    @Test fun keysStayUniqueWithinADestination() {
        failsToBuild(Destination.Fly to screen("wallet"), Destination.Fly to screen("wallet"))
        registry(Destination.Fly to screen("wallet"), Destination.Corp to screen("wallet")) // the same key in two destinations is fine
    }
}
