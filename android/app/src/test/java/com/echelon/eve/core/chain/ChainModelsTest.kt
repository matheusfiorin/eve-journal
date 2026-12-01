package com.echelon.eve.core.chain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shape contract with chain.js (D-02): src/test/resources/chain/{view,delta}.json are chain.view() and chain.apply() output, and
 * tests/android-bundle.test.js fails when the engine stops producing exactly them. Here they must decode, and a delta must patch the view
 * into what a fresh view() would hold.
 */
class ChainModelsTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/chain/$name")!!.bufferedReader().readText()
    private val view = ChainView.decode(resource("view.json"))
    private val delta = ChainDelta.decode(resource("delta.json"))

    @Test fun decodesTheEnginesViewIncludingEveryRenderField() {
        assertEquals(9L, view.seq); assertEquals(0L, view.epoch); assertEquals(31000001L, view.home)
        assertEquals(setOf(31000001L, 31000002L), view.systems.keys)
        val home = view.systems.getValue(31000001); val far = view.systems.getValue(31000002)
        assertTrue(home.home); assertFalse(far.home); assertEquals(2, home.sigs)
        assertEquals("Hideout", far.name); assertEquals("friendly", far.status); assertEquals(listOf("gas"), far.labels); assertEquals("Ask Decxus", far.notes)
        assertEquals(14, far.x); assertEquals(0, far.y)
        val struct = far.structs.single(); assertEquals("t1", struct.id); assertEquals(35832L, struct.typeId); assertEquals("anchoring", struct.state)

        val link = view.links.getValue("31000001-31000002-0")
        assertEquals(31000001L to 31000002L, link.a to link.b); assertEquals("wormhole", link.type); assertEquals("C247", link.wh); assertEquals("L", link.size)
        assertEquals("decaying", link.time); assertEquals("half", link.mass); assertEquals("wormhole/decaying/half", link.style)
        assertEquals("ABC-123", link.sigA); assertNull("a null end stays null", link.sigB)
        assertEquals(1, link.passages.size); assertEquals(11393L, link.passages.single().shipType); assertEquals(1e7, link.passed, 0.0); assertEquals(0, link.unknown)
        assertEquals("decaying", link.left!!.stage); assertEquals(15.0, link.left!!.under!!, 0.0); assertFalse(link.left!!.estimated)

        assertEquals(setOf("31000001:ABC-123", "31000001:DEF-456"), view.sigs.keys)
        val sig = view.sigs.getValue("31000001:ABC-123"); assertEquals("wormhole", sig.group); assertEquals("C247", sig.type); assertEquals("31000001-31000002-0", sig.link)
        assertEquals("anomaly", view.sigs.getValue("31000001:DEF-456").kind)
    }

    @Test fun decodesTheDeltaAndPatchesTheViewToTheNewState() {
        assertEquals(13L, delta.seq); assertTrue(delta.homeChanged); assertEquals(31000002L, delta.home); assertFalse(delta.reset)
        assertEquals(setOf(31000001L, 31000002L, 31000003L), delta.changed.systems.map { it.id }.toSet())
        assertEquals(listOf("31000002-31000003-0"), delta.changed.links.map { it.id })
        assertEquals(listOf("DEF-456"), delta.changed.sigs.map { it.id }); assertTrue("the removed signature is held as gone until it is purged", delta.changed.sigs.single().gone != null)
        assertTrue(delta.removed.systems.isEmpty() && delta.removed.links.isEmpty() && delta.removed.sigs.isEmpty())

        val next = view.patch(delta)
        assertEquals(13L, next.seq); assertEquals(31000002L, next.home)
        assertEquals(setOf(31000001L, 31000002L, 31000003L), next.systems.keys)
        assertEquals("only the new home is home", listOf(31000002L), next.systems.values.filter { it.home }.map { it.id })
        assertEquals("warning", next.systems.getValue(31000002).status)
        assertEquals(setOf("31000001-31000002-0", "31000002-31000003-0"), next.links.keys)
        assertEquals("an untouched entity is the same object", view.links.getValue("31000001-31000002-0"), next.links.getValue("31000001-31000002-0"))
        assertEquals("the old view is untouched", 9L, view.seq)
    }

    @Test fun removalsDropEntitiesAndAnAbsentHomeKeepsIt() {
        val d = ChainDelta.decode("""{"seq":10,"epoch":0,"changed":{"systems":[],"links":[],"sigs":[]},"removed":{"systems":[31000002],"links":["31000001-31000002-0"],"sigs":[{"sys":31000001,"id":"ABC-123"}]}}""")
        assertFalse("home is only in a delta when it changed", d.homeChanged)
        val next = view.patch(d)
        assertEquals(setOf(31000001L), next.systems.keys); assertTrue(next.links.isEmpty()); assertEquals(setOf("31000001:DEF-456"), next.sigs.keys)
        assertEquals(31000001L, next.home); assertTrue(next.systems.getValue(31000001).home)
        // Clearing home is a change to null.
        val cleared = view.patch(ChainDelta.decode("""{"seq":10,"epoch":0,"home":null,"changed":{"systems":[],"links":[],"sigs":[]},"removed":{"systems":[],"links":[],"sigs":[]}}"""))
        assertNull(cleared.home); assertTrue(cleared.systems.values.none { it.home })
    }

    @Test fun unknownFieldsAreIgnoredAndAResetAndErrorsAreRead() {
        val v = ChainView.decode("""{"seq":1,"epoch":3,"home":null,"future":[1],"systems":[{"id":31000001,"x":1,"y":2,"hologram":true,"labels":[]}],"links":[],"sigs":[]}""")
        assertEquals(3L, v.epoch); assertEquals(1, v.systems.getValue(31000001).x); assertNull(v.home); assertEquals("none", v.systems.getValue(31000001).status)
        val d = ChainDelta.decode("""{"reset":true,"seq":7,"epoch":0,"dropped":[{"opId":"a","error":"old epoch"}],"errors":[{"opId":"b","error":"unknown link"}]}""")
        assertTrue(d.reset); assertEquals("a", d.dropped.single().opId); assertEquals("unknown link", d.errors.single().error)
        assertTrue(ChainDelta().isEmpty)
    }
}
