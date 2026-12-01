package com.echelon.eve.core.chain

import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.wing.RoomLink
import com.echelon.eve.core.wing.WingMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

private const val NOW = 1_800_000_000_000L
private const val ME = 1L
private fun j(n: Int) = 31_000_000L + n

/** A room link the test drives: connect and drop it, read what the app sent, deliver the room's frames. */
class FakeRoomLink : RoomLink {
    private val up = MutableStateFlow(false)
    override val chainUp: StateFlow<Boolean> = up
    val sent = CopyOnWriteArrayList<WingMessage>()
    override var chainSink: ((WingMessage) -> Unit)? = null
    override fun sendNow(message: WingMessage): Boolean { if (!up.value) return false; sent += message; return true }
    fun connect() { up.value = true }
    fun drop() { up.value = false }
    fun deliver(m: WingMessage) = chainSink!!.invoke(m)
    fun syncs() = sent.filterIsInstance<WingMessage.ChainSync>()
    fun sentOps() = sent.filterIsInstance<WingMessage.ChainOp>().flatMap { it.ops }
}

class ChainRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val closers = ArrayList<() -> Unit>()
    @After fun close() { closers.reversed().forEach { runCatching(it) } }

    /** A repository over the real engine (the bundled planners in QuickJS on the JVM) and a fake room. */
    private inner class Rig(dir: File = tmp.newFolder(), val link: FakeRoomLink = FakeRoomLink(), saveEveryMs: Long = 60_000) {
        val bridge = PlannerBridge(File("src/main/assets/planners.js").readText())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val queueFile = File(dir, "chain-queue.json"); val storeFile = File(dir, "chain.json")
        val repo = ChainRepository(scope, link, BridgeChainEngine(bridge), ChainQueue(queueFile), ChainStore(storeFile), me = { ME }, clock = { NOW }, io = Dispatchers.Default, saveEveryMs = saveEveryMs, syncWaitMs = 60_000)
        val events = CopyOnWriteArrayList<ChainEvent>()
        init {
            closers += { scope.cancel(); bridge.close() }
            scope.launch(Dispatchers.Unconfined) { repo.events.collect { events += it } }
            repo.start()
        }
        fun <T> run(block: suspend () -> T): T = runBlocking { withTimeout(30_000) { block() } }
        fun idle() = run { repo.idle() }
        fun until(what: String, cond: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000L; while (!cond()) { check(System.nanoTime() < end) { "timed out waiting for $what" }; Thread.sleep(5) } }

        /** Connects, answers the first sync with a full chain.state of [snapshotText]. */
        fun connectWith(snapshotText: String, parts: Int = 1) {
            link.connect(); until("the first chain.sync") { link.syncs().isNotEmpty() }
            val seq = Regex("\"seq\":(\\d+)").find(snapshotText)!!.groupValues[1].toLong()
            val size = (snapshotText.length + parts - 1) / parts
            val chunks = snapshotText.chunked(size)
            for ((i, c) in chunks.withIndex().reversed()) link.deliver(WingMessage.ChainState("s$i", 0, NOW, seq, 0, i, chunks.size, c)) // out of order on purpose
            idle(); until("the chain to be live") { repo.status.value.live }
        }
        fun submit(op: JsonObject): String = repo.submit(op).also { idle() }
        fun echo(op: JsonObject, seq: Long, by: Long = ME) = JsonObject(op + mapOf("seq" to JsonPrimitive(seq), "by" to JsonPrimitive(by), "at" to JsonPrimitive(NOW)))
        fun ops(vararg ops: JsonObject, rejected: List<ChainRejection> = emptyList()) = link.deliver(WingMessage.ChainOps("o", 0, NOW, ops.toList(), rejected)).also { idle() }
        val systems get() = repo.view.value.systems.keys.toList().sorted()
    }

    private fun snapshot(seq: Long, vararg systems: Long) =
        """{"v":1,"seq":$seq,"epoch":0,"home":null,"hv":0,"systems":[${systems.joinToString(",") { """{"id":$it,"x":0,"y":0,"at":1}""" }}],"links":[],"sigs":[],"passages":[],"structs":[],"tomb":{},"ops":[],"pend":{}}"""
    private fun add(n: Int) = buildJsonObject { put("op", "sys.add"); put("id", j(n)); put("x", n); put("y", n) }
    private fun move(n: Int, x: Int) = buildJsonObject { put("op", "sys.move"); put("moves", buildJsonArray { add(buildJsonObject { put("id", j(n)); put("x", x); put("y", 0) }) }) }
    private val JsonObject.opId get() = (get("opId") as JsonPrimitive).content

    @Test fun optimisticApplyThenServerEchoLeavesOneCopy() {
        val t = Rig(); t.connectWith(snapshot(1, j(1)))
        assertEquals(1L, t.repo.view.value.seq); assertEquals(listOf(j(1)), t.systems)
        val id = t.submit(add(7))
        // Applied before the room has said anything, and sent at once.
        assertEquals(listOf(j(1), j(7)), t.systems); assertEquals(1, t.repo.status.value.pending)
        val sent = t.link.sentOps().single(); assertEquals(id, sent.opId); assertEquals("0", (sent["epoch"] as JsonPrimitive).content); assertEquals("1", (sent["base"] as JsonPrimitive).content)
        assertEquals("the room's seq is not taken by the optimistic op", 1L, t.repo.view.value.seq)
        // The echo (same opId, with the room's seq) changes nothing visible: one copy of the system, the queue empty, the seq the room's.
        t.ops(t.echo(sent, 2))
        assertEquals(listOf(j(1), j(7)), t.systems); assertEquals(2L, t.repo.view.value.seq); assertEquals(0, t.repo.status.value.pending)
        assertEquals(1, t.repo.view.value.systems.keys.count { it == j(7) }); assertTrue(t.events.isEmpty())
        assertEquals("nothing is left to send", 1, t.link.sentOps().size)
    }

    @Test fun oneRejectedOpIsDroppedTheRestOfTheQueueContinues() {
        val t = Rig(); t.connectWith(snapshot(1, j(1)))
        val a = t.submit(add(2)); val b = t.submit(add(3)); val c = t.submit(add(4))
        assertEquals(listOf(j(1), j(2), j(3), j(4)), t.systems)
        val sent = t.link.sentOps().associateBy { it.opId }
        // The room applies a and c and refuses b.
        t.ops(t.echo(sent.getValue(a), 2), t.echo(sent.getValue(c), 3), rejected = listOf(ChainRejection(b, "the chain is full (300 systems)")))
        assertEquals("the refused system's effect is undone, the others stay", listOf(j(1), j(2), j(4)), t.systems)
        assertEquals(0, t.repo.status.value.pending); assertEquals(3L, t.repo.view.value.seq)
        val e = t.events.single() as ChainEvent.Rejected
        assertEquals(b, e.opId); assertEquals("sys.add", e.op); assertEquals("Adding a system was not applied: the chain is full (300 systems)", e.text)
        // And the queue goes on: the next edit works as usual.
        t.submit(add(5)); assertEquals(listOf(j(1), j(2), j(4), j(5)), t.systems); assertEquals(1, t.repo.status.value.pending)
    }

    @Test fun anInvalidEditIsRefusedWithoutBeingQueued() {
        val t = Rig(); t.connectWith(snapshot(1, j(1)))
        t.submit(buildJsonObject { put("op", "sys.add"); put("id", -5) })
        assertEquals(0, t.repo.status.value.pending); assertTrue(t.link.sentOps().isEmpty())
        assertTrue((t.events.single() as ChainEvent.Invalid).text.contains("bad system id"))
    }

    @Test fun rebaseServerOpsThenPendingOpsInOrder() {
        val t = Rig(); t.connectWith(snapshot(1, j(1)))
        t.link.drop(); t.idle()
        assertFalse(t.repo.status.value.live); assertTrue("shown from the last copy with a banner", t.repo.status.value.banner)
        // Offline edits are applied, queued in a file, and not sent.
        val a = t.submit(add(2)); val b = t.submit(add(3))
        assertEquals(listOf(j(1), j(2), j(3)), t.systems); assertEquals(2, t.repo.status.value.pending); assertTrue(t.link.sentOps().isEmpty())
        assertEquals(listOf(a, b), ChainQueue(t.queueFile).load().ops.map { it.opId })

        // Back online: it asks for what it missed since the last seq it saw...
        t.link.connect(); t.until("a second chain.sync") { t.link.syncs().size == 2 }
        assertEquals(1L, t.link.syncs().last().since)
        // ...the room answers with the wingmate's ops...
        t.ops(buildJsonObject { put("opId", "w1"); put("op", "sys.add"); put("id", j(9)); put("x", 40); put("y", 4); put("base", 1); put("epoch", 0); put("seq", 2); put("by", 2); put("at", NOW) })
        // ...which are applied under this pilot's pending ops, and only then are the pending ones sent, in order, once.
        assertEquals(listOf(j(1), j(2), j(3), j(9)), t.systems); assertEquals(2L, t.repo.view.value.seq)
        t.until("the pending ops to be sent") { t.link.sentOps().size == 2 }
        assertEquals(listOf(a, b), t.link.sentOps().map { it.opId })
        assertEquals("the sync came before the ops", WingMessage.ChainSync::class, t.link.sent.first { it is WingMessage.ChainSync || it is WingMessage.ChainOp }::class)
        val sent = t.link.sentOps().associateBy { it.opId }
        t.ops(t.echo(sent.getValue(a), 3), t.echo(sent.getValue(b), 4))
        assertEquals(0, t.repo.status.value.pending); assertEquals(4L, t.repo.view.value.seq); assertEquals(listOf(j(1), j(2), j(3), j(9)), t.systems)
        assertTrue(ChainQueue(t.queueFile).load().isEmpty)
    }

    @Test fun rebaseOnAFullStateReappliesThePendingOpsAndAcknowledgesTheOnesTheRoomAlreadyHas() {
        val t = Rig(); t.connectWith(snapshot(1, j(1)))
        t.link.drop(); t.idle()
        val a = t.submit(add(2)); val b = t.submit(add(3))
        t.link.connect(); t.until("a second chain.sync") { t.link.syncs().size == 2 }
        // The room's log no longer reaches back, so it sends the whole chain (in three parts): it already holds `a` (applied before the drop).
        val withA = """{"v":1,"seq":7,"epoch":0,"home":null,"hv":0,"systems":[{"id":${j(1)},"x":0,"y":0,"at":1},{"id":${j(2)},"x":2,"y":2,"at":1},{"id":${j(8)},"x":8,"y":8,"at":1}],"links":[],"sigs":[],"passages":[],"structs":[],"tomb":{},"ops":["$a"],"pend":{}}"""
        val parts = withA.chunked(withA.length / 3 + 1)
        for ((i, c) in parts.withIndex().reversed()) t.link.deliver(WingMessage.ChainState("p$i", 0, NOW, 7, 0, i, parts.size, c))
        t.idle(); t.until("the pending op to be sent again") { t.link.sentOps().isNotEmpty() }
        assertEquals("the room's chain, plus the one op it did not have", listOf(j(1), j(2), j(3), j(8)), t.systems); assertEquals(7L, t.repo.view.value.seq)
        assertEquals("the op the room already held is acknowledged, not sent again and not reported", listOf(b), t.link.sentOps().map { it.opId })
        assertEquals(1, t.repo.status.value.pending); assertTrue(t.events.isEmpty())
    }

    @Test fun repeatedMovesOfOneSystemWhileOfflineSendOnceAtTheNewestPosition() {
        val t = Rig(); t.connectWith(snapshot(1, j(1)))
        t.link.drop(); t.idle()
        repeat(30) { t.submit(move(1, it + 1)) }
        assertEquals("one queued move, not thirty", 1, t.repo.status.value.pending)
        assertEquals(30, t.repo.view.value.systems.getValue(j(1)).x)
        t.link.connect(); t.until("a second chain.sync") { t.link.syncs().size == 2 }
        t.ops()
        t.until("the move to be sent") { t.link.sentOps().isNotEmpty() }
        val sent = t.link.sentOps().single(); assertEquals("sys.move", sent.op)
        t.ops(t.echo(sent, 2))
        assertEquals(0, t.repo.status.value.pending); assertEquals(30, t.repo.view.value.systems.getValue(j(1)).x)
    }

    @Test fun aFullQueueRefusesTheNextEditWithAMessage() {
        val t = Rig(); t.connectWith(snapshot(1, j(1)))
        t.link.drop(); t.idle()
        repeat(ChainQueue.CAP) { n -> t.repo.submit(buildJsonObject { put("op", "sys.set"); put("id", j(1)); put("fields", buildJsonObject { put("notes", "n$n") }) }) }
        t.idle(); assertEquals(500, t.repo.status.value.pending)
        t.submit(add(2))
        assertEquals(ChainEvent.QueueFull, t.events.last()); assertEquals(500, t.repo.status.value.pending); assertFalse(j(2) in t.systems)
    }

    @Test fun aColdStartOffRetainedFilesShowsTheLastCopyReadOnlyUntilTheRoomAnswers() {
        val dir = tmp.newFolder()
        val first = Rig(dir); first.connectWith(snapshot(5, j(1), j(2)))
        first.link.drop(); first.idle()
        val pending = first.submit(add(3)) // offline edit, in chain-queue.json
        // The snapshot is saved on its own schedule; here the room-confirmed one is written out the way the repository does.
        first.run { ChainStore(first.storeFile).write(BridgeChainEngine(first.bridge).snapshot()) }
        first.scope.cancel()

        // A new process: nothing but the two files.
        val t = Rig(dir); t.idle()
        assertEquals("the saved chain with the pending edit on top", listOf(j(1), j(2), j(3)), t.systems); assertEquals(5L, t.repo.view.value.seq)
        assertTrue(t.repo.status.value.banner); assertTrue(t.repo.status.value.readOnly); assertEquals(1, t.repo.status.value.pending)
        t.submit(add(4)); assertEquals(ChainEvent.ReadOnly, t.events.last()); assertFalse(j(4) in t.systems)
        // The room answers: now it is live, the pending edit goes out, and editing is allowed again.
        t.link.connect(); t.until("chain.sync") { t.link.syncs().isNotEmpty() }
        assertEquals(5L, t.link.syncs().single().since)
        t.ops()
        t.until("the queue to be sent") { t.link.sentOps().isNotEmpty() }
        assertEquals(pending, t.link.sentOps().single().opId); assertFalse(t.repo.status.value.readOnly)
        t.submit(add(4)); assertTrue(j(4) in t.systems)
    }

    @Test fun withoutAChainYetEditsWaitForTheFirstConnection() {
        val t = Rig(); t.idle()
        assertFalse(t.repo.status.value.loaded); assertFalse(t.repo.status.value.banner)
        t.submit(add(2)); assertEquals(ChainEvent.ReadOnly, t.events.single()); assertNull(t.repo.view.value.systems[j(2)])
    }
}
