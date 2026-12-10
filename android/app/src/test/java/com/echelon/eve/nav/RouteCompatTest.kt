package com.echelon.eve.nav

import com.echelon.eve.core.push.PushText
import com.echelon.eve.fly.widgets.IskWidget
import com.echelon.eve.fly.widgets.SkillWidget
import com.echelon.eve.fly.widgets.SummaryWidget
import com.echelon.eve.fly.timers.TimerNotifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * No route the app has ever emitted stops opening a screen. routes-v1.txt is the append-only list (notifications,
 * widgets, picture-in-picture, links between screens, and every screen registered in v1); this builds the app's real
 * registry (Features.all) and resolves each one. A screen that moves keeps its old route as a SubScreen alias.
 */
class RouteCompatTest {
    private val registry = FeatureRegistry()
    private val listed: List<String> = javaClass.getResourceAsStream("/routes-v1.txt")!!.bufferedReader().readLines()
        .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    @Test fun everyRouteTheAppHasEmittedStillOpensAScreenWithItsArgument() {
        assertTrue("routes-v1.txt is empty", listed.isNotEmpty())
        val broken = listed.filter { line ->
            val parsed = Routes.parse(line)
            val target = registry.resolve(line)
            parsed == null || target == null || target.arg != parsed.arg
        }
        assertEquals("these routes no longer open a screen: register them as a SubScreen alias of the screen that replaced them", emptyList<String>(), broken)
    }

    @Test fun everyRegisteredScreenIsInTheList() {
        val missing = Destination.entries.flatMap { d -> registry.all(d).map { Routes.format(d, it.key) } }.filter { it !in listed }
        assertEquals("append these routes to src/test/resources/routes-v1.txt, so they stay reachable once they move", emptyList<String>(), missing)
    }

    @Test fun aRegisteredRouteResolvesToItself() {
        for (d in Destination.entries) for (screen in registry.all(d)) {
            val route = SubRoute(d.name, screen.key, "7")
            assertEquals(route, registry.resolve(route)?.route)
            assertEquals(route, registry.resolve(Routes.format(route))?.route)
            assertEquals(SubRoute(d.name, screen.key), registry.resolve(d, screen.key)?.route)
        }
    }

    @Test fun everyPushOpensAListedScreen() {
        val kinds = listOf(
            "timer.start", "timer.upsert", "timer.end", "ping", "plan", "ack", "session.start", "session.add", "session.end",
            "queue-empty", "queue-ending", "order-filled", "order-expired", "outbid", "contract-accepted", "contract-completed",
            "contract-expiring", "job-ready", "loss", "extractor-expired",
        )
        val texts = kinds.map { it to PushText.of(mapOf("type" to it, "pilot" to "2124810474")) } +
            ("title" to PushText.of(mapOf("title" to "Heads up"))) + ("plain" to PushText.ofMessage(emptyMap(), "Heads up", "Body"))
        for ((kind, text) in texts) {
            val open = text?.open
            assertNotNull("$kind opens no screen", open)
            assertNotNull("$kind opens $open, which no screen answers", registry.resolve(open!!))
            assertTrue("$kind opens $open: add it to routes-v1.txt", open in listed)
            assertEquals("$kind should open the screen's own route, not an old one it answers as an alias", open, Routes.format(registry.resolve(open)!!.route))
        }
    }

    @Test fun thePilotWidgetsOpenTheirScreenInThePilotTab() {
        for (open in listOf(SkillWidget.OPEN, IskWidget.OPEN, SummaryWidget.OPEN)) {
            assertTrue("$open: add it to routes-v1.txt", open in listed)
            val target = registry.resolve(open)
            assertEquals(open, Destination.Pilot, target?.destination)
            assertEquals("$open is the screen's own route", open, Routes.format(target!!.route))
        }
    }

    @Test fun timerNotificationsOpenTheCockpitAtFlysRoot() {
        assertTrue(TimerNotifications.OPEN in listed)
        val target = registry.resolve(TimerNotifications.OPEN)
        assertEquals(SubRoute(Destination.Fly.name, "cockpit"), target?.route)
        assertTrue("the Cockpit is Fly's home: the notification opens the tab's root, not a copy pushed on it", target?.home == true)
    }

    @Test fun everyListedRouteOfAHomeOpensItsTabsRoot() {
        // "Fly/cockpit" (pushes, picture-in-picture, timers), "Fly/live" (Where I am, now the Cockpit), "Corp/overview".
        val homes = listed.filter { registry.resolve(it)?.home == true }.toSet()
        assertEquals(setOf("Fly/cockpit", "Fly/live", "Corp/overview"), homes)
        for (d in Destination.entries) registry.home(d)?.let { assertEquals(d.name, d, registry.resolve(d, it.key)?.destination) }
    }

    @Test fun parseReadsTheShapeOnly() {
        assertEquals(SubRoute("Fly", "mail", "12"), Routes.parse("Fly/mail/12"))
        assertEquals(SubRoute("Fly", "mail"), Routes.parse("Fly/mail"))
        assertEquals("an empty argument is none", SubRoute("Fly", "mail"), Routes.parse("Fly/mail/"))
        assertEquals("everything after the key is the argument", SubRoute("Plan", "haul", "a/b"), Routes.parse("Plan/haul/a/b"))
        assertEquals("the shape, not whether it exists", SubRoute("Gone", "x"), Routes.parse("Gone/x"))
        for (bad in listOf(null, "", "Fly", "Fly/", "/mail", "/")) assertEquals("'$bad'", null, Routes.parse(bad))
        assertEquals("Corp/structures/10", Routes.format(SubRoute("Corp", "structures", "10")))
        assertEquals("Fly/wing", Routes.format(Destination.Fly, "wing", null))
    }

    @Test fun nothingAnswersAnUnknownRoute() {
        assertEquals(null, registry.resolve("Fly/nothing"))
        assertEquals(null, registry.resolve("Nowhere/cockpit"))
        assertEquals("keys are per destination", null, registry.resolve("Plan/cockpit"))
        assertEquals(null, registry.resolve("cockpit"))
    }
}
