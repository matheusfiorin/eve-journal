package com.echelon.eve.core.chain

import com.echelon.eve.core.js.PlannerBridge
import com.echelon.eve.core.wing.RoomLink
import com.echelon.eve.core.wing.WingMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.UUID

/** The chain's half of the planner bridge (chain.* in android/js/planners.js). Every call runs on the planner dispatcher (D-02). */
interface ChainEngine {
    /** Replaces the chain with the room's [snapshot] text and re-applies [pending] (this pilot's unechoed ops) on top. */
    suspend fun load(snapshot: String, pending: List<JsonObject>, now: Long, by: Long?): ChainLoaded
    suspend fun view(now: Long): ChainView
    /** The room's ops and the opIds it rejected; returns D-26's delta (or a reset). */
    suspend fun apply(ops: List<JsonObject>, rejected: List<String>, now: Long): ChainDelta
    /** One of this pilot's ops, applied at once. */
    suspend fun local(op: JsonObject, now: Long, by: Long?): ChainLocal
    /** Forgets pending ops that were replaced by a newer one (coalesced moves). */
    suspend fun drop(opIds: List<String>)
    /** The room-confirmed chain in the wire form, for the offline copy. */
    suspend fun snapshot(): String
}

class BridgeChainEngine(private val bridge: PlannerBridge) : ChainEngine {
    private suspend fun call(name: String, args: String): JsonObject = ChainJson.parseToJsonElement(bridge.callRaw(name, args)).jsonObject
    override suspend fun load(snapshot: String, pending: List<JsonObject>, now: Long, by: Long?): ChainLoaded {
        // Parsed and written back, so only well-formed JSON ever becomes part of a script the engine evaluates.
        val snap = ChainJson.parseToJsonElement(snapshot)
        val o = call("chain.load", """{"snapshot":$snap,"pending":${JsonArray(pending)},"now":$now,"by":${by ?: "null"}}""")
        return ChainLoaded(o.long("seq") ?: 0, o.long("epoch") ?: 0, o.long("systems")?.toInt() ?: 0, o.long("links")?.toInt() ?: 0,
            (o["dropped"] as? JsonArray)?.map { ChainJson.decodeFromJsonElement(ChainRejection.serializer(), it) } ?: emptyList())
    }
    override suspend fun view(now: Long): ChainView = ChainView.decode(bridge.callRaw("chain.view", """{"now":$now}"""))
    override suspend fun apply(ops: List<JsonObject>, rejected: List<String>, now: Long): ChainDelta =
        ChainDelta.of(call("chain.apply", """{"ops":${JsonArray(ops)},"rejected":${JsonArray(rejected.map { JsonPrimitive(it) })},"now":$now}"""))
    override suspend fun local(op: JsonObject, now: Long, by: Long?): ChainLocal {
        val o = call("chain.local", """{"op":$op,"now":$now,"by":${by ?: "null"}}""")
        return ChainLocal((o["delta"] as? JsonObject)?.let { ChainDelta.of(it) }, (o["error"] as? JsonPrimitive)?.content, (o["dropped"] as? JsonPrimitive)?.content)
    }
    override suspend fun drop(opIds: List<String>) { bridge.callRaw("chain.drop", """{"opIds":${JsonArray(opIds.map { JsonPrimitive(it) })}}""") }
    override suspend fun snapshot(): String = bridge.callRaw("chain.snapshot")
}

/** The last room-confirmed snapshot (`files/chain.json`), so a cold start without a connection still shows the chain. */
class ChainStore(private val file: File) {
    fun read(): String? = runCatching { file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() } }.getOrNull()
    fun write(text: String) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
    companion object { const val FILE = "chain.json" }
}

