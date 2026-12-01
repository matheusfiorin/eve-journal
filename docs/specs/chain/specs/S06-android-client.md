# S06: Android chain client and repository (M1)

**Covers:** FR-20, NFR-01, NFR-03 (snapshot apply and QuickJS parse budget), NFR-08. **Decisions:** D-02, D-04, D-08.
**Depends on:** S02, S03, S04.

## Scope
- Speak protocol 3 from the app.
- Keep the chain state, apply ops optimistically, queue them offline, and expose state to the UI.
- Put the feature behind a flag until M2.

## Design
- **Protocol.** `core/wing/WingProtocol.kt`:
  - adds `ChainOp`, `ChainOps`, `ChainState` and `ChainSync`, decoded with kotlinx.serialization. Unknown fields are
    ignored.
  - adds `rally` and `alert` to the ping kinds, and the optional `target`.
  - `WingChannel.kt` routes the chain frames to `ChainRepository`.
- **The JS side is the source of truth.** `planners.js` gets:
  - `chain.load(snapshot)`, `chain.apply(ops)`, `chain.local(op)` (optimistic), `chain.view()`, `chain.infer(...)`,
    `chain.layout(...)`, `chain.route(...)` (S05), `sigs.parse(...)`, `sigs.merge(...)`, `sigs.bookmark(...)`
  - `chain.view()` returns a render-ready snapshot (systems with display fields and links with style keys) that Kotlin
    decodes into `ChainView` data classes.
- **Repository.** `core/chain/ChainRepository.kt`:
  - a `StateFlow<ChainView>`
  - `submit(op)`, which assigns an `opId` (UUID), applies it locally, sends it if connected, and otherwise appends it to
    `files/chain-queue.json`
  - on reconnect: `chain.sync {since}`, then the queue is replayed in order. Rejections from the server raise a snackbar
    event and roll back by reloading the server state.
  - the last snapshot is persisted to `files/chain.json` for a cold start offline (read-only until connected, with a
    banner).
- **Flag.** `nav/Features.kt` gets a `chain` feature, hidden unless `BuildConfig.DEBUG` or a settings toggle is on. It is
  turned on for both pilots at M2.
- **Threading.** All bridge calls run on the planner dispatcher, and the UI only collects the `StateFlow`. Snapshot decode
  stays under 300 ms for 300/600 (NFR-03).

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
- `WingCompatTest: proto 3 state, chain.ops, chain.state decode; proto 2 frames still decode`
- `ChainQueue survives process death and replays in order`
- `optimistic apply then server echo leaves one copy`
- `server rejection rolls back to server state`
- `QuickJS parse of 500 rows < 100 ms` (instrumented or JVM QuickJS test, measured on CI hardware with a 2× margin)
- `view decode 300/600 < 300 ms`

## Acceptance
Two emulators (or one emulator and a Node test client) see each other's edits within 1 s. Edits made in airplane mode
appear after reconnect.
