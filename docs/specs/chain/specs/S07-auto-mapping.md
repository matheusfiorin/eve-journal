# S07: auto-mapping, passages and pilot markers (M3)

**Covers:** FR-04, FR-07 (logging), FR-12, MC-10, NFR-02, NFR-04. **Decisions:** D-12, D-19, D-20 (D-10 and D-11 in
part). **Depends on:** S02, S06; S01 (J-space classes, `shipMass`).

## Scope
- Poll location faster while mapping.
- Turn system changes into links and passages.
- Share pilot positions on the map.

## Design
- **Where the code lives (G-01).**
  - Polling is `fly/cockpit/CockpitLive.kt`, and change detection is `changes(prev, next)` in
    `fly/cockpit/CockpitLogic.kt`.
  - Inference needs system **ids** from `LiveStatus.system` (`core/model/Pilots.kt`), not the display names in
    `fly/live/LiveScreen.kt`.
- **Pace.**
  - `LivePace.delay(me, failed, rateLimited, failures)` has no location input today.
  - Add `LivePace.chain(state: ChainPaceInput)`, where `ChainPaceInput = {tracking, lastSystemIsJ, onChain, dockedSince, offlineSince, jumpsOffChain, serviceRunning, screenStarted}`.
  - It returns 6 s or `null` (meaning use the normal pace).
  - A rolling window caps calls at 12 a minute.
  - In chain pace the call is `/api/live?parts=location,ship`, with `online` refreshed at most once a minute. The Worker
    side of this is in T-S07-08.
- **Service (D-19).**
  - `fly/chain/ChainTrackingService.kt`: a foreground service (`specialUse`) with a "Mapping the chain" notification and
    a Stop action.
  - The manifest entry is modelled on `TimerService`.
  - It starts when tracking turns on and the pilot is in J-space or on the chain, and stops on D-19's stop conditions.
  - Without it, a started Chain or Cockpit screen uses the same pace.
- **Tracking toggle.** `chain.tracking` is a per-pilot setting in `wing/WingSettings.kt`, default: starts by itself on entering J-space (D-32), with a settings switch to turn auto-start off. It shows
  as "Mapping: on/off" in the map's top bar.
- **Inference (D-20).** Each change `(prev, next)` with `shipItem`, `shipType` and docked state goes to `chain.infer`:
  - **gate or wormhole:** submit `link.add`, which also adds the system. For a wormhole, also submit
    `pass.add {mass: shipMass[shipType]}` from the jspace doc's `shipMass` table (G-07). An unknown type gives
    `mass: null`.
  - **ask:** show the 20 s toast.
  - **none:** nothing.
- **Presence.**
  - Pilot positions already flow through the room's `status` frame (system, ship). The map reads them, so no new frame
    is needed.
  - The pilot's existing `shareStatus` opt-in (`wing/WingSettings.kt`) governs it.
  - Inference runs only on each pilot's own device.
- **Duplicates.** Under D-20, a second pilot's `link.add` for the same pair is a no-op returning the existing id. Each
  pilot's `pass.add` is still recorded.

## Files
- `fly/cockpit/CockpitLogic.kt`, `CockpitLive.kt`
- `fly/chain/ChainTrackingService.kt` (new)
- `AndroidManifest.xml`
- `wing/WingSettings.kt`
- `core/chain/ChainRepository.kt`
- `worker/index.js` (`/api/live?parts=`)
- tests under `src/test/.../fly/cockpit/`, `core/chain/` and `tests/worker.test.js`

## Tests
- `chainPace table`. Rows:
  - in J-space and the screen started: 6 s
  - the service running: 6 s
  - docked for 10 minutes: normal pace
  - more than 3 jumps off the chain: normal pace
  - cap of 12 calls a minute
- `inference wiring: gate; wormhole + passage with shipMass; ask toast; shipItem change in k-space → none; shipItem change into J-space → ask`
- `two pilots same hole → one link, two passages`
- `tracking off → no ops`
- `service starts and stops on D-19 conditions`
- worker: `/api/live?parts=location,ship skips /online/`

## Acceptance
- Replaying a recorded location trace gives the expected chain. The fixture has 30 jumps, including a pod death, a
  self-destruct pod express and a filament.
- The battery delta measured as in D-19 is at most 3 points per 30 minutes, recorded in the PR.