/** Where the repository stands, for the banner and the editing controls. */
data class ChainStatus(
    /** A chain is on screen (from the room or from the offline copy). */
    val loaded: Boolean = false,
    /** Connected and in step with the room. */
    val live: Boolean = false,
    /** Connected, waiting for the room's answer to chain.sync. */
    val syncing: Boolean = false,
    /** Edits the room has not confirmed yet. */
    val pending: Int = 0,
    /** Shown from the offline copy and not yet in step with the room: look, don't edit. */
    val readOnly: Boolean = false,
) {
    /** "Offline: showing the last copy" */
    val banner: Boolean get() = loaded && !live
}

/** Something to tell the pilot, as a snackbar. */
sealed interface ChainEvent {
    val text: String
    /** The room refused [opId] ([op] is its kind); it is dropped and the rest of the queue goes on. */
    data class Rejected(val opId: String, val op: String, val reason: String) : ChainEvent { override val text get() = "${opLabel(op)} was not applied: $reason" }
    /** An op that no longer fits the chain after a resync (the chain was cleared, a system is gone). */
    data class Dropped(val opId: String, val op: String, val reason: String) : ChainEvent { override val text get() = "${opLabel(op)} was dropped: $reason" }
    /** The edit was refused before it was applied. */
    data class Invalid(val op: String, val reason: String) : ChainEvent { override val text get() = "${opLabel(op)} was not applied: $reason" }
    data object QueueFull : ChainEvent { override val text get() = "Too many edits are waiting for a connection. Reconnect to send them." }
    data object ReadOnly : ChainEvent { override val text get() = "Reconnect to edit the chain." }
}

fun opLabel(op: String): String = when (op) {
    "sys.add" -> "Adding a system"; "sys.set" -> "The system change"; "sys.move" -> "Moving a system"; "sys.del" -> "Removing a system"
    "link.add" -> "Adding a connection"; "link.split" -> "Splitting a connection"; "link.set" -> "The connection change"; "link.del" -> "Removing a connection"
    "sig.paste" -> "The signature paste"; "sig.set" -> "The signature change"; "sig.del" -> "Removing a signature"; "sig.undo" -> "Undoing a removal"
    "pass.add" -> "Logging a passage"; "pass.set" -> "The passage change"; "home.set" -> "Setting home"; "struct.set" -> "The structure change"; "struct.del" -> "Removing a structure"
    "chain.clear" -> "Clearing the chain"; else -> "The edit"
}

/**
 * The chain on this phone (S06). The engine (chain.js in QuickJS) holds the state and decides every result; this class carries it:
 * - [view] is the render-ready chain, replaced on load or resync and patched by D-26 deltas.
 * - [submit] gives an op its `opId` (UUID), `base` and `epoch`, applies it at once (optimistic), queues it in [queue] (a file) and sends it
 *   when the room is there. The room's echo (the same opId) changes nothing visible: one copy.
 * - On every connection (D-22) it sends `chain.sync {since: base}`; the answer is `chain.ops` (applied on top) or a parted `chain.state`
 *   (loaded, with the pending ops re-applied on top). Then the pending ops are sent again in order, which the room treats as idempotent.
 * - A rejected op is dropped on its own with a [ChainEvent.Rejected]; the rest of the queue goes on.
 * - The last confirmed snapshot is kept in [store] for a cold start without a connection (read-only until the room answers).
 *
 * Everything runs one job at a time on [io]: frames from the socket, submits and the connection state are queued, so the engine, the queue
 * and the maps are only touched from one coroutine. Call [start] once.
 */
