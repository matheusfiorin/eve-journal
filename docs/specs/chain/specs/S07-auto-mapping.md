# S07: auto-mapping, passages and pilot markers (M3)

**Covers:** FR-04, FR-07 (logging), FR-12, MC-10, NFR-02, NFR-04. **Decisions:** D-10, D-11, D-12. **Depends on:** S02,
S06; S01 (J-space check).

## Scope
- Poll location faster while mapping.
- Turn system changes into connections and passages.
- Share pilot positions on the map.

## Design
- **Pace.** `fly/cockpit/CockpitLogic.kt` `LivePace` gains a `chain` mode, with the D-10 conditions as a pure function
  `chainPace(state)`. It is unit-tested as a table.
  - 6 s while mapping.
  - Fallback to the normal pace after 10 minutes docked or offline, or more than 3 jumps outside the chain.
  - A hard cap of 12 calls a minute.
- **Tracking toggle.** A per-pilot setting `chain.tracking` in `wing/WingSettings.kt`, default off (Q-04). It is shown
  on the map's top bar as "Mapping: on/off".
- **Inference.** `fly/live` hands each change `(prev, next, shipBefore, shipAfter, docked)` to `chain.infer`:
  - **gate or wormhole:** submit `link.add`, which also adds the system. For wormhole jumps also submit `pass.add`. The
    ship mass comes from the type's mass in the universe or fit data (already used by `fit.js`).
  - **ask:** post the 20 s toast (D-11).
  - **none:** nothing.
- **Presence.** Pilot positions already flow through the room's `status` frame (system, ship). The map reads them. No
  new frame is needed.
  - The pilot's existing "share status" opt-in governs visibility (FR-12).
  - Inference runs on each pilot's own device only. The room never sees raw location history beyond what `status`
    already carries.
- **Duplicate jumps.** If both pilots jump the same hole, each adds a `pass.add` but only one `link.add` lands, because
  the second is an idempotent no-op on the existing link (S02 `link.add` with the same a/b and no `wh` matches the existing
  link).

## Files
- `fly/cockpit/CockpitLogic.kt`
- `fly/live/*`
- `wing/WingSettings.kt`
- `core/chain/ChainRepository.kt`
- tests under `src/test/.../fly/cockpit/` and `core/chain/`

## Tests
- `chainPace table: J-space+visible → 6 s; docked 10 min → normal; >3 jumps out → normal; cap 12/min`
- `inference wiring: gate, wormhole + passage, ask toast, pod death none`
- `two pilots same hole → one link, two passages`
- `tracking off → no ops`

## Acceptance
A recorded location trace replay (fixture of 30 jumps, including a pod death and a filament) produces the expected chain.
Measured battery drain over 30 minutes of mapping is under 4% on the test phone (NFR-04 measurement, recorded in the PR).
