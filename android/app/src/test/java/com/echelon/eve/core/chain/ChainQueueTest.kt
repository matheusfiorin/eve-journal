package com.echelon.eve.core.chain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChainQueueTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun op(id: String, kind: String = "sys.add", sys: Long = 31000001) = buildJsonObject { put("opId", id); put("op", kind); put("id", sys); put("base", 0); put("epoch", 0) }
    private fun move(id: String, vararg systems: Long, x: Int = 0) = buildJsonObject {
        put("opId", id); put("op", "sys.move"); put("base", 0); put("epoch", 0)
        put("moves", buildJsonArray { for (s in systems) add(buildJsonObject { put("id", s); put("x", x); put("y", 0) }) })
    }

    @Test fun chainQueueSurvivesProcessDeathAndReplaysInOrder() {
        val file = File(tmp.root, "files/chain-queue.json")
        val q = ChainQueue(file).load()
        val sent = (1..5).map { op("o$it", sys = 31000000L + it) }
        sent.forEach { q.add(it) }
        // The process dies: nothing but the file is left. A new queue reads it back, oldest first, byte for byte.
        val after = ChainQueue(file).load()
        assertEquals(sent, after.ops); assertEquals(listOf("o1", "o2", "o3", "o4", "o5"), after.ops.map { it.id })
        // The room echoes two of them; that too is on disk before the next death.
        after.remove(listOf("o2", "o4"))
        assertEquals(listOf("o1", "o3", "o5"), ChainQueue(file).load().ops.map { it.id })
        after.clear(); assertTrue(ChainQueue(file).load().isEmpty)
    }

    @Test fun aMissingOrDamagedFileIsAnEmptyQueue() {
        assertTrue(ChainQueue(File(tmp.root, "none.json")).load().isEmpty)
        val bad = File(tmp.root, "bad.json").apply { writeText("[{\"opId\":\"a\"") }
        assertTrue(ChainQueue(bad).load().isEmpty)
        val mixed = File(tmp.root, "mixed.json").apply { writeText("""[1,{"op":"sys.add"},{"opId":"ok","op":"sys.add"}]""") }
        assertEquals("only well-formed entries with an opId are kept", listOf("ok"), ChainQueue(mixed).load().ops.map { it.id })
    }

    @Test fun repeatedMovesOfTheSameSystemsAreCoalescedAndTheCapAppliesAfterwards() {
        val q = ChainQueue(null, cap = 5)
        q.add(op("a")); q.add(move("m1", 31000001))
        // A drag makes dozens of moves: each replaces the last one for that system, in its place in the queue.
        for (i in 2..40) {
            val m = move("m$i", 31000001, x = i); val offer = q.offer(m)
            assertEquals(ChainQueue.Offer.Replace("m${i - 1}"), offer)
            q.add(m, replacing = (offer as ChainQueue.Offer.Replace).opId)
        }
        assertEquals(listOf("a", "m40"), q.ops.map { it.id })
        // A move of other systems is a different drag, and the order among the rest is kept.
        assertEquals(ChainQueue.Offer.Add, q.offer(move("other", 31000002)))
        assertEquals(ChainQueue.Offer.Add, q.offer(move("two", 31000001, 31000002)))
        q.add(move("other", 31000002)); q.add(op("b")); q.add(op("c"))
        assertEquals(5, q.size)
        assertEquals("a full queue refuses a new kind of edit", ChainQueue.Offer.Full, q.offer(op("e")))
        assertEquals("but a move of systems already waiting still coalesces", ChainQueue.Offer.Replace("other"), q.offer(move("other2", 31000002)))
        // A move that was already sent is not rewritten: the room has it.
        assertEquals(ChainQueue.Offer.Full, q.offer(move("m41", 31000001), keep = setOf("m40")))
    }

    @Test fun theQueueIsCappedAt500AndKeepsTheNewestWhenAFileHoldsMore() {
        val q = ChainQueue(null)
        repeat(ChainQueue.CAP) { assertEquals(ChainQueue.Offer.Add, q.offer(op("o$it"))); q.add(op("o$it")) }
        assertEquals(500, q.size); assertEquals(ChainQueue.Offer.Full, q.offer(op("one-too-many")))
        val file = File(tmp.root, "big.json").apply { writeText(JsonArray((1..520).map { op("f$it") }).toString()) }
        val loaded = ChainQueue(file).load()
        assertEquals(500, loaded.size); assertEquals("f21", loaded.ops.first().id); assertEquals("f520", loaded.ops.last().id)
    }
}