class ChainRepository(
    private val scope: CoroutineScope,
    private val link: RoomLink,
    private val engine: ChainEngine,
    private val queue: ChainQueue = ChainQueue(),
    private val store: ChainStore? = null,
    private val me: () -> Long? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val io: CoroutineDispatcher = Dispatchers.Default,
    private val saveEveryMs: Long = 5_000,
    private val syncWaitMs: Long = 5_000,
) {
    private val _view = MutableStateFlow(ChainView())
    /** The chain to draw. Collect it; never call JS from a draw loop. */
    val view: StateFlow<ChainView> = _view.asStateFlow()
    private val _status = MutableStateFlow(ChainStatus())
    val status: StateFlow<ChainStatus> = _status.asStateFlow()
    private val _events = MutableSharedFlow<ChainEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<ChainEvent> = _events.asSharedFlow()

    private val inbox = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var started = false
    // Touched only by the inbox consumer:
    private var loaded = false
    private var fromDisk = false
    private var synced = false
    private var base = 0L
    private var epoch = 0L
    private val sent = HashSet<String>()
    private val parts = HashMap<Int, String>()
    private var partsKey: Pair<Long, Long>? = null
    private var syncWait: Job? = null
    private var saver: Job? = null

    /** Opens the offline copy and the queue, and follows the room link. Safe to call twice. */
    fun start() {
        if (started) return
        started = true
        link.chainSink = { m -> enqueue { onFrame(m) } }
        scope.launch(io) { for (job in inbox) try { job() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {} }
        enqueue { restore() }
        scope.launch(io) { link.chainUp.collect { up -> enqueue { if (up) onUp() else onDown() } } }
    }

    /** Completes once everything queued so far has been handled (tests, and callers that must see the result). */
    suspend fun idle() { val d = CompletableDeferred<Unit>(); enqueue { d.complete(Unit) }; d.await() }

    /**
     * Applies [op] (`{op: "sys.move", moves: …}`: the fields chain.js documents, without opId, base or epoch) as this pilot's edit and returns
     * its opId. A refusal (invalid, read-only, queue full) comes as a [ChainEvent].
     */
    fun submit(op: JsonObject): String { val id = newId(); enqueue { doSubmit(id, op) }; return id }

    private fun enqueue(job: suspend () -> Unit) { inbox.trySend { job(); refreshStatus() } }

    private fun refreshStatus() {
        _status.value = ChainStatus(loaded, link.chainUp.value && synced, link.chainUp.value && !synced, queue.size, loaded && fromDisk && !synced)
    }

    private suspend fun restore() {
        queue.load()
        val text = store?.read()
        if (text != null) runCatching {
            val r = engine.load(text, queue.ops, clock(), me())
            handleDropped(r.dropped)
            _view.value = engine.view(clock()); base = r.seq; epoch = r.epoch; loaded = true; fromDisk = true
        }
        if (!loaded) fromDisk = false
    }

    // ---- the room link ----
    private suspend fun onUp() {
        synced = false; sent.clear(); parts.clear(); partsKey = null
        link.sendNow(WingMessage.ChainSync(newId(), me() ?: 0, clock(), since = if (loaded) base else null))
        syncWait?.cancel()
        // A room that never answers (an older build) still gets the queue after a moment; it is idempotent by opId.
        syncWait = scope.launch(io) { delay(syncWaitMs); enqueue { if (!synced && link.chainUp.value) markSynced() } }
    }

    private fun onDown() { synced = false; sent.clear(); syncWait?.cancel(); syncWait = null; parts.clear(); partsKey = null }

    private fun markSynced() { synced = true; fromDisk = false; syncWait?.cancel(); syncWait = null; flush() }

    /** Sends the ops the room has not seen from this connection, oldest first, in batches the room accepts (50 ops, well under 32 KB). */
    private fun flush() {
        if (!link.chainUp.value || !synced) return
        val unsent = queue.ops.filter { it.id !in sent }
        var i = 0
        while (i < unsent.size) {
            val batch = ArrayList<JsonObject>(); var size = 0
            while (i < unsent.size && batch.size < BATCH_OPS && (batch.isEmpty() || size + unsent[i].toString().length < BATCH_CHARS)) { size += unsent[i].toString().length; batch += unsent[i++] }
            if (!link.sendNow(WingMessage.ChainOp(newId(), me() ?: 0, clock(), batch))) return
            sent += batch.mapNotNull { it.id }
        }
    }

    private suspend fun onFrame(m: WingMessage) {
        when (m) {
            is WingMessage.ChainOps -> {
                val delta = engine.apply(m.ops, m.rejected.map { it.opId }, clock())
                for (r in m.rejected) queue.get(r.opId)?.let { _events.tryEmit(ChainEvent.Rejected(r.opId, it.op ?: "", r.error)) }
                val done = m.ops.mapNotNull { it.id } + m.rejected.map { it.opId }
                queue.remove(done); sent -= done.toSet()
                publish(delta)
                if (!loaded) { _view.value = engine.view(clock()); loaded = true }
                markDirty()
                if (!synced && link.chainUp.value) markSynced()
            }
            is WingMessage.ChainState -> {
                if (partsKey != m.epoch to m.seq) { parts.clear(); partsKey = m.epoch to m.seq }
                parts[m.part] = m.chunk
                if (parts.size >= m.parts) {
                    val text = parts.toSortedMap().values.joinToString("")
                    parts.clear(); partsKey = null
                    applyState(text)
                }
            }
            else -> {}
        }
    }

    /** A full chain from the room (cold sync, or the log no longer reached back): load it, re-apply the pending ops on top, rebase (D-22). */
    private suspend fun applyState(text: String) {
        val r = engine.load(text, queue.ops, clock(), me())
        handleDropped(r.dropped)
        _view.value = engine.view(clock()); base = r.seq; epoch = r.epoch; loaded = true; sent.clear()
        markDirty()
        if (link.chainUp.value) markSynced()
    }

    /** Pending ops that no longer apply leave the queue one by one. A repeat of an op the room already holds is simply acknowledged. */
    private fun handleDropped(dropped: List<ChainRejection>) {
        for (d in dropped) {
            val op = queue.get(d.opId)
            if (op != null && d.error != "duplicate") _events.tryEmit(ChainEvent.Dropped(d.opId, op.op ?: "", if (d.error == "old epoch") "the chain was cleared" else d.error))
        }
        queue.remove(dropped.map { it.opId })
    }

    private suspend fun publish(d: ChainDelta) {
        base = d.seq; epoch = d.epoch
        _view.value = if (d.reset) engine.view(clock()) else _view.value.patch(d)
        if (d.reset) handleDropped(d.dropped)
    }

    // ---- this pilot's edits ----
    private suspend fun doSubmit(id: String, op: JsonObject) {
        val kind = op.op ?: ""
        if (!loaded || (fromDisk && !synced)) { _events.tryEmit(ChainEvent.ReadOnly); return }
        val full = JsonObject(op + mapOf("opId" to JsonPrimitive(id), "base" to JsonPrimitive(base), "epoch" to JsonPrimitive(epoch)))
        val offer = queue.offer(full, keep = sent)
        if (offer is ChainQueue.Offer.Full) { _events.tryEmit(ChainEvent.QueueFull); return }
        val r = engine.local(full, clock(), me())
        if (r.error != null) { _events.tryEmit(ChainEvent.Invalid(kind, r.error)); return }
        if (r.delta == null) return // dropped silently (an old epoch, a repeat)
        _view.value = if (r.delta.reset) engine.view(clock()) else _view.value.patch(r.delta.copy(seq = _view.value.seq, epoch = _view.value.epoch))
        if (offer is ChainQueue.Offer.Replace) { engine.drop(listOf(offer.opId)); queue.add(full, replacing = offer.opId) } else queue.add(full)
        flush()
    }

    // ---- the offline copy ----
    private fun markDirty() {
        if (store == null || saver?.isActive == true) return
        saver = scope.launch(io) { delay(saveEveryMs); enqueue { runCatching { store.write(engine.snapshot()) } } }
    }

    companion object {
        const val BATCH_OPS = 50
        /** The room takes 32 KB per chain.op message; stay well inside it. */
        const val BATCH_CHARS = 24_000
    }
}
