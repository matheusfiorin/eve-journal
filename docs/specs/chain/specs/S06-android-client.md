# S06: Android chain client and repository (M1)

**Covers:** FR-13 (bridge), FR-20, NFR-01, NFR-03 (delta, cold load and QuickJS parse budgets), NFR-08. **Decisions:** D-02, D-04, D-08, D-22, D-26.
**Depends on:** S02, S03, S04.

## Scope
- Speak protocol 3 from the app.
- Keep the chain state, apply ops optimistically, queue them offline, and expose state to the UI.
- Put the feature behind a flag until M2.

## Design
- **Protocol.** `core/wing/WingProtocol.kt`:
  - adds `ChainOp`, `ChainOps`, `ChainState` and `ChainSync`, decoded with kotlinx.serialization. Unknown fields are
    ignored.
  - adds `rally` and `alert` to the ping kinds (using the existing `system` field) and `ping.cancel`. They are sent only
    when `state.proto` is 3 or more (D-21).
  - `WingChannel.kt` routes the chain frames to `ChainRepository`.
- **The JS side is the source of truth.** `planners.js` gets:
  - `chain.load(snapshot)`, `chain.apply(ops)`, `chain.local(op)` (optimistic), `chain.view()`, `chain.infer(...)`,
    `chain.layout(...)`, `chain.route(...)` (S05), `sigs.parse(...)`, `sigs.merge(...)`, `sigs.bookmark(...)`
  - `chain.view()` returns a render-ready snapshot (systems with display fields and links with style keys) that Kotlin
    decodes into `ChainView` data classes. This happens only on load or resync.
  - `chain.apply(ops)` returns D-26's delta, which Kotlin patches into its maps.
- **Repository.** `core/chain/ChainRepository.kt`:
  - a `StateFlow<ChainView>`
  - `submit(op)`, which assigns an `opId` (UUID), applies it locally, sends it if connected, and otherwise appends it to
    `files/chain-queue.json`
  - on reconnect (D-22): send `chain.sync {since: base}`, apply the server's ops, then rebase and resend the pending ops
    in order. A rejected op is dropped on its own, with a snackbar. The queue is capped at 500 ops, and repeated moves of
    one system are coalesced.
  - the last snapshot is persisted to `files/chain.json` for a cold start offline (read-only until connected, with a
    banner).
- **Flag.** `nav/Features.kt` gets a `chain` feature, hidden unless `BuildConfig.DEBUG` or a settings toggle is on. It is
  turned on for both pilots at M2.
- **Threading.** All bridge calls run on the planner dispatcher, and the UI only collects the `StateFlow`. Budgets: delta
  under 16 ms, cold load under 500 ms at 300/600 (NFR-03, D-26).

## Files
New:
- `core/chain/ChainRepository.kt`
- `core/chain/ChainModels.kt`
- `core/chain/ChainQueue.kt`

Edited:
- `core/wing/WingProtocol.kt`
- `core/wing/WingChannel.kt`
- `core/js/PlannerBridge.kt` (if a helper is needed)
- `android/js/planners.js`
- `nav/Features.kt`

Tests:
- `src/test/.../core/chain/*Test.kt`
- `WingCompatTest.kt`

## Tests
- `WingCompatTest: proto 3 state, chain.ops, parted chain.state decode; proto 2 frames still decode against the frozen core.wing.legacy classes` (G-17)
- `ChainQueue survives process death and replays in order`
- `optimistic apply then server echo leaves one copy`
- `one rejected op is dropped, the rest of the queue continues`
- `rebase: server ops then pending ops; queue cap and move coalescing`
- `QuickJS parse of 500 rows < 100 ms` (instrumented or JVM QuickJS test, measured on CI hardware with a 2× margin)
- `delta apply < 16 ms; cold load 300/600 < 500 ms`
- `chain.route bridge returns the route.chainRoute result`

## Acceptance
Two emulators (or one emulator and a Node test client) see each other's edits within 1 s. Edits made in airplane mode
appear after reconnect.
