package com.echelon.eve.core.wing

import com.echelon.eve.core.model.Pilot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.random.Random

private const val T = 1_800_000_000_000L
private const val SYSTEM = 31_000_001L

/** What the app does with protocol 3: ping kinds and cancel only to a room that speaks it (D-21), and chain frames to the chain's sink (D-22). */
class WingProto3Test {
    private lateinit var server: MockWebServer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channels = CopyOnWriteArrayList<WingChannel>()
    private val rooms = CopyOnWriteArrayList<FakeRoom>()

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() {
        channels.forEach { it.release(WingChannel.FOREGROUND) }
        rooms.forEach { r -> r.sockets.forEach { runCatching { it.close(1000, null) } } }
        scope.cancel(); server.close()
    }

    private fun state(proto: Int) = """{"type":"state","id":"s1","from":0,"at":$T,"proto":$proto,"timers":[],"items":[{"type":"ping","id":"p1","from":${Pilot.Fiofka.id},"at":$T,"kind":"rally","system":$SYSTEM}],"presence":[]}"""

    private fun connect(proto: Int): Pair<WingChannel, FakeRoom> {
        val room = FakeRoom(state(proto)).also { rooms += it }
        server.enqueue(room.upgrade())
        val ch = WingChannel(OkHttpClient(), server.url("/"), scope, identity = { Pilot.Fiofka to "t".repeat(43) }, clock = { T }, backoff = Backoff(50, 200, Random(1))).also { channels += it }
        ch.hold(WingChannel.FOREGROUND)
        runBlocking { withTimeout(5_000) { ch.status.first { it == WingChannel.Status.Connected } } }
        return ch to room
    }

    /** Everything the app has sent, as frame types, until the room has been quiet for [quietMs]. */
    private fun sentTypes(room: FakeRoom, quietMs: Long = 300): List<String> {
        val out = ArrayList<String>()
        while (true) { val s = room.received.poll(quietMs, TimeUnit.MILLISECONDS) ?: return out; out += Regex("\"type\":\"([^\"]+)\"").find(s)!!.groupValues[1] + (Regex("\"kind\":\"([^\"]+)\"").find(s)?.let { ":" + it.groupValues[1] } ?: "") }
    }

    @Test fun rallyAndCancelAreSentToAProtocol3Room() {
        val (ch, room) = connect(3)
        assertTrue(ch.ping(Pilot.Fiofka, WingPing(WingPing.RALLY, "Here", SYSTEM)))
        assertTrue(ch.cancelPing(Pilot.Fiofka, "p1"))
        assertEquals(listOf("presence", "ping:rally", "ping.cancel"), sentTypes(room))
        assertEquals("the cancelled ping leaves this phone's list", emptyList<String>(), ch.pings.value.map { it.id })
    }

    @Test fun rallyAndCancelAreHeldBackFromAProtocol2Room() {
        val (ch, room) = connect(2)
        assertFalse(ch.ping(Pilot.Fiofka, WingPing(WingPing.RALLY, "Here", SYSTEM)))
        assertFalse(ch.ping(Pilot.Fiofka, WingPing(WingPing.ALERT, system = SYSTEM)))
        assertFalse(ch.cancelPing(Pilot.Fiofka, "p1"))
        assertTrue("the kinds an old room knows still go", ch.ping(Pilot.Fiofka, WingPing(WingPing.HELP)))
        assertEquals(listOf("presence", "ping:help"), sentTypes(room))
        assertEquals("nothing was taken back locally either", listOf("p1"), ch.pings.value.map { it.id })
    }

    @Test fun aCancelFromTheSenderRemovesTheWingmatesPing() {
        val (ch, room) = connect(3)
        assertEquals(listOf("p1"), ch.pings.value.map { it.id })
        ch.apply(WingCodec.decode("""{"type":"ping.cancel","id":"x","from":${Pilot.Decxus.id},"at":$T,"ref":"p1"}""")!!)
        assertEquals("only the ping's own sender can cancel it", listOf("p1"), ch.pings.value.map { it.id })
        ch.apply(WingCodec.decode("""{"type":"ping.cancel","id":"y","from":${Pilot.Fiofka.id},"at":$T,"ref":"p1"}""")!!)
        assertEquals(emptyList<String>(), ch.pings.value.map { it.id })
        sentTypes(room)
    }

    @Test fun chainIsUpOnlyForAConnectedProtocol3RoomAndFramesGoToTheSink() {
        val (old, _) = connect(2)
        assertFalse("a connected protocol 2 room is not a chain room", old.chainUp.value)

        val (ch, room) = connect(3)
        runBlocking { withTimeout(5_000) { ch.chainUp.first { it } } }
        val got = CopyOnWriteArrayList<WingMessage>()
        ch.chainSink = { got += it }
        assertTrue(ch.sendNow(WingMessage.ChainSync("s", Pilot.Fiofka.id, T, 7)))
        room.sockets.first().send("""{"type":"chain.ops","id":"o","from":${Pilot.Decxus.id},"at":$T,"ops":[{"opId":"a","op":"home.set","id":31000001,"seq":8,"by":2,"at":$T}]}""")
        room.sockets.first().send("""{"type":"chain.state","id":"s","from":0,"at":$T,"seq":8,"epoch":0,"part":0,"parts":1,"chunk":"{}"}""")
        val deadline = System.nanoTime() + 5_000_000_000L
        while (got.size < 2 && System.nanoTime() < deadline) Thread.sleep(10)
        assertEquals(listOf("ChainOps", "ChainState"), got.map { it::class.simpleName })
        assertEquals(listOf("presence", "chain.sync"), sentTypes(room))
        ch.release(WingChannel.FOREGROUND)
        runBlocking { withTimeout(5_000) { ch.chainUp.first { !it } } }
        assertFalse("a closed link cannot send", ch.sendNow(WingMessage.ChainSync("t", 1, T)))
    }
}
